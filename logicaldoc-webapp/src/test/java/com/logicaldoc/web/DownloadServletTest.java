// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.web;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InputStream;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;

import org.junit.Test;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentAccessControlEntry;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.FolderAccessControlEntry;
import com.logicaldoc.core.document.Version;
import com.logicaldoc.core.document.VersionDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.util.io.ResourceUtil;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.servlet.MockServletRequest;

/**
 * Healdan: {@code /download}, which still answers now that the Classic
 * Interface is gone, gives a document to whom its own ACL grants DOWNLOAD,
 * though its folder is out of their reach (Roadmap M1, decision D7), and
 * refuses one without it. The cases came from {@code DocumentOnlyGrantTest},
 * deleted with the Classic Interface's services.
 * <p>
 * Alice and Bob aren't in IT. A PDF in Secured Documents, a folder only IT can
 * read, gives Alice READ, DOWNLOAD and PREVIEW in its own ACL. Bob has no grant
 * at all.
 */
public class DownloadServletTest extends AbstractWPTestCase {

	/** The password of the users this test creates */
	private static final String PASSWORD = "Kx7!Rmq-Tz8vW";

	private Folder secured;

	private Document doc;

	private Version version;

	/** The PDF's bytes */
	private byte[] content;

	@Override
	protected List<String> getPluginArchives() {
		return List.of("/logicaldoc-core-plugin.jar");
	}

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		try {
			createCase();
		} catch (Exception e) {
			throw new IOException(e);
		}
	}

	@Test
	public void testADocumentOnlyGranteeDownloads() throws Exception {
		long alice = UserDAO.get().findByUsername("alice").getId();
		assertFalse(FolderDAO.get().isReadAllowed(secured.getId(), alice));

		prepareSession("alice", PASSWORD);
		MemoryResponse download = download();
		assertNull(download.error());
		assertEquals(200, download.getStatus());
		assertArrayEquals(content, download.bytes());
	}

	@Test
	public void testOneWithoutDownloadIsRefused() throws Exception {
		long bob = UserDAO.get().findByUsername("bob").getId();
		assertFalse(FolderDAO.get().isReadAllowed(secured.getId(), bob));
		assertTrue(DocumentDAO.get().getAllowedPermissions(doc.getId(), bob).isEmpty());

		prepareSession("bob", PASSWORD);
		MemoryResponse download = download();
		assertEquals(500, download.getStatus());
		assertEquals("You don't have the DOWNLOAD permission", download.error());
		assertEquals(0, download.bytes().length);
	}

	private void createCase() throws Exception {
		Group it = new Group();
		it.setName("IT");
		it.setTenantId(Tenant.DEFAULT_ID);
		GroupDAO.get().store(it);
		User alice = user("alice");
		user("bob");

		// A folder only IT can read
		Folder vo = new Folder("Secured Documents");
		vo.setTenantId(Tenant.DEFAULT_ID);
		secured = FolderDAO.get().create(FolderDAO.get().findById(Folder.DEFAULTWORKSPACEID), vo, false,
				folderHistory());
		secured = FolderDAO.get().findById(secured.getId(), true);
		secured.setSecurityRef(null);
		secured.getAccessControlList().clear();
		FolderAccessControlEntry itFolder = new FolderAccessControlEntry(it.getId());
		itFolder.grantPermissions(EnumSet.of(Permission.READ, Permission.WRITE, Permission.DOWNLOAD,
				Permission.PREVIEW, Permission.ADD));
		secured.addAccessControlEntry(itFolder);
		FolderDAO.get().store(secured, folderHistory());

		// A PDF in it, uploaded by the admin
		try (InputStream in = ResourceUtil.getInputStream("pdf1.pdf")) {
			content = in.readAllBytes();
		}
		Document docVO = new Document();
		docVO.setFileName("secured.pdf");
		docVO.setFolder(secured);
		docVO.setTenantId(Tenant.DEFAULT_ID);
		docVO.setLanguage("en");
		DocumentHistory transaction = new DocumentHistory();
		transaction.setSession(session);
		doc = DocumentManager.get().create(ResourceUtil.getInputStream("pdf1.pdf"), docVO, transaction)
				.getDocument();
		version = awaitFirstVersion(doc.getId());

		// Its own ACL, as its Security tab saved it: what the folder grants, and Alice
		Document current = DocumentDAO.get().findById(doc.getId(), true);
		DocumentAccessControlEntry itDocument = new DocumentAccessControlEntry(it.getId());
		itDocument.grantPermissions(EnumSet.of(Permission.READ, Permission.WRITE, Permission.DOWNLOAD,
				Permission.PREVIEW));
		current.addAccessControlEntry(itDocument);
		DocumentAccessControlEntry grant = new DocumentAccessControlEntry(alice.getUserGroup().getId());
		grant.grantPermissions(EnumSet.of(Permission.READ, Permission.DOWNLOAD, Permission.PREVIEW));
		current.addAccessControlEntry(grant);
		DocumentHistory permission = new DocumentHistory();
		permission.setSession(session);
		permission.setEvent(DocumentEvent.PERMISSION);
		DocumentDAO.get().store(current, permission);
		doc = DocumentDAO.get().findById(doc.getId());
	}

	private MemoryResponse download() {
		MockServletRequest request = new MockServletRequest(servletSession);
		request.setParameter("docId", Long.toString(doc.getId()));
		request.setParameter("fileVersion", version.getFileVersion());
		MemoryResponse response = new MemoryResponse();
		new DownloadServlet().doGet(request, response);
		return response;
	}

	private FolderHistory folderHistory() {
		FolderHistory history = new FolderHistory();
		history.setSession(session);
		return history;
	}

	private static User user(String username) throws Exception {
		User user = new User();
		user.setUsername(username);
		user.setName(username);
		user.setFirstName(username);
		user.setEmail(username + "@example.com");
		user.setDecodedPassword(PASSWORD);
		user.setTenantId(Tenant.DEFAULT_ID);
		user.setType(User.Type.DEFAULT);
		UserDAO.get().store(user);
		return UserDAO.get().findByUsername(username);
	}

	/**
	 * @return the document's first version, once CE has saved it in the
	 *         background
	 */
	private static Version awaitFirstVersion(long docId) throws PersistenceException, InterruptedException {
		long deadline = System.currentTimeMillis() + 20000L;
		while (true) {
			List<Version> versions = VersionDAO.get().findByDocId(docId);
			if (!versions.isEmpty())
				return versions.get(0);
			if (System.currentTimeMillis() > deadline)
				fail("The first version wasn't saved");
			Thread.sleep(50L);
		}
	}
}
