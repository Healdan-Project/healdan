// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.signin;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.healdan.util.Savepoints;
import com.logicaldoc.healdan.web.PublicAddress;
import com.logicaldoc.util.spring.Context;

/**
 * Reset links for the sign-in page's Forgot Password (spec section 9): a person types their username, and if it's a
 * password account with an email address, the link goes to that address. The link carries a random token, of which
 * only the SHA-256 is kept. It works once, for {@link #LIFETIME}; a new request replaces the old link.
 * <p>
 * Nothing here says whether an account exists: {@link #request} never throws, and does nothing for a username it
 * can't use. A token is never logged, nor the username typed: a request is logged by the account's id.
 */
public final class PasswordResets {

	/** How long a link works */
	public static final Duration LIFETIME = Duration.ofMinutes(15);

	/** How long after one link another can be asked for, for the same account */
	public static final Duration MIN_GAP = Duration.ofMinutes(1);

	/** Where the page that takes the new password is, after the public address; the token follows the {@code #} */
	public static final String LINK_PATH = "/signin/new-password#";

	/** LogicalDOC's password request email, which holds a link */
	static final String TEMPLATE = "psw.rec2";

	/** The setting that shows Forgot Password at all */
	static final String SHOW = "gui.lostpassword.show";

	/** Rows are kept this long past their expiry, then deleted by the next request */
	private static final Duration KEEP = Duration.ofDays(1);

	/** The class of the advisory lock that makes one account's requests take turns (its key is the account) */
	static final int REQUEST_LOCK_CLASS = 0x48445752;

	private static final Logger log = LoggerFactory.getLogger(PasswordResets.class);

	private static final SecureRandom RANDOM = new SecureRandom();

	/** What the links are timed by; {@code PasswordResetTestHooks} moves it */
	static volatile Clock clock = Clock.systemUTC();

	/** How many requests one address may make in {@link #ADDRESS_WINDOW} */
	public static final int MAX_PER_ADDRESS = 10;

	/** The window {@link #MAX_PER_ADDRESS} counts in */
	public static final Duration ADDRESS_WINDOW = Duration.ofMinutes(15);

	/** How many addresses are remembered at most; past it the oldest is forgotten */
	private static final int MAX_ADDRESSES = 10_000;

	/** How many requests may wait for the worker; past it a request is dropped, with a warn */
	static final int QUEUE = 100;

	/** Each address's requests in the window, oldest first, in the order the addresses last asked */
	private static final Map<String, Deque<Instant>> BY_ADDRESS = new LinkedHashMap<>(16, 0.75f, true);

