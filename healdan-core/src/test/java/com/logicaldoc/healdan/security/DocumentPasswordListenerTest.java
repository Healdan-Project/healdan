// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.crypt.Encrypter;
import com.logicaldoc.util.spring.Context;
import com.logicaldoc.webservice.soap.endpoint.SoapDocumentService;

/**
 * No document can be given a password, on any route, administrators' included (issue #345); a password a document has
 * from before stays until it's taken off, which stays allowed.
 */
public class DocumentPasswordListenerTest extends AbstractHealdanTestCase {

	private static final String REFUSAL = "Healdan doesn't protect documents with a password.";

	private final HealdanFixtures fx = new HealdanFixtures();

	private User boss;

	private Folder documents;

	private Document doc;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());

		boss = fx.user("boss", Group.GROUP_ADMIN);
		Folder store = fx.store("Main");
		Folder workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		doc = fx.upload(documents, "will.txt", "the will", boss);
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

	/** @return the document's stored password, and each of its versions', null for none */
	private List<String> passwords(Document document) {
		List<String> all = new ArrayList<>();
		all.add(jdbc().queryForObject("select ld_password from ld_document where ld_id = ?", String.class,
				document.getId()));
		all.addAll(jdbc().queryForList("select ld_password from ld_version where ld_documentid = ? order by ld_id",
				String.class, document.getId()));
		return all;
	}

	private static void assertNone(List<String> passwords) {
		for (String password : passwords)
			assertNull(passwords.toString(), password);
	}

	private static void assertRefused(ThrowingRunnable call) throws Exception {
		try {
			call.run();
			fail("A document was given a password");
		} catch (HealdanRuleException e) {
			assertEquals(REFUSAL, e.getMessage());
		}
	}

	@FunctionalInterface
	private interface ThrowingRunnable {
		void run() throws Exception;
	}

	/** Gives the document a password with JDBC, past the listeners, as one protected before Healdan has it */
	private String protectFromBefore(Document document) throws Exception {
		String hash = Encrypter.encodeSHA256("from before");
		jdbc().update("update ld_document set ld_password = ? where ld_id = ?", hash, document.getId());
		jdbc().update("update ld_version set ld_password = ? where ld_documentid = ?", hash, document.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(document.getId()));
		return hash;
	}

	// What the Classic Interface's Password Protect calls, after its permission check
	@Test
	public void testSetPasswordRefused() throws Exception {
		assertRefused(() -> DocumentDAO.get().setPassword(doc.getId(), "secret", fx.documentHistory(boss)));
		assertNone(passwords(doc));
		// The admin user too
		assertRefused(() -> DocumentDAO.get().setPassword(doc.getId(), "secret", fx.documentHistory(fx.admin())));
		assertNone(passwords(doc));
	}

	// REST's setPassword, which hands the call to SOAP's code, whose endpoints Healdan removes
	@Test
	public void testWebServiceRefused() throws Exception {
		Session session = SessionManager.get().newSession(boss.getUsername(), HealdanFixtures.PASSWORD,
				(Client) null);
		try {
			assertRefused(() -> new SoapDocumentService().setPassword(session.getSid(), doc.getId(), "secret"));
			assertNone(passwords(doc));
		} finally {
			SessionManager.get().kill(session.getSid());
		}
	}

	// Any other store that brings a password: a new document carrying one, a password changed for another
	@Test
	public void testAnyStoreThatBringsAPasswordRefused() throws Exception {
		Document vo = new Document();
		vo.setFileName("memo.txt");
		vo.setFolder(documents);
		vo.setTenantId(Tenant.DEFAULT_ID);
		vo.setLanguage("en");
		vo.setDecodedPassword("secret");
		assertRefused(() -> DocumentManager.get().create(
				new ByteArrayInputStream("a memo".getBytes(StandardCharsets.UTF_8)), vo, fx.documentHistory(boss)));
		assertEquals(0, (int) jdbc().queryForObject(
				"select count(*) from ld_document where ld_filename = 'memo.txt'", Integer.class));

		String before = protectFromBefore(doc);
		Document changed = DocumentDAO.get().findById(doc.getId(), true);
		changed.setDecodedPassword("another");
		assertRefused(() -> DocumentDAO.get().store(changed, fx.documentHistory(boss)));
		assertEquals(before, passwords(doc).get(0));
	}

	// A password from before stays through other changes, and taking it off stays allowed
	@Test
	public void testPasswordFromBeforeKeptAndTakenOff() throws Exception {
		String before = protectFromBefore(doc);

		Document renamed = DocumentDAO.get().findById(doc.getId(), true);
		renamed.setFileName("testament.txt");
		DocumentDAO.get().store(renamed, fx.documentHistory(boss));
		assertEquals("testament.txt", DocumentDAO.get().findById(doc.getId()).getFileName());
		assertEquals(before, passwords(doc).get(0));

		// An administrator takes it off without the password, as the Classic Interface's Unprotect lets one
		DocumentDAO.get().unsetPassword(doc.getId(), fx.documentHistory(boss));
		assertNone(passwords(doc));

		// And it can't be put back
		assertRefused(() -> DocumentDAO.get().setPassword(doc.getId(), "from before", fx.documentHistory(boss)));
		assertNone(passwords(doc));
	}
}
