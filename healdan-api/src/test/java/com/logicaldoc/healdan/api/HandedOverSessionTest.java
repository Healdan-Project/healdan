// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.Date;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.FileUtils;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.navigation.MatterEntry;
import com.logicaldoc.healdan.navigation.MyMatters;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.healdan.token.Handovers;

/**
 * A session a handover code opened (the helper's Save page spec, section 7.1a) may do anything its device token can
 * do, and nothing more: the admin API, Change Password and the sign-in page's routes refuse it as they refuse the
 * token, it may end itself, and the web-session rule still binds it, as it binds any cookie session.
 */
public class HandedOverSessionTest extends ApiTestCase {

	private static final String HANDOVER = "/api/v1/auth/handover";

	private static final String SESSION = "/api/v1/session";

	private User boss;

	private Matter matter;

	private Folder documents;

	/** The device token a handover came from, and the web view's HTTP session */
	private record HandedOver(String token, MockHttpSession http) {
	}

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());

		// An administrator, so a refusal is the handover's and not the person's
		boss = fx.user("boss", Group.GROUP_ADMIN);
		Folder store = fx.store("Client Work");
		fx.grant(store, boss.getUserGroup(), Permission.READ, Permission.WRITE, Permission.ADD, Permission.DOWNLOAD);
		matter = fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents");
		documents = FolderDAO.get().findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents",
				Tenant.DEFAULT_ID, true).get(0);
	}

	/** @return a new device token of Boss's, and the HTTP session a code of its opened */
	private HandedOver handOver() {
		String token = signIn(boss);
		ApiResponse issued = post(HANDOVER).token(token).send();
		assertEquals(issued.toString(), 201, issued.status());
		MockHttpSession http = new MockHttpSession();
		ApiResponse redeemed = get(HANDOVER + "/" + issued.json().path("code").textValue() + "?to=/helper/save")
				.session(http).send();
		assertEquals(redeemed.toString(), 302, redeemed.status());
		return new HandedOver(token, http);
	}

	/** @return the id of the token {@code GET /v1/auth/tokens} marks as current, or -1 for none */
	private static long current(ApiResponse tokens) {
		assertEquals(tokens.toString(), 200, tokens.status());
		for (JsonNode token : tokens.json().path("items"))
			if (token.path("current").booleanValue())
				return token.path("id").asLong();
		return -1;
	}

	private static void assertWebSessionOnly(ApiResponse response) {
		assertEquals(response.toString(), 403, response.status());
		assertEquals("web-session-only", response.code());
	}

	@Test
	public void testCallerIsTheToken() {
		HandedOver handedOver = handOver();

		long byToken = current(get("/api/v1/auth/tokens").token(handedOver.token()).send());
		assertTrue(byToken > 0);
		assertEquals(byToken, current(get("/api/v1/auth/tokens").webSession(handedOver.http()).send()));
	}

	// As its token's caller, it signs the token out as the token would, which closes the session too
	@Test
	public void testRevokesItsToken() {
		HandedOver handedOver = handOver();
		String sid = sid(handedOver.http());

		ApiResponse out = delete("/api/v1/auth/tokens/current").webSession(handedOver.http()).send();
		assertEquals(out.toString(), 204, out.status());
		assertFalse(SessionManager.get().isOpen(sid));
		assertEquals(401, get("/api/v1/me").token(handedOver.token()).send().status());
	}

	@Test
	public void testAdminApiRefuses() {
		HandedOver handedOver = handOver();

		assertWebSessionOnly(get("/api/v1/admin/about").webSession(handedOver.http()).send());
	}

	@Test
	public void testChangePasswordRefuses() {
		HandedOver handedOver = handOver();

		assertWebSessionOnly(post("/api/v1/me/password").webSession(handedOver.http())
				.json(Map.of("currentPassword", HealdanFixtures.PASSWORD, "newPassword", "Pw9#Hlt-Qd4zR")).send());
		assertTrue(HealdanThrottle.isPassword("boss", HealdanFixtures.PASSWORD));
	}

	@Test
	public void testSignInReplacesIt() {
		HandedOver handedOver = handOver();
		String sid = sid(handedOver.http());

		// The sign-in page is shown to it, so its routes take the request, and a sign-in replaces the session
		ApiResponse reset = post("/api/v1/password-reset").webSession(handedOver.http())
				.json(Map.of("username", "boss")).send();
		assertEquals(reset.toString(), 202, reset.status());
		ApiResponse signedIn = post(SESSION).webSession(handedOver.http())
				.json(Map.of("username", "boss", "password", HealdanFixtures.PASSWORD)).send();
		assertEquals(signedIn.toString(), 200, signedIn.status());

		assertFalse(SessionManager.get().isOpen(sid));
		String replaced = sid(handedOver.http());
		assertNotEquals(sid, replaced);
		assertFalse(Handovers.handedOver(SessionManager.get().get(replaced)));
		// A person's own session, so the Admin API takes it
		assertEquals(200, get("/api/v1/admin/about").webSession(handedOver.http()).send().status());
	}

	@Test
	public void testEndsItself() {
		HandedOver handedOver = handOver();
		String sid = sid(handedOver.http());

		ApiResponse bearer = delete(SESSION).token(handedOver.token()).send();
		assertWebSessionOnly(bearer);

		ApiResponse out = delete(SESSION).webSession(handedOver.http()).send();
		assertEquals(out.toString(), 204, out.status());
		assertFalse(SessionManager.get().isOpen(sid));
		assertTrue(handedOver.http().isInvalid());
		// The token it came from still works
		assertEquals(200, get("/api/v1/me").token(handedOver.token()).send().status());
	}

	@Test
	public void testWebSessionRuleStillBinds() throws Exception {
		HandedOver handedOver = handOver();
		String sid = sid(handedOver.http());

		ApiResponse noClient = post("/api/v1/folders").session(handedOver.http())
				.header(ApiCall.FETCH_SITE, "same-origin").json(Map.of("parentId", documents.getId(), "name", "Drafts"))
				.send();
		assertEquals(noClient.toString(), 403, noClient.status());
		assertEquals(WebSessionRoute.REFUSED, noClient.code());

		ApiResponse otherOrigin = get("/api/v1/me").webSession(handedOver.http())
				.header("Origin", "https://elsewhere.example").send();
		assertEquals(otherOrigin.toString(), 403, otherOrigin.status());
		assertEquals(WebSessionRoute.REFUSED, otherOrigin.code());

		// Another site's request is told as one with no token is, as for any cookie session
		ApiResponse crossSite = get("/api/v1/me").session(handedOver.http()).header(ApiCall.FETCH_SITE, "cross-site")
				.send();
		assertEquals(crossSite.toString(), 401, crossSite.status());
		assertEquals("Bearer", crossSite.header("WWW-Authenticate"));
		ApiResponse crossSiteOut = delete(SESSION).session(handedOver.http()).header(ApiCall.FETCH_SITE, "cross-site")
				.header(ApiCall.CLIENT, "web").send();
		assertEquals(crossSiteOut.toString(), 401, crossSiteOut.status());

		// The sign-in page's routes, which check the rule themselves, refuse it before the handover
		ApiResponse signInCrossSite = post(SESSION).session(handedOver.http()).header(ApiCall.FETCH_SITE, "cross-site")
				.header(ApiCall.CLIENT, "web").json(Map.of("username", "boss", "password", HealdanFixtures.PASSWORD))
				.send();
		assertEquals(signInCrossSite.toString(), 403, signInCrossSite.status());
		assertEquals(WebSessionRoute.REFUSED, signInCrossSite.code());

		assertTrue(SessionManager.get().isOpen(sid));
		assertEquals(0, FolderDAO.get().findByName(documents, "Drafts", Tenant.DEFAULT_ID, true).size());
	}

	@Test
	public void testRevokedTokenSignsItOut() throws Exception {
		HandedOver handedOver = handOver();
		ApiTokens.get().revoke(ApiTokens.get().findUsable(handedOver.token(), new Date()).orElseThrow());

		ApiResponse response = get("/api/v1/me").webSession(handedOver.http()).send();
		assertEquals(response.toString(), 401, response.status());
		assertEquals("unauthenticated", response.code());
	}

	// A token that stops working without a revocation, as by its idle limit, closes the session at its next call
	@Test
	public void testIdleTokenSignsItOut() throws Exception {
		HandedOver handedOver = handOver();
		String sid = sid(handedOver.http());
		jdbc().update("update hd_api_token set hd_lastused = ? where hd_hash = ?",
				new Date(System.currentTimeMillis() - 400L * 24 * 60 * 60 * 1000), ApiTokens.hash(handedOver.token()));
		assertTrue(SessionManager.get().isOpen(sid));

		ApiResponse response = get("/api/v1/me").webSession(handedOver.http()).send();
		assertEquals(response.toString(), 401, response.status());
		assertEquals("unauthenticated", response.code());
		assertFalse(SessionManager.get().isOpen(sid));
	}

	@Test
	public void testOrdinaryWorkStillWorks() throws Exception {
		MyMatters.get().add(boss.getId(), matter.getFolderId());
		HandedOver handedOver = handOver();

		ApiResponse mine = get("/api/v1/matters/mine").webSession(handedOver.http()).send();
		assertEquals(mine.toString(), 200, mine.status());
		assertEquals(matter.getId(), mine.json().path("items").path(0).path("id").asLong());

		ApiResponse form = get("/api/v1/folders/" + documents.getId() + "/form").webSession(handedOver.http()).send();
		assertEquals(form.toString(), 200, form.status());

		ApiResponse created = post("/api/v1/folders").webSession(handedOver.http())
				.json(Map.of("parentId", documents.getId(), "name", "Drafts")).send();
		assertEquals(created.toString(), 201, created.status());
	}

	/** The Save page's "+" (#418): the session adds a matter to My Matters, as its device token may */
	@Test
	public void testAddsAMatterToMyMatters() throws Exception {
		HandedOver handedOver = handOver();
		assertTrue(MyMatters.get().list(boss.getId()).isEmpty());

		ApiResponse added = put("/api/v1/me/matters/" + matter.getFolderId()).webSession(handedOver.http()).send();
		assertEquals(added.toString(), 204, added.status());
		assertEquals(List.of(matter.getFolderId()),
				MyMatters.get().list(boss.getId()).stream().map(MatterEntry::folderId).toList());
	}
}
