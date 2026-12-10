// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.PersonNames;
import com.logicaldoc.healdan.admin.PersonRef;
import com.logicaldoc.healdan.admin.people.SessionRow.Through;
import com.logicaldoc.healdan.token.ApiToken;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.util.spring.Context;

/**
 * Monitoring's Signed In (Stage 2 spec section 7.11): the LogicalDOC sessions open now on this server, each joined to
 * the device token that opened it or is bound to it, where one did ({@link ApiTokens#openedBy}); a session with none is
 * the browser's. Sign Out ends one: a browser's session closes, and a device's token is revoked, as Revoke on the
 * person's page does, closing its sessions, since the device would otherwise open a new session at its next call.
 * <p>
 * A session is named by a key of its own ({@link #keyOf}), never by its id, which signs a browser in: an HMAC of the
 * id under a key this server makes at its start and keeps in memory only, so a key can't be worked back to its id, a
 * key means nothing to another server, and no table is needed. A key lasts as long as its session or the server,
 * whichever ends first.
 * <p>
 * A session is one of the reader's tenant, open, of an account that isn't a system account. Only the sessions in this
 * node's pool are seen, as {@link PersonSessions} sees them.
 */
@Service
public class OpenSessions {

	public static final String OWN_SESSION = "This is the session you're using now. Sign out from your person menu "
			+ "instead.";

	/** The sort by default: the person, by name */
	public static final String PERSON = "person";

	/** What the administration record calls a person */
	private static final String USER = "user";

	private static final String HMAC = "HmacSHA256";

	/** The key a session's key is made with, this server's own, made at its start and never stored */
	private static final SecretKeySpec SECRET;

	static {
		byte[] bytes = new byte[32];
		new SecureRandom().nextBytes(bytes);
		SECRET = new SecretKeySpec(bytes, HMAC);
	}

	/**
	 * What the list sorts by, each a column's value, lowest first: the person by name, what they're signed in through
	 * (the browser, then devices by name), when they signed in, when they were last active, and the address. A missing
	 * value comes last whichever the order, as on the other lists.
	 */
	private static final Map<String, Function<SessionRow, ? extends Comparable<?>>> SORTS = Map.of(PERSON,
			row -> folded(row.person().name()), "through",
			// The browser first; a device of no name first among the devices
			row -> row.through().ordinal() + ":" + Objects.toString(folded(row.device()), ""), "signedIn",
			SessionRow::signedIn, "lastActive", SessionRow::lastActive, "address", row -> folded(row.address()));

	/**
	 * Refuses a sign-out of the session the administrator is using, which would sign them out of the Admin app
	 */
	public static final class OwnSession extends HealdanRuleException {

		private static final long serialVersionUID = 1L;

		OwnSession() {
			super(OWN_SESSION);
		}
	}

	private final AdminEvents events;

	@Autowired
	public OpenSessions(AdminEvents events) {
		this.events = events;
	}

	/**
	 * @return the bean in the application context
	 */
	public static OpenSessions get() {
		return Context.get(OpenSessions.class);
	}

	/**
	 * @param sort a column's name
	 * @return whether the list sorts by it: {@code person}, {@code through}, {@code signedIn}, {@code lastActive} or
	 *         {@code address}
	 */
	public static boolean sorts(String sort) {
		return SORTS.containsKey(sort);
	}

