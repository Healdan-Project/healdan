// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;

/**
 * Closes a person's open LogicalDOC sessions on this node: the web page's and those a device token opened, whether
 * they signed in as themselves or as another account that lets them act as it ({@code carol>bob}). Disable, Reset
 * Password and Sign Out Everywhere close them once their change has committed, and so does linking an account to a
 * sign-in provider ({@code SignInAccounts}).
 * <p>
 * A session is closed by its id ({@link SessionManager#kill}), never through the request that asks, so the
 * administrator's own session stays open unless it's the person's. Only the sessions in this node's pool can be found.
 */
public final class PersonSessions {

	private static final Logger log = LoggerFactory.getLogger(PersonSessions.class);

	/**
	 * How many sessions a close closed, and how many it couldn't check or close
	 *
	 * @param closed the sessions closed
	 * @param failed the sessions that couldn't be checked or closed, or 1 when the sessions couldn't be read
	 */
	public record Closed(int closed, int failed) {
	}

	private PersonSessions() {
	}

	/**
	 * Closes every open session of the account on this node, whoever impersonated it, and every one the person opened
	 * as another account. It never throws: a session that can't be checked or closed is logged at debug and left, and
	 * the others are closed all the same.
	 *
	 * @param userId the account's id
	 * @param username the account's username, as stored
	 * @return how many sessions it closed
	 */
	public static int closeAll(long userId, String username) {
		return closeAllBut(userId, username, null);
	}

	/**
	 * Closes every open session of the account on this node but one, as {@link #closeAll} does: the person's own
	 * Change Password leaves open the session that changed it.
	 *
	 * @param userId the account's id
	 * @param username the account's username, as stored
	 * @param keptSid the id of the session left open, or null for none
	 * @return how many sessions it closed
	 */
	public static int closeAllBut(long userId, String username, String keptSid) {
		Closed closed = close(userId, username, keptSid);
		if (closed.failed() > 0)
			log.warn("Couldn't check or close {} of the sessions of account {}; an administrator can kill them in the "
					+ "Sessions list", closed.failed(), userId);
		return closed.closed();
	}

	/**
	 * Closes every open session of the account on this node and every one it opened as another account, as
	 * {@link #closeAll} does, and says how many it couldn't check or close. A session opened as another account names
	 * the account that opened it by its username, as stored. Each session is checked and closed on its own, so one that
	 * fails doesn't keep the others open. It never throws.
	 *
	 * @param userId the account's id
	 * @param username the account's username, as stored
	 * @return how many it closed, and how many it couldn't check or close
	 */
	public static Closed close(long userId, String username) {
		return close(userId, username, null);
	}

	/**
	 * Closes the sessions one account has open as another, once it may no longer sign in as it; the other's own
	 * sessions, and those the first opened as itself, stay open. It never throws, as {@link #closeAll}.
	 *
	 * @param userId the account signed in as
	 * @param impersonator the username, as stored, of the account that opened the sessions
	 * @return how many sessions it closed
	 */
	public static int closeOpenedAs(long userId, String impersonator) {
		Closed closed = close(session -> accounts(session, userId) && openedAsAnother(session, impersonator));
		if (closed.failed() > 0)
			log.warn("Couldn't check or close {} of the sessions opened as account {}", closed.failed(), userId);
		return closed.closed();
	}

	private static Closed close(Long userId, String username, String keptSid) {
		return close(session -> !session.getSid().equals(keptSid)
				&& (accounts(session, userId) || openedAsAnother(session, username)));
	}

	private static Closed close(Predicate<Session> which) {
		int closed = 0;
		int failed = 0;
		try {
			SessionManager sessions = SessionManager.get();
			// newSession holds this lock while it signs in, so a sign-in that read the account before the
			// commit has its session in the pool by now, and one that starts later finds the password gone.
			// Healdan never decides a sign-in inside newSession, so a caller's lock, held here, is never taken the
			// other way round.
			synchronized (sessions) {
				for (Session session : sessions.getSessions()) {
					try {
						if (session.isOpen() && which.test(session)) {
							sessions.kill(session.getSid());
							closed++;
						}
					} catch (RuntimeException e) {
						failed++;
						log.debug("A session couldn't be checked or closed", e);
					}
				}
			}
		} catch (RuntimeException e) {
			failed++;
			log.debug("The sessions couldn't be read", e);
		}
		return new Closed(closed, failed);
	}

	/** Whether the session is the account's own: it signed in as it, whoever impersonated it */
	private static boolean accounts(Session session, Long userId) {
		return userId != null && session.getUser() != null && session.getUserId() == userId;
	}

	/** Whether the account opened the session as another account: the session names it as its impersonator */
	private static boolean openedAsAnother(Session session, String username) {
		return username != null && username.equals(session.getImpersonator());
	}
}
