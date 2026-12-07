// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.email;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.matter.ClientDAO;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.util.CacheEvictor;

/**
 * {@link OncePerMatter#checkCopies}: a folder's copy in the User app (user
 * app gaps spec section 7.2, check 6) checks only the documents it will
 * really copy, the emails the person can read and download, never every
 * email in the tree as {@link OncePerMatter#checkSubtreeCopy} does.
 */
public class OncePerMatterCopiesTest extends AbstractRulesTestCase {

	/** Matter 998.2's Documents */
	private Folder otherDocuments;

	/** The Documents of matter 998.3, where {@link #beforeM5} files first */
	private Folder scratch;

	@Before
	public void createMoreMatters() throws Exception {
		Matter second = fx.matter(ClientDAO.get().findByNumber(998), 2, "Second Matter", store, "Documents");
		otherDocuments = child(folderDao.findById(second.getFolderId()), "Documents");
		Matter third = fx.matter(ClientDAO.get().findByNumber(998), 3, "Scratch", store, "Documents");
		scratch = child(folderDao.findById(third.getFolderId()), "Documents");
	}

	@Test
	public void anEmailTheTargetMatterHoldsRefusesNamingIt() throws Exception {
		Document held = fileEmail(documents, alice);
		Document letters = fileEmail(otherDocuments, alice);
		Document plain = upload(otherDocuments, "plain.txt", alice);

		AlreadyFiledException refused = refused(List.of(reload(plain), reload(letters)), correspondence, alice);

		assertEquals("This message is already in 998.1 as #" + held.getCustomId() + ".", refused.getMessage());
		assertEquals(held.getId(), refused.copyId());
		// Into a matter that doesn't hold it, and outside the matters, nothing refuses
		OncePerMatter.get().checkCopies(List.of(reload(letters)), scratch, alice);
		OncePerMatter.get().checkCopies(List.of(reload(held)), loose, alice);
	}

	@Test
	public void theEmailItselfCountsInItsOwnMatter() throws Exception {
		Document email = fileEmail(documents, alice);

		AlreadyFiledException refused = refused(List.of(reload(email)), correspondence, alice);

		assertEquals(email.getId(), refused.copyId());
	}

	@Test
	public void twoOfOneMessageRefuse() throws Exception {
		// Data from before M5: 998.2's Inbox holds the message twice
		Folder inbox = fx.folder(otherDocuments, "Inbox");
		Document one = fileEmail(inbox, alice);
		Document two = beforeM5(inbox);

		AlreadyFiledException refused = refused(List.of(reload(one), reload(two)), scratch, alice);

		assertEquals("This message is already in 998.2 as #" + one.getCustomId() + ".", refused.getMessage());
		// Either alone copies
		OncePerMatter.get().checkCopies(List.of(reload(two)), scratch, alice);
	}

	@Test
	public void anEmailNotAmongTheCopiesNeverRefuses() throws Exception {
		fileEmail(documents, alice);
		// The source tree holds the message twice, and 998.1 holds it: none of that is among the copies
		Folder inbox = fx.folder(otherDocuments, "Inbox");
		fileEmail(inbox, alice);
		beforeM5(inbox);
		Document plain = upload(inbox, "plain.txt", alice);

		OncePerMatter.get().checkCopies(List.of(reload(plain)), correspondence, alice);
		OncePerMatter.get().checkCopies(List.of(), correspondence, alice);
	}

	@Test
	public void aCopyTheActorCantReadDoesntCount() throws Exception {
		Document held = fileEmail(documents, admin);
		Document copy = fileEmail(otherDocuments, alice);

		// Bob reads only through the Store's Read; the matter's copy is in a folder he can't read
		Folder board = fx.folder(documents, "Board");
		jdbc.update("update ld_document set ld_folderid = ? where ld_id = ?", board.getId(), held.getId());
		CacheEvictor.get().evictDocuments(List.of(held.getId()));
		Folder own = folderDao.findById(board.getId(), true);
		own.setSecurityRef(null);
		own.getAccessControlList().clear();
		folderDao.store(own, folderHistory(admin));
		fx.grant(board, lawyers, com.logicaldoc.core.security.Permission.values());

		OncePerMatter.get().checkCopies(List.of(reload(copy)), correspondence, bob);
		assertEquals(held.getId(), refused(List.of(reload(copy)), correspondence, alice).copyId());
	}

	private AlreadyFiledException refused(List<Document> copies, Folder target, User actor) throws Exception {
		try {
			OncePerMatter.get().checkCopies(copies, target, actor);
			fail("Not refused");
			return null;
		} catch (AlreadyFiledException e) {
			return e;
		}
	}

	private Document fileEmail(Folder folder, User as) throws Exception {
		File copy = File.createTempFile("email", ".eml");
		try {
			Files.copy(new File("src/test/resources/email/healdan-cc.eml").toPath(), copy.toPath(),
					StandardCopyOption.REPLACE_EXISTING);
			Document created = DocumentManager.get()
					.create(copy, documentVO(folder, "message.eml"), documentHistory(as)).getDocument();
			awaitAsyncWork();
			return reload(created);
		} finally {
			copy.delete();
		}
	}

	/**
	 * Files a copy of the message where the rule wouldn't let it, as data from
	 * before M5 may hold: it is filed in 998.3, then put in the folder with JDBC
	 */
	private Document beforeM5(Folder folder) throws Exception {
		Document copy = fileEmail(scratch, admin);
		jdbc.update("update ld_document set ld_folderid = ? where ld_id = ?", folder.getId(), copy.getId());
		CacheEvictor.get().evictDocuments(List.of(copy.getId()));
		return reload(copy);
	}
}