	/**
	 * The one thread that handles requests, lookup, link and email alike, so the request's answer takes as long
	 * whoever is named, and a flood of requests holds one thread, never one per email
	 */
	static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
			new ArrayBlockingQueue<>(QUEUE), work -> {
				Thread thread = new Thread(work, "healdan-password-reset");
				thread.setDaemon(true);
				return thread;
			}, (work, pool) -> log.warn("Too many password reset requests are waiting: one was dropped"));

	private PasswordResets() {
	}

	/**
	 * @return true if Forgot Password can work: the install has a public address, outgoing email is set up, and the
	 *         default tenant's {@value #SHOW} is true (LogicalDOC's default)
	 */
	public static boolean offered() {
		return PublicAddress.configured().isPresent() && OutgoingEmail.isSetUp()
				&& Context.get().getConfig().getTenantBoolean(Tenant.DEFAULT_NAME, SHOW, true);
	}

	/**
	 * Counts a request from an address, and says whether it may go on: at most {@link #MAX_PER_ADDRESS} in
	 * {@link #ADDRESS_WINDOW}, whatever usernames they name, so one address can't make Healdan email every account.
	 *
	 * @param address the request's address, possibly null
	 * @return false when the address has used its requests for the window; the request isn't counted then
	 */
	public static boolean allowFrom(String address) {
		Instant now = clock.instant();
		Instant since = now.minus(ADDRESS_WINDOW);
		synchronized (BY_ADDRESS) {
			for (Iterator<Deque<Instant>> it = BY_ADDRESS.values().iterator(); it.hasNext();) {
				Deque<Instant> times = it.next();
				while (!times.isEmpty() && !times.peekFirst().isAfter(since))
					times.pollFirst();
				if (times.isEmpty())
					it.remove();
			}
			Deque<Instant> times = BY_ADDRESS.computeIfAbsent(StringUtils.defaultString(address),
					key -> new ArrayDeque<>());
			if (times.size() >= MAX_PER_ADDRESS)
				return false;
			times.addLast(now);
			if (BY_ADDRESS.size() > MAX_ADDRESSES) {
				Iterator<String> eldest = BY_ADDRESS.keySet().iterator();
				eldest.next();
				eldest.remove();
			}
			return true;
		}
	}

	/** Forgets every address's requests; for tests */
	static void forgetAddresses() {
		synchronized (BY_ADDRESS) {
			BY_ADDRESS.clear();
		}
	}

	/**
	 * Hands the request to the worker and returns at once: there it writes a link and emails it, for an account of
	 * the default tenant that has a password, is enabled and has an email address, while {@link #offered()};
	 * otherwise it does nothing. Never throws.
	 *
	 * @param username what the person typed
	 */
	public static void request(String username) {
		WORKER.execute(() -> handle(username));
	}

	/** {@link #request}'s work, on the worker */
	private static void handle(String username) {
		try {
			if (username == null || !offered())
				return;
			User user = UserDAO.get().getUser(username.trim());
			if (!eligible(user) || StringUtils.isBlank(user.getEmail()))
				return;
			String token = newToken();
			String link = PublicAddress.configured().orElseThrow().base() + LINK_PATH + token;
			Boolean written = transaction().execute(status -> write(user, token));
			if (Boolean.TRUE.equals(written)) {
				log.info("A password reset link was made for the account {}", user.getId());
				send(user, link);
			}
		} catch (Exception e) {
			log.error("Couldn't make a password reset link: {}", e.getClass().getSimpleName());
		}
	}

	/**
	 * @param user an account, possibly null
	 * @return true if its password can be reset by a link: an account of the default tenant, with a password of its
	 *         own, not a system account, and enabled
	 */
	static boolean eligible(User user) {
		return user != null && user.getTenantId() == Tenant.DEFAULT_ID && user.getSource() == UserSource.DEFAULT
				&& user.getType() != User.Type.SYSTEM && user.isEnabled();
	}

	/**
	 * @param token a token from a link
	 * @return the account's username if the link is in time and unused and its account is still eligible, else
	 *         empty; changes nothing
	 */
	public static Optional<String> check(String token) {
		if (token == null)
			return Optional.empty();
		List<Row> rows = jdbc().query(
				"select hd_userid, hd_expires, hd_used from hd_password_reset where hd_hash = ?",
				(rs, n) -> new Row(rs.getLong(1), rs.getObject(2, LocalDateTime.class), rs.getObject(3,
						LocalDateTime.class)),
				ApiTokens.hash(token));
		if (rows.isEmpty() || !rows.get(0).usable(now()))
			return Optional.empty();
		try {
			User user = UserDAO.get().findById(rows.get(0).userId());
			return eligible(user) ? Optional.ofNullable(user.getUsername()) : Optional.empty();
		} catch (PersistenceException e) {
			throw new IllegalStateException("Couldn't read the account of a password reset link", e);
		}
	}

	/**
	 * Uses a link once, in one transaction: the row is locked, so two completions of one token can't both win. If
	 * {@code change} throws, nothing is kept and the link stays usable.
	 *
	 * @param <T> what the change answers
	 * @param token a token from a link
	 * @param change what to do with the account, such as set its password
	 * @return what the change answered; empty if the link is unknown, used or late, or its account is no longer eligible, in which case
	 *         {@code change} isn't called and the link isn't used
	 */
	public static <T> Optional<T> complete(String token, Function<User, T> change) {
		if (token == null)
			return Optional.empty();
		return transaction().execute(status -> {
			List<Row> rows = jdbc().query(
					"select hd_userid, hd_expires, hd_used, hd_id from hd_password_reset where hd_hash = ? for update",
					(rs, n) -> new Row(rs.getLong(1), rs.getObject(2, LocalDateTime.class),
							rs.getObject(3, LocalDateTime.class), rs.getLong(4)),
					ApiTokens.hash(token));
			if (rows.isEmpty() || !rows.get(0).usable(now()))
				return Optional.<T>empty();
			User user;
			try {
				user = UserDAO.get().findById(rows.get(0).userId(), true);
			} catch (PersistenceException e) {
				throw new IllegalStateException("Couldn't read the account of a password reset link", e);
			}
			if (!eligible(user))
				return Optional.<T>empty();
			T result = change.apply(user);
			jdbc().update("update hd_password_reset set hd_used = ? where hd_id = ?", now(), rows.get(0).id());
			log.info("A password reset link was used for the account {}", user.getId());
			return Optional.ofNullable(result);
		});
	}

	/**
	 * Marks the account's live links used, in the caller's transaction when there is one, inside a savepoint, so a
	 * failure here leaves the caller's transaction as it was: {@link PasswordResetUserListener}'s, as a password
	 * changed another way voids a link asked for before
	 *
	 * @param userId the account
	 */
	public static void voidLinks(long userId) {
		JdbcTemplate jdbc = jdbc();
		Savepoints.run(jdbc, () -> {
			jdbc.update("update hd_password_reset set hd_used = ? where hd_userid = ? and hd_used is null", now(),
					userId);
		});
	}

	/** Writes the account's new link, unless it has one younger than {@link #MIN_GAP}; true if written */
	private static boolean write(User user, String token) {
		// Held to the commit: a second request for the account waits, then sees this one's row
		jdbc().queryForList("select pg_advisory_xact_lock(?, ?)", REQUEST_LOCK_CLASS, Long.hashCode(user.getId()));
		LocalDateTime now = now();
		jdbc().update("delete from hd_password_reset where hd_expires < ?", now.minus(KEEP));
		LocalDateTime last = jdbc().queryForObject("select max(hd_created) from hd_password_reset where hd_userid = ?",
				LocalDateTime.class, user.getId());
		if (last != null && last.plus(MIN_GAP).isAfter(now))
			return false;
		jdbc().update("update hd_password_reset set hd_used = ? where hd_userid = ? and hd_used is null", now,
				user.getId());
		jdbc().update("insert into hd_password_reset (hd_tenantid, hd_userid, hd_hash, hd_created, hd_expires) "
				+ "values (?, ?, ?, ?, ?)", user.getTenantId(), user.getId(), ApiTokens.hash(token), now,
				now.plus(LIFETIME));
		return true;
	}

	/** Emails the link, on the worker, once the link's transaction has committed */
	private static void send(User user, String link) {
		try {
			// Never kept as a copy of sent email: the link chooses the account's password while it lasts
			OutgoingEmail.sendPrivateTemplate(user, TEMPLATE, new HashMap<>(
					Map.of("url", link, "product", "Healdan", "user", user)));
		} catch (Exception e) {
			// The cause's own words, as TemporaryPasswords logs them: the mail server's answer says what to fix
			log.error("Couldn't email a password reset link to the account {}: {}", user.getId(), e.toString());
		}
	}

	private static String newToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static LocalDateTime now() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static TransactionTemplate transaction() {
		return new TransactionTemplate(Context.get(PlatformTransactionManager.class));
	}

	/** A stored link */
	private record Row(long userId, LocalDateTime expires, LocalDateTime used, long id) {

		Row(long userId, LocalDateTime expires, LocalDateTime used) {
			this(userId, expires, used, 0);
		}

		boolean usable(LocalDateTime now) {
			return used == null && expires.isAfter(now);
		}
	}
}
