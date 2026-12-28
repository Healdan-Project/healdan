// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import static com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.assertProblem;
import static com.logicaldoc.healdan.api.admin.AdminUsersResourceTest.assertFields;
import static com.logicaldoc.healdan.api.admin.PeopleFixtures.records;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.AttributeSet;
import com.logicaldoc.core.metadata.AttributeSetDAO;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.properties.Busy;
import com.logicaldoc.healdan.admin.properties.PropertiesTestHooks;
import com.logicaldoc.healdan.api.ApiCall;
import com.logicaldoc.healdan.api.ApiResponse;
import com.logicaldoc.healdan.api.ApiTestCase;
import com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.Body;
import com.logicaldoc.healdan.profile.ListWordsTestHooks;
import com.logicaldoc.healdan.profile.LocalValueDAO;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.ProfileTemplateLockTestHooks;
import com.logicaldoc.healdan.searchfolder.RuleCondition;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule;
import com.logicaldoc.healdan.searchfolder.SearchFolderRuleDAO;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * The Properties routes, {@code /v1/admin/properties} (Admin app Stage 2 spec sections 7.7 and 8.1), every answer
 * checked against {@code openapi-admin.yaml}: the Class and Subclass lists, custom properties and the Built In list.
 * Each change answers the page as it is now; a name travels in the query, never in the path, as a Class's name can hold
 * anything; Remove is offered only where nothing holds a word, and the refusal of one that raced the page says how many
 * of its holders are in the Trash.
 */
public class AdminPropertiesResourceTest extends ApiTestCase {

	private static final String PROPERTIES = "/api/v1/admin/properties";

	private static final String CLASSES = PROPERTIES + "/classes";

	private static final String SUBCLASSES = PROPERTIES + "/subclasses";

	private static final String CUSTOM = PROPERTIES + "/custom";

	private static final String COLUMNS = CLASSES + "/columns";

	/** A Class's name as an administrator may type one: every character a URL's path or query treats as its own */
	private static final String ODD = "Mail/Post 100% ?#+ Soci\u00e9t\u00e9";

	private User boss;

	private MockHttpSession web;

	private Folder documents;

	private ExecutorService pool;

