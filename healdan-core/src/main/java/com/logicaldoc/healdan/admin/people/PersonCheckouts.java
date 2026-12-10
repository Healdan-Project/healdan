// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentHistoryDAO;
import com.logicaldoc.core.document.DocumentStatus;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.admin.PersonRef;
import com.logicaldoc.healdan.matter.Client;
import com.logicaldoc.healdan.matter.ClientDAO;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterDisplay;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.token.DeviceHolds;
import com.logicaldoc.util.spring.Context;

/**
 * The documents a person has checked out, or everyone has, as the User app's Checked Out to Me reads them for its
 * reader, but every one of them, as an administrator reads every document: documents with a doc # in a Store, no
 * shortcut, none in the Trash, locks left out. A person's page reads one person's ({@link #of}); Monitoring's Checked
 * Out everyone's ({@link #rows}, through {@link AllCheckouts}).
 */
final class PersonCheckouts {

	private PersonCheckouts() {
	}

	/**
	 * @param userId a person
	 * @return their check-outs, the latest first, then by doc #, highest first
	 */
	static List<CheckedOut> of(long userId) {
		List<CheckedOut> held = new ArrayList<>(rows(userId, null).stream().map(CheckoutRow::checkout).toList());
		held.sort(Comparator.comparing(CheckedOut::since, Comparator.nullsLast(Comparator.reverseOrder()))
				.thenComparing(Comparator.comparingLong(CheckedOut::docNumber).reversed()));
		return held;
	}

	/**
	 * @param userId a person, or null for everyone
	 * @param tenantId only the documents of this tenant; null for any, as a person's are their tenant's
	 * @return the check-outs the API shows, each with its holder, in no order
	 */
	static List<CheckoutRow> rows(Long userId, Long tenantId) {
		try {
			List<CheckoutRow> rows = new ArrayList<>();
			Map<Long, PersonRef> holders = new HashMap<>();
			for (Document doc : shown(userId, tenantId)) {
				Matter matter = MatterLocator.get().locate(doc.getFolder().getId()).matter();
				CheckedOut.Matter brief = null;
				if (matter != null) {
					Client client = ClientDAO.get().findById(matter.getClientId());
					brief = new CheckedOut.Matter(matter.getId(),
							MatterDisplay.number(client.getNumber(), matter.getNumber()), matter.getName());
				}
				DeviceHolds.Held device = DeviceHolds.get().held(doc).orElse(null);
				CheckedOut held = new CheckedOut(Long.parseLong(doc.getCustomId()), doc.getFileVersion(),
						doc.getFileName(), brief, since(doc), device != null ? device.name() : null,
						device != null ? device.row().getDevice() : null,
						device != null ? device.row().getApp() : null);
				rows.add(new CheckoutRow(held, holder(doc.getLockUserId(), holders)));
			}
			return rows;
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't list the check-outs" + (userId != null ? " of user " + userId : ""),
					e);
		}
	}

	/**
	 * @param userId a person
	 * @return how many documents {@link #of} lists
	 */
	static int count(long userId) {
		return shown(userId, null).size();
	}

	/**
	 * @param userId a person, or null for everyone
	 * @param tenantId only the documents of this tenant; null for any
	 * @return the documents checked out to the person, or to anyone, that the API shows: with a doc # and in a
	 *         Store, no shortcut, none in the Trash
	 */
	private static List<Document> shown(Long userId, Long tenantId) {
		try {
			List<Document> shown = new ArrayList<>();
			// Read here rather than through CE's findByLockUserAndStatus, which logs a failure and answers none: a
			// failed read fails the request, never passing for nothing checked out
			JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
			List<Long> ids = userId != null
					? jdbc.queryForList("select ld_id from ld_document where ld_deleted = 0 and ld_status = ?"
							+ " and ld_lockuserid = ?", Long.class, DocumentStatus.CHECKEDOUT.ordinal(), userId)
					: jdbc.queryForList("select ld_id from ld_document where ld_deleted = 0 and ld_status = ?",
							Long.class, DocumentStatus.CHECKEDOUT.ordinal());
			for (long id : ids) {
				Document doc = DocumentDAO.get().findById(id);
				if (doc != null && (tenantId == null || doc.getTenantId() == tenantId) && doc.getDeleted() == 0
						&& doc.getDocRef() == null && doc.getLockUserId() != null
						&& numbered(doc.getCustomId())
						&& MatterLocator.get().locate(doc.getFolder().getId()).isUnderAStore())
					shown.add(doc);
			}
			return shown;
		} catch (PersistenceException e) {
			throw new IllegalStateException(
					"Can't read the check-outs" + (userId != null ? " of user " + userId : ""), e);
		}
	}

	/** Who holds a check-out, each person read once a list */
	private static PersonRef holder(long userId, Map<Long, PersonRef> holders) throws PersistenceException {
		PersonRef known = holders.get(userId);
		if (known != null)
			return known;
		User user = UserDAO.get().findById(userId);
		// An account that's gone is named by its id, as nothing else names it
		PersonRef holder = user != null ? PersonRef.of(user)
				: new PersonRef(userId, String.valueOf(userId), String.valueOf(userId));
		holders.put(userId, holder);
		return holder;
	}

	/** Whether a doc # is one the API shows: digits, at most 18 */
	private static boolean numbered(String customId) {
		return customId != null && !customId.isEmpty() && customId.length() <= 18
				&& customId.chars().allMatch(c -> c >= '0' && c <= '9');
	}

	/** When the holder checked the document out: their latest check-out of it */
	private static Instant since(Document doc) throws PersistenceException {
		if (doc.getLockUserId() == null)
			return null;
		// A missing date last, where PostgreSQL would put it first in a descending sort
		List<DocumentHistory> latest = DocumentHistoryDAO.get().findByWhere(
				"_entity.docId = :docId and _entity.event = :event and _entity.userId = :userId",
				Map.of("docId", doc.getId(), "event", DocumentEvent.CHECKEDOUT.toKey(), "userId", doc.getLockUserId()),
				"_entity.date desc nulls last, _entity.id desc", 1);
		return latest.isEmpty() || latest.get(0).getDate() == null ? null : latest.get(0).getDate().toInstant();
	}
}
