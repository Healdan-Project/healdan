// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.crypt.Encrypter;
import com.logicaldoc.util.spring.Context;

/**
 * The one-time step that takes every document's password off (issue #390), so that nothing is left which only the
 * Classic Interface could open.
 */
public class ClearDocumentPasswordsSeedTest extends AbstractHealdanTestCase {

	private static final String MARKER = "seed.clear-document-passwords";

	private final HealdanFixtures fx = new HealdanFixtures();

	private Document will;

	private Document deed;

	private Document memo;

	@Before
	public void createLayout() throws Exception {
		User boss = fx.user("boss", Group.GROUP_ADMIN);
		Folder store = fx.store("Main");
		Folder workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		Folder documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		will = fx.upload(documents, "will.txt", "the will", boss);
		deed = fx.upload(documents, "deed.txt", "the deed", boss);
		memo = fx.upload(documents, "memo.txt", "a memo", boss);
		HealdanFixtures.awaitVersionSaves();
	}

	@After
	@Override
	public void tearDown() throws IOException {
		try {
			HealdanFixtures.awaitVersionSaves();
		} catch (Exception e) {
			// The database goes anyway
		}
		super.tearDown();
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	/** Gives the document a password with JDBC, past the listeners, as one protected before Healdan has it */
	private static void protect(Document document) throws Exception {
		String hash = Encrypter.encodeSHA256("from before");
		jdbc().update("update ld_document set ld_password = ? where ld_id = ?", hash, document.getId());
		jdbc().update("update ld_version set ld_password = ? where ld_documentid = ?", hash, document.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(document.getId()));
	}

	private static int protectedRows() {
		return jdbc().queryForObject("select (select count(*) from ld_document where ld_password is not null)"
				+ " + (select count(*) from ld_version where ld_password is not null)", Integer.class);
	}

	private static List<Map<String, Object>> entries(Document document) {
		return jdbc().queryForList("select ld_username, ld_userlogin, ld_userid, ld_comment, ld_filename, ld_path"
				+ " from ld_history where ld_docid = ? and ld_event = 'event.password.unprotected'", document.getId());
	}

	private static void runAgain() {
		jdbc().update("delete from hd_setting where name = ?", MARKER);
		Context.get(SeedRunner.class).runPending();
	}

	@Test
	public void testTakesEveryPasswordOffAndRecordsIt() throws Exception {
		protect(will);
		// A protected document in the Trash comes back without its password too, with nothing recorded
		protect(deed);
		jdbc().update("update ld_document set ld_deleted = 1 where ld_id = ?", deed.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(deed.getId()));
		assertTrue(protectedRows() >= 4);

		runAgain();

		assertEquals(0, protectedRows());
		assertNull(DocumentDAO.get().findById(will.getId()).getPassword());

		List<Map<String, Object>> recorded = entries(will);
		assertEquals(1, recorded.size());
		Map<String, Object> entry = recorded.get(0);
		assertEquals("System", entry.get("ld_username"));
		assertEquals("_system", entry.get("ld_userlogin"));
		assertEquals(User.USERID_SYSTEM, ((Number) entry.get("ld_userid")).longValue());
		assertEquals(ClearDocumentPasswordsSeed.COMMENT, entry.get("ld_comment"));
		assertEquals("will.txt", entry.get("ld_filename"));
		assertTrue(String.valueOf(entry.get("ld_path")), String.valueOf(entry.get("ld_path")).contains("Documents"));
		assertTrue(entries(deed).isEmpty());
		assertTrue(entries(memo).isEmpty());

		// It isn't a change: the feeds of recent work read other events
		assertTrue(!HealdanConstants.CHANGE_EVENT_KEYS.contains("event.password.unprotected"));
	}

	// An empty password protects nothing: it goes too, with nothing recorded, even where no document has a real one
	@Test
	public void testEmptyPasswordsGoToo() throws Exception {
		jdbc().update("update ld_document set ld_password = '' where ld_id = ?", memo.getId());
		jdbc().update("update ld_version set ld_password = '' where ld_documentid = ?", memo.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(memo.getId()));
		assertTrue(protectedRows() >= 1);

		runAgain();

		assertEquals(0, protectedRows());
		assertTrue(entries(memo).isEmpty());
	}

	@Test
	public void testNothingToDoWithoutPasswords() throws Exception {
		runAgain();

		assertEquals(0, protectedRows());
		assertEquals(0, (int) jdbc().queryForObject(
				"select count(*) from ld_history where ld_event = 'event.password.unprotected'", Integer.class));
	}
}