	@Before
	public void prepare() throws Exception {
		boss = fx.user("boss", "admin");
		web = signInWeb(boss);
		AttributeSet set = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID,
				true);
		option(set, HealdanConstants.ATTR_DOCCLASS, "Letters", null, 1);
		option(set, HealdanConstants.ATTR_DOCCLASS, "Pleadings", null, 2);
		option(set, HealdanConstants.ATTR_DOCSUBCLASS, "Sub1", "Letters", 0);
		option(set, HealdanConstants.ATTR_DOCSUBCLASS, "Sub2", "Letters", 1);
		Folder store = fx.store("Client Work");
		documents = FolderDAO.get().findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents")
				.getFolderId());
		documents = FolderDAO.get().findByName(documents, "Documents", Tenant.DEFAULT_ID, true).get(0);
		pool = Executors.newFixedThreadPool(2);
	}

	@After
	public void finish() {
		PropertiesTestHooks.reset();
		ProfileTemplateLockTestHooks.reset();
		pool.shutdownNow();
	}

	private static void option(AttributeSet set, String attribute, String value, String category, int position)
			throws Exception {
		AttributeOption option = new AttributeOption(set.getId(), attribute, value, category);
		option.setPosition(position);
		AttributeOptionDAO.get().store(option);
	}

	@Test
	public void testTheArea() {
		assertEquals(AdminArea.SETTINGS, AdminPropertiesResource.class.getAnnotation(AdminRoute.class).value());
	}

	// The page

	@Test
	public void testThePage() throws Exception {
		Document letter = file("a.txt", "Letters", "Sub1");
		file("b.txt", "Letters", null);
		// Pleadings only in the Trash: no document counted, but held
		Document trashed = file("c.txt", "Pleadings", null);
		DocumentDAO.get().delete(trashed.getId(), fx.documentHistory(boss));
		ok(post(CUSTOM).webSession(web).json(property("Privilege", "LIST", "None", "Litigation")).send());
		setText(letter, "privilege", "Litigation");

		JsonNode page = ok(get(PROPERTIES).webSession(web).send()).json();

		JsonNode classes = page.path("classes");
		assertEquals(List.of("Docs", "Letters", "Pleadings"), names(classes));
		assertTrue(classes.get(0).path("isDefault").booleanValue());
		JsonNode letters = classes.get(1);
		assertEquals(2, letters.path("documents").asLong());
		assertFalse(letters.path("isDefault").booleanValue());
		assertTrue(letters.path("held").booleanValue());
		assertEquals(List.of("Sub1", "Sub2"), names(letters.path("subclasses")));
		assertEquals(1, letters.path("subclasses").get(0).path("documents").asLong());
		assertTrue(letters.path("subclasses").get(0).path("held").booleanValue());
		assertFalse(letters.path("subclasses").get(1).path("held").booleanValue());
		JsonNode pleadings = classes.get(2);
		assertEquals(0, pleadings.path("documents").asLong());
		assertTrue(pleadings.path("held").booleanValue());
		assertEquals(0, pleadings.path("subclasses").size());

		JsonNode privilege = page.path("custom").get(0);
		assertEquals("privilege", privilege.path("name").textValue());
		assertEquals("Privilege", privilege.path("label").textValue());
		assertEquals("LIST", privilege.path("kind").textValue());
		assertEquals(1, privilege.path("documents").asLong());
		assertTrue(privilege.path("held").booleanValue());
		assertEquals(List.of("None", "Litigation"), names(privilege.path("choices")));
		assertFalse(privilege.path("choices").get(0).path("held").booleanValue());
		assertEquals(1, privilege.path("choices").get(1).path("documents").asLong());

		List<String> builtIn = new ArrayList<>();
		page.path("builtIn").forEach(p -> builtIn.add(p.path("name").textValue() + ":" + p.path("source").textValue()));
		List<String> emailsOnly = new ArrayList<>();
		page.path("builtIn").forEach(p -> {
			assertTrue(p.toString(), p.path("emailsOnly").isBoolean());
			if (p.path("emailsOnly").booleanValue())
				emailsOnly.add(p.path("name").textValue());
		});
		assertEquals(List.of("emailfrom", "emailto", "emailcc", "emailsubject", "emailsent", "emailreceived",
				"emailmessageid"), emailsOnly);
		assertTrue(builtIn.toString(), builtIn.containsAll(List.of("client:matter", "matter:matter", "docclass:class",
				"docsubclass:subclass", "author:filer", "comments:typed", "emailfrom:email")));
	}

	// Class and Subclass

	@Test
	public void testAClassAndItsSubclasses() throws Exception {
		Document letter = file("a.txt", "Letters", "Sub1");

		JsonNode added = ok(post(CLASSES).webSession(web).json(name(" Memos ")).send()).json();
		assertEquals(List.of("Docs", "Letters", "Pleadings", "Memos"), names(added.path("classes")));

		JsonNode renamed = ok(put(CLASSES + "?class=Letters").webSession(web).json(name("Mail")).send()).json();
		assertEquals(List.of("Docs", "Mail", "Pleadings", "Memos"), names(renamed.path("classes")));
		assertEquals("Mail", text(letter, HealdanConstants.ATTR_DOCCLASS));

		ok(post(SUBCLASSES + "?class=Mail").webSession(web).json(name("Replies")).send());
		ok(put(SUBCLASSES + "?class=Mail&subclass=Sub1").webSession(web).json(name("Received")).send());
		assertEquals("Received", text(letter, HealdanConstants.ATTR_DOCSUBCLASS));
		JsonNode ordered = ok(put(SUBCLASSES + "/order?class=Mail").webSession(web)
				.json(names("Replies", "Sub2", "Received")).send()).json();
		assertEquals(List.of("Replies", "Sub2", "Received"), names(ordered.path("classes").get(1).path("subclasses")));
		ok(delete(SUBCLASSES + "?class=Mail&subclass=Replies").webSession(web).send());

		JsonNode classes = ok(put(CLASSES + "/order").webSession(web).json(names("Memos", "Docs", "Mail", "Pleadings"))
				.send()).json();
		assertEquals(List.of("Memos", "Docs", "Mail", "Pleadings"), names(classes.path("classes")));
		JsonNode removed = ok(delete(CLASSES + "?class=Memos").webSession(web).send()).json();
		assertEquals(List.of("Docs", "Mail", "Pleadings"), names(removed.path("classes")));

		assertEquals(List.of("class.added", "class.renamed", "subclass.added", "subclass.renamed",
				"subclass.reordered", "subclass.removed", "class.reordered", "class.removed"), actions());
	}

	/**
	 * A name travels in the query, encoded, never as a path segment, which Tomcat refuses with an encoded slash and
	 * CXF would cut at a semicolon: every character a URL treats as its own, a space, a plus and a letter that isn't
	 * ASCII reach the server as typed, on every route that names one
	 */
	@Test
	public void testANameTravelsInTheQueryAsTyped() throws Exception {
		Document letter = file("a.txt", "Letters", "Sub1");
		String sub = "Sub/1;x=2 & \u00e9+";

		ok(put(CLASSES + "?class=Letters").webSession(web).json(name(ODD)).send());
		assertEquals(ODD, text(letter, HealdanConstants.ATTR_DOCCLASS));
		ok(put(SUBCLASSES + "?class=" + enc(ODD) + "&subclass=Sub1").webSession(web).json(name(sub)).send());
		assertEquals(sub, text(letter, HealdanConstants.ATTR_DOCSUBCLASS));
		ok(post(SUBCLASSES + "?class=" + enc(ODD)).webSession(web).json(name("Other")).send());
		ok(put(SUBCLASSES + "/order?class=" + enc(ODD)).webSession(web).json(names("Other", "Sub2", sub)).send());
		ok(delete(SUBCLASSES + "?class=" + enc(ODD) + "&subclass=" + enc("Other")).webSession(web).send());
		ok(put(SUBCLASSES + "?class=" + enc(ODD) + "&subclass=" + enc(sub)).webSession(web).json(name("Sub1"))
				.send());
		JsonNode page = ok(put(CLASSES + "?class=" + enc(ODD)).webSession(web).json(name("Letters")).send()).json();

		assertEquals(List.of("Sub2", "Sub1"), names(page.path("classes").get(1).path("subclasses")));
		assertEquals("Letters", text(letter, HealdanConstants.ATTR_DOCCLASS));
		assertEquals("Sub1", text(letter, HealdanConstants.ATTR_DOCSUBCLASS));
		// And a removal by such a name
		ok(post(CLASSES).webSession(web).json(name(ODD)).send());
		JsonNode removed = ok(delete(CLASSES + "?class=" + enc(ODD)).webSession(web).send()).json();
		assertEquals(List.of("Docs", "Letters", "Pleadings"), names(removed.path("classes")));
	}

	@Test
	public void testAClassChangesRefusals() throws Exception {
		Document trashed = file("t.txt", "Pleadings", null);
		DocumentDAO.get().delete(trashed.getId(), fx.documentHistory(boss));

		// 400: the body, a null in a list, and a Class or Subclass not named
		assertProblem(post(CLASSES).webSession(web).json(new Body().with("name", "X").with("colour", "red")).send(),
				400, "bad-request", null);
		assertProblem(put(CLASSES + "/order").webSession(web).json(new Body().with("names", Arrays.asList("Docs",
				null))).send(), 400, "bad-request", null);
		assertProblem(put(CLASSES).webSession(web).json(name("X")).send(), 400, "bad-request", null);
		assertProblem(delete(SUBCLASSES + "?class=Letters").webSession(web).send(), 400, "bad-request", null);
		// The query's 400 before the body's 422 (review finding 4)
		assertProblem(put(SUBCLASSES + "/order").webSession(web).json(new Body()).send(), 400, "bad-request", null);
		// An empty name names nothing (review finding 8)
		assertProblem(put(CLASSES + "?class=").webSession(web).json(name("X")).send(), 404, "not-found", null);
		assertProblem(delete(SUBCLASSES + "?class=Letters&subclass=").webSession(web).send(), 404, "not-found", null);
		assertProblem(delete(CUSTOM + "?name=").webSession(web).send(), 404, "not-found", null);
		// 404 before the name's 422
		assertProblem(put(CLASSES + "?class=Nope").webSession(web).json(name("")).send(), 404, "not-found", null);
		assertProblem(delete(SUBCLASSES + "?class=Letters&subclass=Nope").webSession(web).send(), 404, "not-found",
				null);
		assertProblem(post(SUBCLASSES + "?class=Nope").webSession(web).json(name("X")).send(), 404, "not-found", null);
		// 422
		assertFields(post(CLASSES).webSession(web).json(name("  ")).send(), "name:required");
		assertFields(post(CLASSES).webSession(web).json(new Body()).send(), "name:required");
		assertFields(put(CLASSES + "?class=Letters").webSession(web).json(name(" pleadings ")).send(),
				"name:name-taken");
		assertFields(post(SUBCLASSES + "?class=Pleadings").webSession(web).json(name("SUB1")).send(),
				"name:name-taken");
		assertFields(post(CLASSES).webSession(web).json(name("x".repeat(236))).send(), "name:too-long");
		// 409
		assertProblem(delete(CLASSES + "?class=Docs").webSession(web).send(), 409, "is-default", null);
		assertProblem(put(CLASSES + "/order").webSession(web).json(names("Docs", "Letters")).send(), 409, "refused",
				null);

		assertEquals(List.of(), actions());
	}

	/**
	 * Remove is offered only where nothing holds a word, but a holder can come between the page's read and Remove: the
	 * refusal says how many of the holders are in the Trash, which the list's count leaves out
	 */
	@Test
	public void testAnInUseRefusalSaysHowManyHoldersAreInTheTrash() throws Exception {
		Document trashed = file("t.txt", "Pleadings", null);
		DocumentDAO.get().delete(trashed.getId(), fx.documentHistory(boss));
		file("live.txt", "Letters", "Sub2");

		JsonNode page = ok(get(PROPERTIES).webSession(web).send()).json();
		assertTrue(page.path("classes").get(2).path("held").booleanValue());

		ApiResponse pleadings = delete(CLASSES + "?class=Pleadings").webSession(web).send();
		assertProblem(pleadings, 409, "in-use", "Class Pleadings can't be removed: 1 item in the Trash holds it.");
		JsonNode problem = pleadings.json();
		assertEquals(0, problem.path("documents").asLong());
		assertEquals(0, problem.path("folders").asLong());
		assertEquals(0, problem.path("searchFolders").asLong());
		assertEquals(1, problem.path("inTrash").asLong());
		ApiResponse sub2 = delete(SUBCLASSES + "?class=Letters&subclass=Sub2").webSession(web).send();
		assertProblem(sub2, 409, "in-use", null);
		assertEquals(1, sub2.json().path("documents").asLong());
		assertEquals(List.of(), actions());
	}

	/** People filing throughout a change's short wait: busy, nothing changed */
	@Test
	public void testAChangeWhilePeopleFileIsBusy() throws Exception {
		CountDownLatch holding = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(Context.get(PlatformTransactionManager.class));
		Future<?> filing = pool.submit(() -> transaction.execute(status -> {
			jdbc().queryForList("select pg_advisory_xact_lock_shared(?)", ListWordsTestHooks.lockKey());
			holding.countDown();
			try {
				release.await(60, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		try {
			assertTrue(holding.await(30, TimeUnit.SECONDS));
			assertProblem(put(CLASSES + "?class=Letters").webSession(web).json(name("Mail")).send(), 409, "busy",
					Busy.MESSAGE);
			assertProblem(post(CUSTOM).webSession(web).json(property("Fee", "NUMBER")).send(), 409, "busy",
					Busy.MESSAGE);
		} finally {
			release.countDown();
			filing.get(30, TimeUnit.SECONDS);
		}
		assertTrue(ProfileSchema.get().classOptions().contains("Letters"));
		assertEquals(List.of(), actions());
	}

	/**
	 * The template's row held by another writer throughout a property change's short wait (a Classic Interface save of
	 * the matter's label): busy, saying so rather than that people are filing (final review of Phase 3, item 4)
	 */
	@Test
	public void testAChangeWhileTheTemplateIsHeldSaysWhy() throws Exception {
		long templateId = HealdanSettings.get().profileTemplateId();
		CountDownLatch holding = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(Context.get(PlatformTransactionManager.class));
		Future<?> saving = pool.submit(() -> transaction.execute(status -> {
			jdbc().queryForList("select ld_id from ld_template where ld_id = ? for update", templateId);
			holding.countDown();
			try {
				release.await(60, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		ProfileTemplateLockTestHooks.waitFor(java.time.Duration.ofMillis(300));
		try {
			assertTrue(holding.await(30, TimeUnit.SECONDS));
			assertProblem(post(CUSTOM).webSession(web).json(property("Fee", "NUMBER")).send(), 409, "busy",
					Busy.SAVING);
		} finally {
			release.countDown();
			saving.get(30, TimeUnit.SECONDS);
		}
		assertNull(ProfileSchema.get().template().getAttribute("fee"));
		assertEquals(List.of(), actions());
	}

	// Custom properties

	@Test
	public void testACustomProperty() throws Exception {
		JsonNode added = ok(post(CUSTOM).webSession(web).json(property(" Privilege ", "LIST", "None", "Litigation"))
				.send()).json();
		JsonNode privilege = added.path("custom").get(0);
		assertEquals("privilege", privilege.path("name").textValue());
		assertFalse(privilege.path("held").booleanValue());
		ok(post(CUSTOM).webSession(web).json(property("Fee", "NUMBER")).send());
		Document letter = file("a.txt", "Letters", null);
		setText(letter, "privilege", "Litigation");

		// A choice renamed carries its documents; one added; one left out removed; the kind not sent
		JsonNode edited = ok(put(CUSTOM + "?name=privilege").webSession(web)
				.json(new Body().with("label", "Privileged").with("choices",
						List.of(choice("Litigation", "Disputes"), choice(null, "Common Interest"))))
				.send()).json();
		privilege = edited.path("custom").get(0);
		assertEquals("Privileged", privilege.path("label").textValue());
		assertEquals(List.of("Disputes", "Common Interest"), names(privilege.path("choices")));
		assertEquals("Disputes", text(letter, "privilege"));
		// The label alone, the choices left as they are
		ok(put(CUSTOM + "?name=privilege").webSession(web).json(new Body().with("label", "Privilege")).send());

		JsonNode ordered = ok(put(CUSTOM + "/order").webSession(web).json(names("fee", "privilege")).send()).json();
		assertEquals(List.of("fee", "privilege"), names(ordered.path("custom")));
		JsonNode removed = ok(delete(CUSTOM + "?name=fee").webSession(web).send()).json();
		assertEquals(List.of("privilege"), names(removed.path("custom")));
		assertNull(ProfileSchema.get().template().getAttribute("fee"));

		assertEquals(List.of("property.added", "property.added", "property.changed", "property.changed",
				"property.reordered", "property.removed"), actions());
	}

	@Test
	public void testACustomPropertysRefusals() throws Exception {
		ok(post(CUSTOM).webSession(web).json(property("Privilege", "LIST", "None", "Litigation")).send());
		Document letter = file("a.txt", "Letters", null);
		setText(letter, "privilege", "Litigation");
		int before = actions().size();

		// 400: a null in a list, a member not taken (the kind can't be changed), no property named
		assertProblem(post(CUSTOM).webSession(web).json(new Body().with("label", "Status").with("kind", "LIST")
				.with("choices", Arrays.asList("Open", null))).send(), 400, "bad-request", null);
		assertProblem(put(CUSTOM + "?name=privilege").webSession(web).json(new Body().with("label", "P").with(
				"choices", Arrays.asList(choice("None", "None"), null))).send(), 400, "bad-request", null);
		assertProblem(put(CUSTOM + "?name=privilege").webSession(web).json(new Body().with("label", "P")
				.with("kind", "TEXT")).send(), 400, "bad-request", null);
		assertProblem(put(CUSTOM + "/order").webSession(web).json(new Body().with("names", Arrays.asList(
				"privilege", null))).send(), 400, "bad-request", null);
		assertProblem(delete(CUSTOM).webSession(web).send(), 400, "bad-request", null);
		// 404
		assertProblem(put(CUSTOM + "?name=nope").webSession(web).json(new Body().with("label", "")).send(), 404,
				"not-found", null);
		assertProblem(delete(CUSTOM + "?name=nope").webSession(web).send(), 404, "not-found", null);
		// 422: the label as the page names it, every field at once
		assertFields(post(CUSTOM).webSession(web).json(new Body().with("label", " ").with("kind", "COLOUR")).send(),
				"label:required", "kind:invalid");
		assertFields(post(CUSTOM).webSession(web).json(new Body().with("label", "X")).send(), "kind:required");
		assertFields(post(CUSTOM).webSession(web).json(property("privilege", "TEXT")).send(), "label:name-taken");
		assertFields(post(CUSTOM).webSession(web).json(property("Status", "LIST")).send(), "choices:required");
		assertFields(post(CUSTOM).webSession(web).json(property("Status", "LIST", "Open", " open")).send(),
				"choices:name-taken");
		assertFields(put(CUSTOM + "?name=privilege").webSession(web).json(new Body().with("label", "Privilege")
				.with("choices", List.of(choice("None", "Nil"), choice("None", "Nothing"), choice("Litigation",
						"Litigation")))).send(), "choices:invalid");
		assertFields(put(CUSTOM + "?name=privilege").webSession(web).json(new Body().with("label", "Privilege")
				.with("choices", List.of(choice("None", "litigation"), choice("Litigation", "Litigation")))).send(),
				"choices:name-taken");
		// 409: a choice something holds; a built-in name on every route that takes one
		ApiResponse inUse = put(CUSTOM + "?name=privilege").webSession(web).json(new Body().with("label",
				"Privilege").with("choices", List.of(choice("None", "None")))).send();
		assertProblem(inUse, 409, "in-use", null);
		assertEquals(1, inUse.json().path("documents").asLong());
		assertProblem(put(CUSTOM + "?name=docclass").webSession(web).json(new Body().with("label", "Kind")).send(),
				409, "built-in", null);
		assertProblem(delete(CUSTOM + "?name=docclass").webSession(web).send(), 409, "built-in", null);
		assertProblem(put(CUSTOM + "/order").webSession(web).json(names("privilege", "docclass")).send(), 409,
				"built-in", null);
		assertProblem(delete(CUSTOM + "?name=privilege").webSession(web).send(), 409, "in-use", null);

		assertEquals(before, actions().size());
	}

	@Test
	public void testInUseNamesTheSearchFolders() throws Exception {
		ok(post(CUSTOM).webSession(web).json(property("Status", "LIST", "Open", "Late")).send());
		Folder matter = FolderDAO.get().findById(documents.getParentId());
		List<Folder> live = new ArrayList<>();
		for (int i = 1; i <= 4; i++)
			live.add(searchFolder(matter, "Late " + i));
		List<Folder> trashed = List.of(searchFolder(matter, "Old 1"), searchFolder(matter, "Old 2"));
		// As one in the Trash is
		for (Folder folder : trashed)
			jdbc().update("update ld_folder set ld_deleted = 1 where ld_id = ?", folder.getId());

		for (ApiResponse refused : List.of(delete(CUSTOM + "?name=status").webSession(web).send(),
				put(CUSTOM + "?name=status").webSession(web).json(new Body().with("label", "Status").with("choices",
						List.of(choice("Open", "Open")))).send(),
				put(CUSTOM + "?name=status").webSession(web).json(new Body().with("label", "Status").with("choices",
						List.of(choice("Open", "Open"), choice("Late", "Late"))).with("classes", List.of("Letters")))
						.send())) {
			assertProblem(refused, 409, "in-use", null);
			JsonNode problem = refused.json();
			assertEquals(refused.toString(), 0, problem.path("documents").asLong());
			assertEquals(4, problem.path("searchFolders").asLong());
			assertEquals(2, problem.path("inTrash").asLong());
			// Five at most, those in the Trash last
			JsonNode names = problem.path("searchFolderNames");
			assertEquals(5, names.size());
			for (int i = 0; i < 4; i++)
				assertEquals("{\"id\":%d,\"name\":\"Late %d\",\"in\":\"%s\",\"trash\":false}".formatted(
						live.get(i).getId(), i + 1, matter.getName()), names.get(i).toString());
			assertEquals(trashed.get(0).getId(), names.get(4).path("id").asLong());
			assertTrue(names.get(4).path("trash").booleanValue());
		}

		// A Class's search folders are only counted
		file("a.txt", "Pleadings", null);
		ApiResponse pleadings = delete(CLASSES + "?class=Pleadings").webSession(web).send();
		assertProblem(pleadings, 409, "in-use", null);
		assertEquals("[]", pleadings.json().path("searchFolderNames").toString());
	}

	/** A search folder of the documents whose Status is Late */
	private Folder searchFolder(Folder in, String name) throws Exception {
		Folder folder = fx.searchFolder(in, name);
		SearchFolderRuleDAO.get().save(new SearchFolderRule(folder.getId(), null, false, SearchFolderRule.Kind.ALL, null,
				null, List.of(new RuleCondition("status", Set.of("Late"), false, null, null, null, null, null))));
		return folder;
	}

	// Where a property applies

	@Test
	public void testAPropertysClasses() throws Exception {
		JsonNode memo = custom(ok(post(CUSTOM).webSession(web).json(property("Memo", "TEXT")).send()), "memo");
		assertTrue(memo.has("classes"));
		assertTrue(memo.path("classes").isNull());
		assertTrue(memo.path("heldByClass").isObject());
		assertEquals(0, memo.path("heldByClass").size());
		// In the Class list's order
		JsonNode fee = custom(ok(post(CUSTOM).webSession(web)
				.json(property("Fee", "NUMBER").with("classes", List.of("Pleadings", "Letters"))).send()), "fee");
		assertEquals(List.of("Letters", "Pleadings"), strings(fee.path("classes")));
		ok(post(CUSTOM).webSession(web).json(property("Every", "TEXT").with("classes", null)).send());

		String url = CUSTOM + "?name=memo";
		memo = custom(ok(put(url).webSession(web)
				.json(new Body().with("label", "Memo").with("classes", List.of("Letters"))).send()), "memo");
		assertEquals(List.of("Letters"), strings(memo.path("classes")));
		// Left out: unchanged; null: every Class
		memo = custom(ok(put(url).webSession(web).json(new Body().with("label", "Memos")).send()), "memo");
		assertEquals(List.of("Letters"), strings(memo.path("classes")));
		memo = custom(ok(put(url).webSession(web).json(new Body().with("label", "Memos").with("classes", null))
				.send()), "memo");
		assertTrue(memo.path("classes").isNull());
	}

	@Test
	public void testAPropertysClassesRefusals() throws Exception {
		ok(post(CUSTOM).webSession(web).json(property("Memo", "TEXT").with("classes", List.of("Letters"))).send());
		int before = actions().size();
		String url = CUSTOM + "?name=memo";

		assertFields(post(CUSTOM).webSession(web).json(property("Fee", "NUMBER").with("classes", List.of())).send(),
				"classes:required");
		assertFields(post(CUSTOM).webSession(web).json(property(" ", "NUMBER").with("classes", List.of("Nope")))
				.send(), "label:required", "classes:invalid");
		assertFields(put(url).webSession(web).json(new Body().with("label", "Memo").with("classes", List.of()))
				.send(), "classes:required");
		assertFields(put(url).webSession(web).json(new Body().with("label", "Memo").with("classes",
				List.of("letters"))).send(), "classes:invalid");
		// What isn't a list of text, before the property's 404
		assertProblem(post(CUSTOM).webSession(web).json(property("Fee", "NUMBER").with("classes",
				Arrays.asList("Letters", null))).send(), 400, "bad-request", null);
		for (Object bad : List.of("Letters", 3, Arrays.asList("Letters", null), List.of(3), Map.of()))
			assertProblem(put(CUSTOM + "?name=nope").webSession(web).json(new Body().with("label", "Memo")
					.with("classes", bad)).send(), 400, "bad-request", null);

		assertEquals(before, actions().size());
		assertEquals(List.of("Letters"), strings(custom(ok(get(PROPERTIES).webSession(web).send()), "memo")
				.path("classes")));
	}

	@Test
	public void testHiddenValues() throws Exception {
		ok(post(CLASSES).webSession(web).json(name(ODD)).send());
		ok(post(CUSTOM).webSession(web).json(property("Privilege", "LIST", "None", "Litigation").with("classes",
				List.of("Letters"))).send());
		Document shown = file("a.txt", "Letters", null);
		setText(shown, "privilege", "Litigation");
		Document odd = file("b.txt", ODD, null);
		setText(odd, "privilege", "Litigation");
		Document other = file("c.txt", "Pleadings", null);
		setText(other, "privilege", "None");

		JsonNode privilege = custom(ok(get(PROPERTIES).webSession(web).send()), "privilege");
		assertEquals(3, privilege.path("heldByClass").size());
		for (String docClass : List.of("Letters", ODD, "Pleadings"))
			assertEquals(1, privilege.path("heldByClass").path(docClass).asLong());
		assertEquals(1, privilege.path("choices").get(0).path("hidden").asLong(-1));
		assertEquals(1, privilege.path("choices").get(1).path("hidden").asLong(-1));
		assertEquals(2, privilege.path("hiddenClearable").asLong(-1));
		assertEquals(1, privilege.path("choices").get(0).path("hiddenClearable").asLong(-1));
		assertEquals(1, privilege.path("choices").get(1).path("hiddenClearable").asLong(-1));

		String hidden = CUSTOM + "/hidden?name=privilege";
		privilege = custom(ok(delete(hidden + "&choice=Litigation").webSession(web).send()), "privilege");
		assertEquals(0, privilege.path("choices").get(1).path("hidden").asLong(-1));
		assertEquals(0, privilege.path("choices").get(1).path("hiddenClearable").asLong(-1));
		assertEquals(1, privilege.path("hiddenClearable").asLong(-1));
		assertEquals(2, privilege.path("heldByClass").size());
		privilege = custom(ok(delete(hidden).webSession(web).send()), "privilege");
		assertEquals(1, privilege.path("heldByClass").size());
		assertEquals(1, privilege.path("heldByClass").path("Letters").asLong());
		assertEquals("Litigation", text(shown, "privilege"));
		// Nothing hidden: the page, and no record
		ok(delete(hidden).webSession(web).send());
		assertEquals(List.of("class.added", "property.added", "property.hidden-cleared", "property.hidden-cleared"),
				actions());

		assertProblem(delete(CUSTOM + "/hidden").webSession(web).send(), 400, "bad-request", null);
		assertProblem(delete(CUSTOM + "/hidden?name=nope").webSession(web).send(), 404, "not-found", null);
		assertProblem(delete(hidden + "&choice=Nope").webSession(web).send(), 404, "not-found", null);
		assertProblem(delete(hidden + "&choice=").webSession(web).send(), 404, "not-found", null);
		assertProblem(delete(CUSTOM + "/hidden?name=docclass").webSession(web).send(), 409, "built-in", null);
	}

	/**
	 * Review finding M7: a property change and another store of the profile's template both write the same versioned
	 * row; one that loses Hibernate's version check anyway is busy, never a fault, and nothing changed
	 */
	@Test
	public void testAStaleTemplateIsBusy() throws Exception {
		long templateId = HealdanSettings.get().profileTemplateId();
		PropertiesTestHooks.beforePropertyCommit(() -> {
			throw new ObjectOptimisticLockingFailureException(Template.class, templateId);
		});

		assertProblem(post(CUSTOM).webSession(web).json(property("Fee", "NUMBER")).send(), 409, "busy", Busy.CHANGED);

		assertNull(ProfileSchema.get().template().getAttribute("fee"));
		assertEquals(List.of(), actions());
	}

	// A Class's list columns

	@Test
	public void testPageCarriesEachClassesColumns() throws Exception {
		ok(put(COLUMNS + "?class=Letters").webSession(web).json(columns("title", "author", "edited")).send());

		JsonNode classes = ok(get(PROPERTIES).webSession(web).send()).json().path("classes");

		assertEquals(List.of("title", "author", "edited"), strings(classes.get(1).path("columns")));
		for (int i : new int[] { 0, 2 }) {
			assertTrue(classes.get(i).has("columns"));
			assertTrue(classes.get(i).path("columns").isNull());
		}
	}

	@Test
	public void testSetColumns() throws Exception {
		ok(post(CLASSES).webSession(web).json(name("Email")).send());

		JsonNode page = ok(put(COLUMNS + "?class=Email").webSession(web)
				.json(columns("title", "from", "to", "sent")).send()).json();

		assertEquals(List.of("title", "from", "to", "sent"), strings(page.path("classes").get(3).path("columns")));
		assertEquals(List.of("class.added", "class.columns-set"), actions());
	}

	@Test
	public void testSetColumnsRefusals() throws Exception {
		// 400: the class not named, a null in the list
		assertProblem(put(COLUMNS).webSession(web).json(columns("title")).send(), 400, "bad-request", null);
		assertProblem(put(COLUMNS + "?class=Letters").webSession(web)
				.json(new Body().with("columns", Arrays.asList("title", null))).send(), 400, "bad-request", null);
		// 404 before the body's 422
		assertProblem(put(COLUMNS + "?class=Nope").webSession(web).json(columns("title")).send(), 404, "not-found",
				null);
		assertProblem(put(COLUMNS + "?class=Nope").webSession(web).json(new Body()).send(), 404, "not-found", null);
		assertProblem(put(COLUMNS + "?class=").webSession(web).json(columns("title")).send(), 404, "not-found",
				null);
		// 422
		assertFields(put(COLUMNS + "?class=Letters").webSession(web).json(new Body()).send(), "columns:required");
		assertFields(put(COLUMNS + "?class=Letters").webSession(web).json(columns()).send(), "columns:required");
		assertFields(put(COLUMNS + "?class=Letters").webSession(web).json(columns("title", "nope")).send(),
				"columns:invalid");
		assertFields(put(COLUMNS + "?class=Letters").webSession(web).json(columns("title", "size", "size")).send(),
				"columns:invalid");

		assertEquals(List.of(), actions());
		JsonNode page = ok(get(PROPERTIES).webSession(web).send()).json();
		assertTrue(page.path("classes").get(1).path("columns").isNull());
	}

	@Test
	public void testPageCarriesEachClassesPropertyColumns() throws Exception {
		JsonNode before = ok(get(PROPERTIES).webSession(web).send()).json().path("classes");
		for (JsonNode docClass : before)
			assertEquals("[]", docClass.path("propertyColumns").toString());

		ok(post(CUSTOM).webSession(web)
				.json(property("Invoice No", "TEXT").with("classes", List.of("Letters"))).send());
		JsonNode page = ok(post(CUSTOM).webSession(web).json(property("Amount", "NUMBER")).send()).json();

		String amount = "{\"id\":\"p.amount\",\"label\":\"Amount\",\"type\":\"decimal\",\"list\":false}";
		String number = "{\"id\":\"p.invoiceno\",\"label\":\"Invoice No\",\"type\":\"string\",\"list\":false}";
		JsonNode classes = page.path("classes");
		assertEquals(3, classes.size());
		assertEquals("[" + amount + "]", classes.get(0).path("propertyColumns").toString());
		assertEquals("[" + number + "," + amount + "]", classes.get(1).path("propertyColumns").toString());
		assertEquals("[" + amount + "]", classes.get(2).path("propertyColumns").toString());
	}

	@Test
	public void testSetAPropertyColumn() throws Exception {
		ok(post(CUSTOM).webSession(web)
				.json(property("Invoice No", "TEXT").with("classes", List.of("Letters"))).send());

		JsonNode page = ok(put(COLUMNS + "?class=Letters").webSession(web)
				.json(columns("title", "p.invoiceno", "edited")).send()).json();
		assertEquals(List.of("title", "p.invoiceno", "edited"), strings(page.path("classes").get(1).path("columns")));

		// One there isn't, and one that doesn't apply to the Class
		assertFields(put(COLUMNS + "?class=Letters").webSession(web).json(columns("title", "p.nosuch")).send(),
				"columns:invalid");
		assertFields(put(COLUMNS + "?class=Pleadings").webSession(web).json(columns("title", "p.invoiceno")).send(),
				"columns:invalid");
	}

	@Test
	public void testClearColumns() throws Exception {
		ok(put(COLUMNS + "?class=Letters").webSession(web).json(columns("title", "size")).send());

		JsonNode page = ok(delete(COLUMNS + "?class=Letters").webSession(web).send()).json();
		assertTrue(page.path("classes").get(1).path("columns").isNull());
		page = ok(delete(COLUMNS + "?class=Letters").webSession(web).send()).json();
		assertTrue(page.path("classes").get(1).path("columns").isNull());

		assertProblem(delete(COLUMNS).webSession(web).send(), 400, "bad-request", null);
		assertProblem(delete(COLUMNS + "?class=Nope").webSession(web).send(), 404, "not-found", null);
		assertEquals(List.of("class.columns-set", "class.columns-cleared"), actions());
	}

	@Test
	public void testColumnsNeedAnAdministrator() throws Exception {
		MockHttpSession clerk = signInWeb(fx.user("clerk"));
		String token = signInAdmin();
		List<ApiCall> calls = List.of(put(COLUMNS + "?class=Letters").json(columns("title", "size")),
				delete(COLUMNS + "?class=Letters"));
		List<String> recorded = records();

		for (ApiCall call : calls)
			assertProblem(call.webSession(clerk).send(), 403, "admins-only", null);
		for (ApiCall call : calls)
			assertProblem(call.token(token).send(), 403, "web-session-only", null);
		for (ApiCall call : calls)
			assertEquals(403, call.send().status());

		assertEquals(recorded, records());
		assertTrue(ok(get(PROPERTIES).webSession(web).send()).json().path("classes").get(1).path("columns")
				.isNull());
	}

	@Test
	public void testAClassWithAnAwkwardName() throws Exception {
		// An emoji too, a surrogate pair, which PostgreSQL keeps and the query carries whole
		String awkward = "R&D / 50% \"x\".y \uD83D\uDCC1";
		ok(post(CLASSES).webSession(web).json(name(awkward)).send());

		JsonNode page = ok(put(COLUMNS + "?class=" + enc(awkward)).webSession(web)
				.json(columns("title", "docNumber")).send()).json();

		assertEquals(List.of("title", "docNumber"), strings(page.path("classes").get(3).path("columns")));
		assertEquals(awkward, page.path("classes").get(3).path("name").textValue());
		page = ok(delete(COLUMNS + "?class=" + enc(awkward)).webSession(web).send()).json();
		assertTrue(page.path("classes").get(3).path("columns").isNull());
	}

	// Who gets in

	@Test
	public void testNonAdministrator403() throws Exception {
		MockHttpSession clerk = signInWeb(fx.user("clerk"));
		String token = signInAdmin();
		String before = ok(get(PROPERTIES).webSession(web).send()).text();
		List<String> recorded = records();

		for (ApiCall call : everyRoute())
			assertProblem(call.webSession(clerk).send(), 403, "admins-only", null);
		for (ApiCall call : everyRoute())
			assertProblem(call.token(token).send(), 403, "web-session-only", null);

		assertEquals(recorded, records());
		assertEquals(before, ok(get(PROPERTIES).webSession(web).send()).text());
	}

	// Helpers

	/** Every Properties route, each with what it takes */
	private List<ApiCall> everyRoute() {
		return List.of(get(PROPERTIES), post(CLASSES).json(name("Memos")),
				put(CLASSES + "?class=Letters").json(name("Mail")), delete(CLASSES + "?class=Pleadings"),
				put(CLASSES + "/order").json(names("Pleadings", "Letters", "Docs")),
				post(SUBCLASSES + "?class=Letters").json(name("Replies")),
				put(SUBCLASSES + "?class=Letters&subclass=Sub1").json(name("Received")),
				delete(SUBCLASSES + "?class=Letters&subclass=Sub2"),
				put(SUBCLASSES + "/order?class=Letters").json(names("Sub2", "Sub1")),
				post(CUSTOM).json(property("Fee", "NUMBER")),
				put(CUSTOM + "?name=fee").json(new Body().with("label", "Fees")), delete(CUSTOM + "?name=fee"),
				delete(CUSTOM + "/hidden?name=fee"),
				put(CUSTOM + "/order").json(names()));
	}

	/** @return a document filed in the matter with the Class and Subclass, as a filing would give them */
	private Document file(String fileName, String docClass, String docSubclass) throws Exception {
		Document document = fx.upload(documents, fileName, "Text", boss);
		awaitAsyncWork();
		setText(document, HealdanConstants.ATTR_DOCCLASS, docClass);
		if (docSubclass != null)
			setText(document, HealdanConstants.ATTR_DOCSUBCLASS, docSubclass);
		return document;
	}

	/** Gives the document the value as its own, as a person's edit does, so a later store keeps it */
	private void setText(Document document, String name, String value) {
		int updated = jdbc().update("update ld_document_ext set ld_stringvalue = ? where ld_docid = ? and ld_name = ?",
				value, document.getId(), name);
		if (updated == 0)
			jdbc().update("""
					insert into ld_document_ext (ld_docid, ld_mandatory, ld_type, ld_editor, ld_position,
					  ld_stringvalue, ld_name, ld_hidden, ld_readonly, ld_multiple)
					values (?, 0, 0, 0, 0, ?, ?, 0, 0, 0)
					""", document.getId(), value, name);
		LocalValueDAO.get().setLocal(LocalValueDAO.DOCUMENT, document.getId(), name, true);
		CacheEvictor.get().evictDocuments(List.of(document.getId()));
	}

	/** @return the document's value as its row holds it now */
	private String text(Document document, String name) {
		return jdbc().queryForObject("select ld_stringvalue from ld_document_ext where ld_docid = ? and ld_name = ?",
				String.class, document.getId(), name);
	}

	private static Body name(String name) {
		return new Body().with("name", name);
	}

	private static Body columns(String... ids) {
		return new Body().with("columns", List.of(ids));
	}

	private static List<String> strings(JsonNode array) {
		List<String> values = new ArrayList<>();
		for (JsonNode item : array)
			values.add(item.textValue());
		return values;
	}

	private static Body names(String... names) {
		return new Body().with("names", List.of(names));
	}

	private static Body property(String label, String kind, String... choices) {
		Body body = new Body().with("label", label).with("kind", kind);
		if (choices.length > 0)
			body.with("choices", List.of(choices));
		return body;
	}

	/** @return a custom property as the page answers it */
	private static JsonNode custom(ApiResponse page, String name) throws Exception {
		for (JsonNode property : page.json().path("custom"))
			if (name.equals(property.path("name").textValue()))
				return property;
		throw new AssertionError("No property " + name);
	}

	private static Map<String, Object> choice(String from, String to) {
		Body body = new Body().with("from", from).with("to", to);
		return body;
	}

	private static List<String> names(JsonNode array) {
		List<String> names = new ArrayList<>();
		for (JsonNode item : array)
			names.add(item.path("name").textValue());
		return names;
	}

	/** @return the Settings area's records' actions, oldest first */
	private List<String> actions() {
		return jdbc().queryForList("select hd_action from hd_admin_event where hd_area = 'SETTINGS' order by hd_id",
				String.class);
	}

	private static String enc(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private static ApiResponse ok(ApiResponse response) {
		assertEquals(response.toString(), 200, response.status());
		return response;
	}
}
