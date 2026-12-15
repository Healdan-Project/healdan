// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.token;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.core.security.user.UserHistoryDAO;
import com.logicaldoc.util.spring.Context;

/**
 * The one-time codes that hand a device token's person over to a web view (the helper's Save page spec, section
 * 7.1): the helper asks for a code with its token, and the web view redeems it for a CE session of its own, so the
 * page never sees the token. Each code is {@link #PREFIX} and 43 random characters, lives {@link #LIFETIME} and works
 * once.
 * <p>
 * Codes are kept in memory, by the SHA-256 of the code, never the code itself, with the token's id; a restart drops
 * them. A code is removed at its first {@link #redeem}, whatever comes of it, under this object's lock, so of two
 * redeems at once only one finds it. The map can't grow without end: every {@link #issue} first drops the codes that
 * have expired, and when {@value #MAX} are still waiting, it drops the oldest.
 * <p>
 * The session a redeem opens goes through CE's whole sign-in chain with a one-time key of its own
 * ({@link HandoverAuthenticator}), as a provider sign-in's does. It's marked with the token's id
 * ({@code ApiTokens.SESSION_TOKEN}), so revoking the token closes it and Signed In lists it as the device's, and as
 * handed over ({@link #HANDED_OVER}), which limits it to what the token may do. It isn't bound as the token's own
 * session, so the helper's API session stays as it is.
 * <p>
 * Nothing here logs a code or a key, and nothing it holds shows in a {@code toString}.
 */
@Component
public class Handovers {

	/** What starts a handover code, and the one-time key of the session a redeem opens */
	public static final String PREFIX = "hd_handover_";

	/** How long a code works */
	public static final Duration LIFETIME = Duration.ofSeconds(60);

	/** The dictionary entry that marks a CE session a redeem opened: {@code Boolean.TRUE} */
	public static final String HANDED_OVER = "healdan.handedOver";

	/** The most codes kept at once; past it, the oldest go */
	static final int MAX = 10_000;

	/**
	 * How many codes one token may ask for in {@link #WINDOW}: the helper's three pages, Save, Open and Properties, each
	 * ask for one as their window opens
	 */
	static final int PER_MINUTE = 30;

	/** The window {@link #PER_MINUTE} counts in */
	private static final Duration WINDOW = Duration.ofMinutes(1);

	/** How many tokens' requests are remembered at most; past it the one that asked least recently is forgotten */
	private static final int MAX_TOKENS = 10_000;

	private static final Logger log = LoggerFactory.getLogger(Handovers.class);

	/** What the lifetimes and the throttle are measured by; {@code HandoverTestHooks} moves it in tests */
	static volatile Clock clock = Clock.systemUTC();

	/** A code issued, by its hash */
	private record Issued(long tokenId, Instant expires) {
	}

	/**
	 * The redeem running on this thread.
	 *
	 * @param key the one-time key CE's chain is given
	 * @param user the person it stands for, already checked as the token's
	 */
	record Pending(String key, User user) {

		@Override
		public String toString() {
			return "Pending[user=" + user.getId() + "]";
		}
	}

	static final ThreadLocal<Pending> PENDING = new ThreadLocal<>();

	/** By the code's SHA-256, in the order they were issued, which is the order they expire in */
	private final LinkedHashMap<String, Issued> codes = new LinkedHashMap<>();

	/** Each token's requests in the window, oldest first, in the order the tokens last asked */
	private final Map<Long, Deque<Instant>> byToken = new LinkedHashMap<>(16, 0.75f, true);

	/**
	 * @return the bean in the application context
	 */
	public static Handovers get() {
		return Context.get(Handovers.class);
	}

	/**
	 * Counts a request for a code, and says whether it may go on: at most {@link #PER_MINUTE} in any minute for one
	 * token.
	 *
	 * @param tokenId the token's id
	 * @return false when the token has used its requests for the minute; the request isn't counted then
	 */
	public boolean allow(long tokenId) {
		Instant now = clock.instant();
		Instant since = now.minus(WINDOW);
		synchronized (byToken) {
			for (Iterator<Deque<Instant>> it = byToken.values().iterator(); it.hasNext();) {
				Deque<Instant> times = it.next();
				while (!times.isEmpty() && !times.peekFirst().isAfter(since))
					times.pollFirst();
				if (times.isEmpty())
					it.remove();
			}
			Deque<Instant> times = byToken.computeIfAbsent(tokenId, key -> new ArrayDeque<>());
			if (times.size() >= PER_MINUTE)
				return false;
			times.addLast(now);
			if (byToken.size() > MAX_TOKENS) {
				Iterator<Long> eldest = byToken.keySet().iterator();
				eldest.next();
				eldest.remove();
			}
			return true;
		}
	}

	/**
	 * Issues a code for a token. The caller has checked the token is usable; {@link #redeem} checks again.
	 *
	 * @param token the token's row
	 * @return the code, {@link #PREFIX} and 43 random characters; it works once, for {@link #LIFETIME}
	 */
	public String issue(ApiToken token) {
		String code = PREFIX + ApiTokens.randomPart();
		Issued issued = new Issued(token.getId(), clock.instant().plus(LIFETIME));
		String hash = ApiTokens.hash(code);
		synchronized (this) {
			sweep();
			while (codes.size() >= MAX) {
				Iterator<String> oldest = codes.keySet().iterator();
				oldest.next();
				oldest.remove();
			}
			codes.put(hash, issued);
		}
		return code;
	}