	/**
	 * @param sid a LogicalDOC session's id
	 * @return the session's key: 43 characters of base64url, the same for the same id while this server runs
	 */
	public static String keyOf(String sid) {
		try {
			Mac mac = Mac.getInstance(HMAC);
			mac.init(SECRET);
			return Base64.getUrlEncoder().withoutPadding()
					.encodeToString(mac.doFinal(sid.getBytes(StandardCharsets.UTF_8)));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * The sessions open now, filtered, sorted and paged. Text sorts ignoring case; a missing value comes last
	 * whichever the order; ties go by when the session began, then by its key, whichever the order.
	 *
	 * @param userId only this person's; null for everyone's
	 * @param through only the sessions signed in through this; null for any
	 * @param sort the column to sort by, one {@link #sorts} takes
	 * @param descending true for the highest first
	 * @param offset how many to skip
	 * @param limit the most to return
	 * @param reader who reads it, whose tenant's sessions it lists
	 * @param readerSid the id of the reader's own session, which is marked {@code own}; null for none
	 * @return the page
	 * @throws IllegalArgumentException for a sort it doesn't take, which the caller refuses first
	 */
	public Page<SessionRow> list(Long userId, Through through, String sort, boolean descending, int offset, int limit,
			User reader, String readerSid) {
		if (!SORTS.containsKey(sort))
			throw new IllegalArgumentException("No sort by " + sort);
		Comparator<SessionRow> column = column(SORTS.get(sort), descending);
		List<Session> open = open(reader.getTenantId());
		Map<String, ApiToken> devices = ApiTokens.get().openedBy(open);
		List<SessionRow> rows = new ArrayList<>();
		Map<Long, PersonRef> people = new HashMap<>();
		for (Session session : open) {
			if (userId != null && session.getUserId() != userId)
				continue;
			ApiToken token = devices.get(session.getSid());
			Through by = token != null ? Through.DEVICE : Through.BROWSER;
			if (through != null && by != through)
				continue;
			PersonRef person = people.computeIfAbsent(session.getUserId(), id -> PersonRef.of(session.getUser()));
			rows.add(new SessionRow(keyOf(session.getSid()), person, by, token != null ? token.getName() : null,
					instant(session.getCreation()), instant(session.getLastRenew()),
					session.getClient() != null ? session.getClient().getAddress() : null,
					session.getSid().equals(readerSid)));
		}
		List<SessionRow> kept = rows.stream()
				.sorted(column.thenComparing(SessionRow::signedIn, Comparator.nullsLast(Comparator.naturalOrder()))
						.thenComparing(SessionRow::key))
				.toList();
		int from = Math.min(Math.max(offset, 0), kept.size());
		int to = (int) Math.min((long) from + Math.max(limit, 0), kept.size());
		return new Page<>(kept.subList(from, to), offset, limit, kept.size());
	}

	/**
	 * Sign Out: ends one session. A browser's session closes; a device's token is revoked, which closes every session
	 * it opened, so the device has to sign in again. Recorded straight after, aimed at the person, with what it was
	 * signed in through and, for a device, the device's name; never the session's id or a token.
	 *
	 * @param key the session's key, as {@link #list} gives it
	 * @param actor who signs it out
	 * @param actorSid the id of the actor's own session, which is refused; null for none
	 * @return false if no session open now of the actor's tenant has that key, which changes nothing
	 * @throws PersistenceException a refusal: {@link UserAdministration#ONLY_ADMINS},
	 *         {@link UserAdministration#YOUR_ACCOUNT_DISABLED}, or {@link OwnSession} for the actor's own session. Or
	 *         an error at data layer
	 */
	public boolean signOut(String key, User actor, String actorSid) throws PersistenceException {
		UserAdministration.get().requireEnabledAdmin(actor);
		Objects.requireNonNull(key, "key");
		Session session = open(actor.getTenantId()).stream().filter(open -> keyOf(open.getSid()).equals(key))
				.findFirst().orElse(null);
		if (session == null)
			return false;
		String sid = session.getSid();
		if (sid.equals(actorSid))
			throw new OwnSession();

		User user = session.getUser();
		ApiToken token = ApiTokens.get().openedBy(List.of(session)).get(sid);
		Map<String, Change> changes = new HashMap<>();
		if (token != null) {
			ApiTokens.get().revoke(token);
			changes.put("through", new Change(Through.DEVICE.code(), null));
			changes.put("device", new Change(token.getName(), null));
		} else {
			changes.put("through", new Change(Through.BROWSER.code(), null));
		}
		// A device's is closed by the revoke already, unless the token was revoked meanwhile
		SessionManager sessions = SessionManager.get();
		if (sessions.isOpen(sid))
			sessions.kill(sid);
		events.recordAfter(new AdminEvent(AdminArea.MONITORING, "session.signed-out", USER, user.getId(),
				PersonNames.recorded(user), changes), actor);
		return true;
	}

	/**
	 * @return the open sessions of the tenant on this node, of accounts that aren't system accounts
	 */
	private static List<Session> open(long tenantId) {
		return SessionManager.get().getSessions().stream()
				.filter(session -> session.isOpen() && session.getTenantId() == tenantId && session.getUser() != null
						&& session.getUser().getType() != User.Type.SYSTEM)
				.toList();
	}

	private static Instant instant(Date date) {
		return date != null ? date.toInstant() : null;
	}

	/** A text as it sorts: trimmed, ignoring case; null for none */
	private static String folded(String text) {
		return text == null ? null : text.strip().toLowerCase(Locale.ROOT);
	}

	/** A column's order, the highest first when descending, a missing value last either way */
	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static Comparator<SessionRow> column(Function<SessionRow, ? extends Comparable<?>> value,
			boolean descending) {
		Comparator<Comparable> order = descending ? Comparator.reverseOrder() : Comparator.naturalOrder();
		return Comparator.comparing((SessionRow row) -> (Comparable) value.apply(row), Comparator.nullsLast(order));
	}
}