	/**
	 * Redeems a code: opens a CE session for the token's person, marked as handed over and as the token's. The code
	 * is removed first, whatever comes of the rest, so it never works twice.
	 *
	 * @param code the code, possibly null
	 * @param client the web view's client
	 * @return the new session, or empty if the code is unknown, used or expired, its token is no longer usable, its
	 *         person may not sign in now, or CE's chain or its throttle refuses
	 */
	public Optional<Session> redeem(String code, Client client) {
		if (code == null || !code.startsWith(PREFIX))
			return Optional.empty();
		String hash = ApiTokens.hash(code);
		Issued issued;
		synchronized (this) {
			issued = codes.remove(hash);
		}
		if (issued == null || !clock.instant().isBefore(issued.expires()))
			return Optional.empty();

		ApiTokens tokens = ApiTokens.get();
		Optional<ApiToken> token = tokens.usableById(issued.tokenId(), new Date());
		if (token.isEmpty())
			return Optional.empty();
		User user;
		try {
			user = HealdanTokenAuthenticator.get().signInUser(token.get());
		} catch (TokenRefusedException | PersistenceException e) {
			log.debug("A handover's person may not sign in: {}", e.getMessage());
			return Optional.empty();
		}

		Session session = openSession(user, client);
		if (session == null)
			return Optional.empty();
		boolean usable;
		try {
			session.getDictionary().put(ApiTokens.SESSION_TOKEN, issued.tokenId());
			session.getDictionary().put(HANDED_OVER, Boolean.TRUE);
			// A revocation before the mark couldn't find the session: check again now it's marked
			usable = tokens.usableById(issued.tokenId(), new Date()).isPresent();
		} catch (RuntimeException e) {
			// A session that may lack its marks, or whose token couldn't be checked, never stays open
			SessionManager.get().kill(session.getSid());
			throw e;
		}
		if (!usable) {
			SessionManager.get().kill(session.getSid());
			return Optional.empty();
		}
		nameTheDevice(session, token.get());
		return Optional.of(session);
	}

	/**
	 * Puts the token's name in place of the web view's browser on the session's sign-in in the person's history, the
	 * column the Audit Trail shows a sign-in by, so it names the device that opened the session (the helper's Save page
	 * spec, section 7.1a). CE wrote the row as the session opened. A failure leaves the browser's name there.
	 */
	private static void nameTheDevice(Session session, ApiToken token) {
		try {
			// A raw update: it leaves the row's ld_lastmodified and ld_recordversion as they are. By the user too, as
			// only ld_userid is indexed
			UserHistoryDAO.get().jdbcUpdate(
					"update ld_user_history set ld_device = :device where ld_userid = :userId and ld_sessionid = :sid"
							+ " and ld_event = :event",
					Map.of("device", Objects.requireNonNullElse(token.getName(), ApiTokens.UNNAMED), "userId",
							session.getUserId(), "sid", session.getSid(), "event", UserEvent.LOGIN.toKey()));
		} catch (PersistenceException | RuntimeException e) {
			// Hibernate turns a database error here into a runtime JDBCException. Only the class: the database's
			// message could quote the row, the session's id included
			log.warn("Couldn't name the device on a handed-over session's sign-in ({})", e.getClass().getName());
		}
	}

	/**
	 * Opens a CE session through CE's whole sign-in chain and its throttle, with a one-time key that stands for the
	 * person on this thread alone.
	 *
	 * @return the session, or null if the chain gave none or refused
	 */
	private static Session openSession(User user, Client client) {
		Pending pending = new Pending(PREFIX + ApiTokens.randomPart(), user);
		PENDING.set(pending);
		try {
			return SessionManager.get().newSession(pending.key(), client);
		} catch (AuthenticationException e) {
			log.debug("CE's sign-in chain refused a handover: {}", e.getMessage());
			return null;
		} finally {
			PENDING.remove();
		}
	}

	/**
	 * @param session a CE session, possibly null
	 * @return true if a redeem opened it: it may do only what its token may
	 */
	public static boolean handedOver(Session session) {
		return session != null && Boolean.TRUE.equals(session.getDictionary().get(HANDED_OVER));
	}

	/**
	 * @param key a session's key, as CE's chain was given it
	 * @return true if {@link #redeem} is opening a session on this thread with this one-time key
	 */
	public static boolean opening(String key) {
		Pending pending = PENDING.get();
		return pending != null && key != null && pending.key().equals(key);
	}

	/**
	 * @return how many codes are kept, expired ones included until the next {@link #issue}
	 */
	synchronized int size() {
		return codes.size();
	}

	/** Drops the expired codes at the head, the oldest */
	private void sweep() {
		Instant now = clock.instant();
		Iterator<Issued> entries = codes.values().iterator();
		while (entries.hasNext()) {
			if (now.isBefore(entries.next().expires()))
				break;
			entries.remove();
		}
	}
}
