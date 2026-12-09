// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import static com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.assertProblem;
import static com.logicaldoc.healdan.api.admin.AdminUsersResourceTest.assertFields;
import static com.logicaldoc.healdan.api.admin.PeopleFixtures.actions;
import static com.logicaldoc.healdan.api.admin.PeopleFixtures.emailSetUp;
import static com.logicaldoc.healdan.api.admin.PeopleFixtures.records;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.api.ApiCall;
import com.logicaldoc.healdan.api.ApiJson;
import com.logicaldoc.healdan.api.ApiResponse;
import com.logicaldoc.healdan.api.ApiTestCase;
import com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.Body;
import com.logicaldoc.healdan.signin.IdClaims;
import com.logicaldoc.healdan.signin.Preset;
import com.logicaldoc.healdan.signin.SecretBox;
import com.logicaldoc.healdan.signin.SignInAccounts;
import com.logicaldoc.healdan.signin.SignInProvider;
import com.logicaldoc.healdan.signin.SignInProviders;
import com.logicaldoc.healdan.signin.SignInTestHooks;
import com.logicaldoc.healdan.support.FakeProvider;
import com.logicaldoc.healdan.support.LogCapture;

/**
 * The Sign-In routes, {@code /v1/admin/sign-in} (Admin app Stage 2 spec sections 7.1, 7.2 and 8.1), and a person's
 * Unlink, {@code POST /v1/admin/users/{id}/unlink}, every answer checked against {@code openapi-admin.yaml}: the
 * screen, Add Provider, a provider's page and its Save, Remove, Check, Linked People, Unlink Everyone, the options and
 * the buttons' order. The checks come in the contract's order, each refusal with its code; every change is in the
 * administration record; and a client secret is in no answer, problem, record or log line.
 */
public class AdminSignInResourceTest extends ApiTestCase {

	private static final String SIGN_IN = "/api/v1/admin/sign-in";

	private static final String PROVIDERS = SIGN_IN + "/providers";

	private static final String USERS = "/api/v1/admin/users";

	private static final String SECRET = "Sealed-Value-8d2f";

	private static final String ISSUER = "https://login.entra.example/v2.0";

	/** The secret every route's Save sends */
	private static final String ROUTE_SECRET = "Route-Secret-4ff5";

	private PeopleFixtures people;

	private MockHttpSession web;

	private Group litigation;

	@Before
	public void prepare() throws Exception {
		people = new PeopleFixtures(fx);
		people.start();
		web = signInWeb(fx.user("boss", "admin"));
		litigation = fx.group("Litigation");
	}

	@After
	public void finish() {
		people.finish();
	}

	@Test
	public void testTheAreas() throws Exception {
		assertEquals(AdminArea.SIGN_IN, AdminSignInResource.class.getAnnotation(AdminRoute.class).value());
		// A person's Unlink is the People area's, beside their other actions
		assertEquals(AdminArea.PEOPLE, AdminUsersResource.class.getAnnotation(AdminRoute.class).value());
		assertNotNull(AdminUsersResource.class.getMethod("unlink", long.class));
	}

	// The screen

	@Test
	public void testTheSignInScreen() throws Exception {
		JsonNode screen = ok(get(SIGN_IN).webSession(web).send()).json();
		assertEquals(0, screen.path("providers").size());
		assertEquals(SignInProviders.DEFAULT_PASSWORD_LABEL, screen.path("options").path("passwordLabel").textValue());
		assertFalse(screen.path("options").path("adminAlert").booleanValue());
		assertEquals(List.of("admin"), texts(screen.path("options").path("recipients")));
		assertFalse(screen.path("outgoingEmail").booleanValue());

		ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send());
		emailSetUp();
		ApiResponse response = ok(get(SIGN_IN).webSession(web).send());

		screen = response.json();
		assertTrue(screen.path("outgoingEmail").booleanValue());
		JsonNode row = screen.path("providers").get(0);
		assertEquals("entra", row.path("id").textValue());
		assertEquals("entra", row.path("preset").textValue());
		assertEquals("Sign In with Microsoft", row.path("label").textValue());
		assertTrue(row.path("enabled").booleanValue());
		assertTrue(row.path("hasSecret").booleanValue());
		assertEquals(0, row.path("linked").asInt());
		assertTrue(row.path("checked").isNull());
		assertTrue(row.path("checkedOk").isNull());
		assertNoSecret(response.text(), SECRET);
	}

	// Add Provider

	@Test
	public void testAddProvider() throws Exception {
		ApiResponse response = post(PROVIDERS).webSession(web).json(new Body().with("id", "entra").with("preset",
				"entra")).send();

		JsonNode page = ok(response).json();
		assertEquals("entra", page.path("id").textValue());
		assertEquals("entra", page.path("preset").textValue());
		assertEquals("Sign In with Microsoft", page.path("label").textValue());
		// Off, with nothing it needs, until it's saved
		assertFalse(page.path("enabled").booleanValue());
		assertFalse(page.path("hasSecret").booleanValue());
		assertTrue(page.path("issuer").isNull());
		assertTrue(page.path("clientId").isNull());
		assertEquals("oid", page.path("identityClaim").textValue());
		assertEquals("preferred_username", page.path("usernameClaim").textValue());
		assertTrue(page.path("linkByEmail").booleanValue());
		assertEquals(0, page.path("groups").size());
		assertEquals(0, page.path("linked").asInt());
		assertTrue(page.path("checked").isNull());
		assertEquals("http://localhost:8080/api/signin/entra/callback", page.path("redirect").textValue());
		assertFalse(page.path("redirectGuessed").booleanValue());
		assertEquals("sub", ok(post(PROVIDERS).webSession(web).json(new Body().with("id", "auth").with("preset",
				"authentik")).send()).json().path("identityClaim").textValue());

		// Nothing is stored or recorded until it's saved
		assertEquals(0, ok(get(SIGN_IN).webSession(web).send()).json().path("providers").size());
		assertProblem(get(PROVIDERS + "/entra").webSession(web).send(), 404, "not-found", null);
		assertEquals(List.of(), records());

		// The body, then the fields, then the id's own refusals, each in SignInProviders' words
		assertProblem(post(PROVIDERS).webSession(web).json("[]").send(), 400, "bad-request", null);
		assertProblem(post(PROVIDERS).webSession(web).json(new Body().with("id", "entra").with("kind", "entra"))
				.send(), 400, "bad-request", null);
		assertFields(post(PROVIDERS).webSession(web).json(new Body()).send(), "id:required", "preset:required");
		assertFields(post(PROVIDERS).webSession(web).json(new Body().with("id", " ").with("preset", "keycloak"))
				.send(), "id:required", "preset:invalid");
		ApiResponse invalid = post(PROVIDERS).webSession(web).json(new Body().with("id", "Not An Id").with("preset",
				"entra")).send();
		assertFields(invalid, "id:invalid");
		assertEquals("A provider's id can have only lower-case letters, digits and hyphens, and at most 32 "
				+ "characters.", invalid.json().path("fields").get(0).path("detail").textValue());
		ApiResponse reserved = post(PROVIDERS).webSession(web).json(new Body().with("id", "done").with("preset",
				"entra")).send();
		assertFields(reserved, "id:id-reserved");
		assertEquals("The id 'done' is already used. Choose another.", reserved.json().path("detail").textValue());
		ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send());
		ApiResponse taken = post(PROVIDERS).webSession(web).json(new Body().with("id", "entra").with("preset",
				"other")).send();
		assertFields(taken, "id:id-taken");
		assertEquals("The id 'entra' is already used. Choose another.", taken.json().path("detail").textValue());
		assertEquals(List.of("sign-in-provider.added"), actions(SignInAdministrationKinds.PROVIDER));
	}

	// A provider's page and its Save

	@Test
	public void testSaveAProvider() throws Exception {
		ApiResponse response = put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send();

		JsonNode page = ok(response).json();
		assertEquals("entra", page.path("id").textValue());
		assertEquals("entra", page.path("preset").textValue());
		assertTrue(page.path("enabled").booleanValue());
		assertEquals(ISSUER, page.path("issuer").textValue());
		assertEquals("client-1", page.path("clientId").textValue());
		assertTrue(page.path("hasSecret").booleanValue());
		JsonNode row = page.path("groups").get(0);
		assertEquals("g-lit", row.path("value").textValue());
		assertEquals(litigation.getId(), row.path("groupId").asLong());
		assertEquals("Litigation", row.path("groupName").textValue());
		assertFalse(row.path("deleted").booleanValue());
		assertNoSecret(response.text(), SECRET);
		assertEquals(SECRET, SignInProviders.get().secret("entra"));
		assertEquals(List.of("sign-in-provider.added"), actions(SignInAdministrationKinds.PROVIDER));

		// A new provider's page saved under an id a provider has meanwhile is refused as Add Provider refuses it,
		// and the provider that has it stays as it was
		ApiResponse taken = put(PROVIDERS + "/entra").webSession(web).json(added("Other-Secret-12ab").with("label",
				"Sign In with Someone Else").with("enabled", false)).send();
		assertFields(taken, "id:id-taken");
		assertEquals(SECRET, SignInProviders.get().secret("entra"));
		assertTrue(SignInProviders.get().find("entra").orElseThrow().enabled());
		assertEquals("Sign In with Microsoft", SignInProviders.get().find("entra").orElseThrow().label());
		assertNoSecret(taken.text(), "Other-Secret-12ab");

		// Its page says a secret is stored, never what it is
		ApiResponse read = ok(get(PROVIDERS + "/entra").webSession(web).send());
		assertEquals(page, read.json());
		assertNoSecret(read.text(), SECRET);

		// A save with no secret, or a blank one, keeps the one stored
		page = ok(put(PROVIDERS + "/entra").webSession(web).json(provider(null).with("label", "Sign In with Contoso"))
				.send()).json();
		assertEquals("Sign In with Contoso", page.path("label").textValue());
		assertTrue(page.path("hasSecret").booleanValue());
		ok(put(PROVIDERS + "/entra").webSession(web).json(provider("  ").with("label", "Sign In with Contoso")).send());
		assertEquals(SECRET, SignInProviders.get().secret("entra"));
		// The preset only counts when the save adds the provider
		assertEquals("entra", ok(put(PROVIDERS + "/entra").webSession(web).json(provider(null).with("label",
				"Sign In with Contoso").with("preset", "other")).send()).json().path("preset").textValue());
		assertEquals(List.of("sign-in-provider.added", "sign-in-provider.changed"),
				actions(SignInAdministrationKinds.PROVIDER));

		assertProblem(get(PROVIDERS + "/ghost").webSession(web).send(), 404, "not-found", null);
		assertProblem(get(PROVIDERS + "/Not%20An%20Id").webSession(web).send(), 404, "not-found", null);
	}

	/**
	 * Each page says whether a plain http:// issuer is taken ({@code httpAllowed}), as {@code SignInProviders} judges
	 * it, so the page says before Save what the save would refuse: no on a server without
	 * {@code HEALDAN_SIGNIN_ALLOW_HTTP}, which then refuses one, and yes on a test stack's sign-in overlay
	 */
	@Test
	public void testThePageSaysWhetherAPlainHttpIssuerIsTaken() throws Exception {
		String http = "http://keycloak:8080/realms/healdan";
		try {
			SignInTestHooks.allowHttp(false);
			assertFalse(ok(post(PROVIDERS).webSession(web).json(new Body().with("id", "entra").with("preset", "entra"))
					.send()).json().path("httpAllowed").booleanValue());
			assertFalse(ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send()).json()
					.path("httpAllowed").booleanValue());
			assertFalse(ok(get(PROVIDERS + "/entra").webSession(web).send()).json().path("httpAllowed").booleanValue());
			ApiResponse refused = put(PROVIDERS + "/entra").webSession(web).json(provider(null).with("issuer", http))
					.send();
			assertProblem(refused, 409, "refused", "The issuer address must start with https://.");

			SignInTestHooks.allowHttp(true);
			assertTrue(ok(post(PROVIDERS).webSession(web).json(new Body().with("id", "auth").with("preset",
					"authentik")).send()).json().path("httpAllowed").booleanValue());
			assertTrue(ok(get(PROVIDERS + "/entra").webSession(web).send()).json().path("httpAllowed").booleanValue());
			JsonNode saved = ok(put(PROVIDERS + "/entra").webSession(web).json(provider(null).with("issuer", http))
					.send()).json();
			assertTrue(saved.path("httpAllowed").booleanValue());
			assertEquals(http, saved.path("issuer").textValue());
		} finally {
			SignInTestHooks.reset();
		}
	}

	@Test
	public void testTheSavesChecksInOrder() throws Exception {
		String typed = "Typed-Secret-55aa";
		List<ApiResponse> answers = new ArrayList<>();

		// 400: the body
		answers.add(put(PROVIDERS + "/entra").webSession(web).json("[]").send());
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(typed).with("colour", "blue")).send());
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(typed).with("groups",
				Arrays.asList((Object) null))).send());
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(typed).with("groups",
				List.of(new Body().with("value", "g-lit")))).send());
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(typed).with("enabled", "yes")).send());
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(typed).with("secret", List.of(typed)))
				.send());
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(typed).with("label", "Sign\u0000In"))
				.send());
		for (ApiResponse answer : answers)
			assertProblem(answer, 400, "bad-request", null);

		// 404: a save that doesn't add, of a provider nobody has, before its fields
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(new Body().with("secret", typed)).send());
		assertProblem(answers.getLast(), 404, "not-found", null);

		// 422: the fields, in the form's order; the secret only when the save adds the provider
		ApiResponse fields = put(PROVIDERS + "/entra").webSession(web).json(new Body().with("secret", typed).with("adding", true)).send();
		answers.add(fields);
		assertFields(fields, "label:required", "enabled:required", "issuer:required", "clientId:required",
				"identityClaim:required", "usernameClaim:required", "emailClaim:required", "groupsClaim:required",
				"linkByEmail:required", "groups:required");
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(added(typed).with("label", "  ")).send());
		assertFields(answers.getLast(), "label:required");
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(added(null)).send());
		assertFields(answers.getLast(), "secret:required");
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(added(typed).with("preset", "keycloak")).send());
		assertFields(answers.getLast(), "preset:invalid");
		// The id in the path, as Add Provider refuses it
		answers.add(put(PROVIDERS + "/done").webSession(web).json(added(typed)).send());
		assertFields(answers.getLast(), "id:id-reserved");
		answers.add(put(PROVIDERS + "/Not%20An%20Id").webSession(web).json(added(typed)).send());
		assertFields(answers.getLast(), "id:invalid");
		answers.add(put(PROVIDERS + "/" + "a".repeat(33)).webSession(web).json(added(typed)).send());
		assertFields(answers.getLast(), "id:invalid");

		// 409: SignInProviders' refusals, in its words
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(added(typed).with("identityClaim", "email"))
				.send());
		assertProblem(answers.getLast(), 409, "refused", null);
		assertTrue(answers.getLast().toString(), answers.getLast().json().path("detail").textValue()
				.startsWith("The identity claim can't be email"));
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(added(typed).with("groups",
				List.of(new Body().with("value", "g-x").with("groupId", 999_999)))).send());
		assertProblem(answers.getLast(), 409, "refused", "There is no Healdan group with id 999999.");
		answers.add(put(PROVIDERS + "/entra").webSession(web).json(added(typed).with("issuer",
				"http://login.entra.example/v2.0")).send());
		assertProblem(answers.getLast(), 409, "refused", "The issuer address must start with https://.");

		// Nothing was stored or recorded, and no answer holds the secret sent
		assertProblem(get(PROVIDERS + "/entra").webSession(web).send(), 404, "not-found", null);
		assertEquals(List.of(), SignInProviders.get().all());
		assertEquals(List.of(), records());
		for (ApiResponse answer : answers)
			assertNoSecret(answer.text(), typed);
	}

	@Test
	public void testALinkedProvidersLockedFieldsAndRemove() throws Exception {
		ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send());
		User jane = link("entra", "jane");
		String typed = "Typed-Secret-77bb";

		ApiResponse issuer = put(PROVIDERS + "/entra").webSession(web).json(provider(typed).with("issuer",
				"https://login.other.example/v2.0")).send();
		assertProblem(issuer, 409, "provider-linked", "The issuer address can't change while the provider entra has "
				+ "1 account linked. Unlink its accounts first.");
		assertNoSecret(issuer.text(), typed);
		assertProblem(put(PROVIDERS + "/entra").webSession(web).json(provider(null).with("identityClaim", "sub"))
				.send(), 409, "provider-linked", "The identity claim can't change while the provider entra has 1 "
						+ "account linked. Unlink its accounts first.");
		// A value's own rule comes first, as on the Sign-In tab: an identity claim people can change is refused as
		// that, whoever is linked
		ApiResponse mutable = put(PROVIDERS + "/entra").webSession(web).json(provider(null).with("identityClaim",
				"email")).send();
		assertProblem(mutable, 409, "refused", null);
		assertTrue(mutable.toString(), mutable.json().path("detail").textValue()
				.startsWith("The identity claim can't be email"));
		// A trailing slash isn't a change of issuer
		ok(put(PROVIDERS + "/entra").webSession(web).json(provider(null).with("issuer", ISSUER + "/")).send());
		assertEquals(1, ok(get(PROVIDERS + "/entra").webSession(web).send()).json().path("linked").asInt());

		assertProblem(delete(PROVIDERS + "/entra").webSession(web).send(), 409, "provider-linked",
				"The provider entra still has 1 account linked. Unlink its accounts first.");
		assertNotNull(SignInProviders.get().find("entra").orElse(null));
		assertEquals(SECRET, SignInProviders.get().secret("entra"));

		ok(post(USERS + "/" + jane.getId() + "/unlink").webSession(web).send());
		ApiResponse removed = delete(PROVIDERS + "/entra").webSession(web).send();
		assertEquals(removed.toString(), 204, removed.status());
		assertProblem(get(PROVIDERS + "/entra").webSession(web).send(), 404, "not-found", null);
		assertProblem(delete(PROVIDERS + "/entra").webSession(web).send(), 404, "not-found", null);
		assertProblem(delete(PROVIDERS + "/Not%20An%20Id").webSession(web).send(), 404, "not-found", null);
		// Its page saved after the remove, a secret typed, doesn't add it again
		assertProblem(put(PROVIDERS + "/entra").webSession(web).json(provider(typed)).send(), 404, "not-found", null);
		assertEquals(List.of(), SignInProviders.get().all());
		assertEquals(List.of("sign-in-provider.added", "sign-in-provider.changed",
				"sign-in-provider.account-unlinked", "sign-in-provider.removed"),
				actions(SignInAdministrationKinds.PROVIDER));
	}

	// The secret key file missing

	@Test
	public void testASecretWithTheKeyMissing() throws Exception {
		String property = System.getProperty(SecretBox.KEY_PROPERTY);
		// Only the build's own key file, never the one in the home folder of whoever runs it
		Assume.assumeNotNull(property);
		Path keyFile = Path.of(property.trim());
		ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send());
		String typed = "Typed-Secret-99cc";
		byte[] key = Files.readAllBytes(keyFile);
		Files.delete(keyFile);
		try {
			ApiResponse refused = put(PROVIDERS + "/entra").webSession(web).json(provider(typed).with("label",
					"Relabelled")).send();
			assertProblem(refused, 409, "secret-key-missing", "Healdan's secret key file is missing, and 1 stored "
					+ "value is sealed with it. Restore it from a backup and save again, or make a new key.");
			assertEquals(1, refused.json().path("sealed").asLong());
			assertNoSecret(refused.text(), typed);
			assertFalse(Files.exists(keyFile));
			assertEquals("Sign In with Microsoft", SignInProviders.get().find("entra").orElseThrow().label());
			assertEquals(List.of("sign-in-provider.added"), actions(SignInAdministrationKinds.PROVIDER));

			// With the administrator's word, a new key seals it
			JsonNode page = ok(put(PROVIDERS + "/entra").webSession(web).json(provider(typed).with("label",
					"Relabelled").with("newKey", true)).send()).json();
			assertEquals("Relabelled", page.path("label").textValue());
			assertTrue(page.path("hasSecret").booleanValue());
			assertTrue(Files.exists(keyFile));
			assertEquals(typed, SignInProviders.get().secret("entra"));
		} finally {
			// The build's key, for the tests after this one
			Files.write(keyFile, key);
		}
	}

	// Check

	@Test
	public void testCheck() throws Exception {
		try (FakeProvider fake = FakeProvider.start()) {
			fake.asProvider("fake", Preset.ENTRA);

			JsonNode check = ok(post(PROVIDERS + "/fake/check").webSession(web).send()).json();

			assertTrue(check.toString(), check.path("ok").booleanValue());
			assertEquals(0, check.path("problems").size());
			assertNotNull(check.path("checked").textValue());
			JsonNode row = ok(get(SIGN_IN).webSession(web).send()).json().path("providers").get(0);
			assertEquals(check.path("checked"), row.path("checked"));
			assertTrue(row.path("checkedOk").booleanValue());
			assertTrue(ok(get(PROVIDERS + "/fake").webSession(web).send()).json().path("checkedOk").booleanValue());
		}

		// The provider no longer answers: each problem in a sentence
		JsonNode check = ok(post(PROVIDERS + "/fake/check").webSession(web).send()).json();
		assertFalse(check.path("ok").booleanValue());
		assertTrue(check.path("problems").size() > 0);
		assertFalse(ok(get(SIGN_IN).webSession(web).send()).json().path("providers").get(0).path("checkedOk")
				.booleanValue());
		assertEquals(List.of("sign-in-provider.checked", "sign-in-provider.checked"),
				actions(SignInAdministrationKinds.PROVIDER));

		assertProblem(post(PROVIDERS + "/ghost/check").webSession(web).send(), 404, "not-found", null);
		assertEquals(2, records().size());
	}

	// Turn On and Turn Off

	/** They change enabled alone, so a page read before another administrator's save can't undo it */
	@Test
	public void testTurnOffAndOn() throws Exception {
		ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send());
		// Another administrator's change since this page was read
		ok(put(PROVIDERS + "/entra").webSession(web).json(provider(null).with("label", "Sign In with Contoso")
				.with("groups", List.of())).send());
		jdbc().update("delete from hd_admin_event");

		ApiResponse response = post(PROVIDERS + "/entra/enabled").webSession(web).json(new Body().with("enabled",
				false)).send();

		JsonNode off = ok(response).json();
		assertFalse(off.path("enabled").booleanValue());
		assertEquals("Sign In with Contoso", off.path("label").textValue());
		assertEquals(0, off.path("groups").size());
		assertTrue(off.path("hasSecret").booleanValue());
		assertEquals(SECRET, SignInProviders.get().secret("entra"));
		assertNoSecret(response.text(), SECRET);
		assertEquals(off, ok(get(PROVIDERS + "/entra").webSession(web).send()).json());
		assertEquals(List.of("sign-in-provider.changed"), actions(SignInAdministrationKinds.PROVIDER));
		assertEquals("{\"enabled\":{\"before\":\"true\",\"after\":\"false\"}}",
				PeopleFixtures.detail("sign-in-provider.changed"));

		// The same again changes nothing, and isn't recorded
		assertFalse(ok(post(PROVIDERS + "/entra/enabled").webSession(web).json(new Body().with("enabled", false))
				.send()).json().path("enabled").booleanValue());
		assertEquals(1, records().size());
		assertTrue(ok(post(PROVIDERS + "/entra/enabled").webSession(web).json(new Body().with("enabled", true))
				.send()).json().path("enabled").booleanValue());
		assertEquals(2, records().size());

		// The body, the provider, the member, then the rules
		assertProblem(post(PROVIDERS + "/entra/enabled").webSession(web).json("[]").send(), 400, "bad-request", null);
		assertProblem(post(PROVIDERS + "/entra/enabled").webSession(web).json(new Body().with("enabled", "yes"))
				.send(), 400, "bad-request", null);
		assertProblem(post(PROVIDERS + "/entra/enabled").webSession(web).json(new Body().with("enabled", true)
				.with("label", "x")).send(), 400, "bad-request", null);
		assertProblem(post(PROVIDERS + "/ghost/enabled").webSession(web).json(new Body().with("enabled", true))
				.send(), 404, "not-found", null);
		assertFields(post(PROVIDERS + "/entra/enabled").webSession(web).json(new Body()).send(), "enabled:required");
		try {
			// A stored value that no longer passes its rule refuses Turn On, as the page's Save would be refused; Turn
			// Off always works
			SignInTestHooks.allowHttp(true);
			ok(put(PROVIDERS + "/entra").webSession(web).json(provider(null).with("enabled", true)
					.with("issuer", "http://keycloak:8080/realms/healdan")).send());
			SignInTestHooks.allowHttp(false);
			assertFalse(ok(post(PROVIDERS + "/entra/enabled").webSession(web).json(new Body().with("enabled", false))
					.send()).json().path("enabled").booleanValue());
			assertProblem(post(PROVIDERS + "/entra/enabled").webSession(web).json(new Body().with("enabled", true))
					.send(), 409, "refused", "The issuer address must start with https://.");
			assertFalse(SignInProviders.get().find("entra").orElseThrow().enabled());
		} finally {
			SignInTestHooks.allowHttp(false);
		}
		assertEquals(4, records().size());
	}

	// Linked People, and Unlink Everyone

	@Test
	public void testLinkedPeople() throws Exception {
		ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send());
		for (String name : List.of("jane", "bob", "carol"))
			link("entra", name);

		JsonNode page = ok(get(PROVIDERS + "/entra/linked?limit=2").webSession(web).send()).json();
		assertEquals(List.of("bob", "carol"), usernames(page));
		assertEquals(3, page.path("total").asLong());
		assertEquals(0, page.path("offset").asInt());
		assertEquals(2, page.path("limit").asInt());
		JsonNode bob = page.path("items").get(0);
		assertEquals(UserDAO.get().findByUsername("bob").getId(), bob.path("userId").asLong());
		assertEquals("email", bob.path("how").textValue());
		assertFalse(bob.path("name").textValue().isBlank());
		assertNotNull(bob.path("linked").textValue());
		assertNotNull(bob.path("lastSignIn").textValue());
		page = ok(get(PROVIDERS + "/entra/linked?offset=2&limit=2").webSession(web).send()).json();
		assertEquals(List.of("jane"), usernames(page));
		assertEquals(2, page.path("offset").asInt());
		assertEquals(50, ok(get(PROVIDERS + "/entra/linked").webSession(web).send()).json().path("limit").asInt());

		// By username or name, in any case
		page = ok(get(PROVIDERS + "/entra/linked?q=%20JAN%20").webSession(web).send()).json();
		assertEquals(List.of("jane"), usernames(page));
		assertEquals(1, page.path("total").asLong());

		for (String query : List.of("?offset=-1", "?limit=0", "?limit=201", "?offset=x"))
			assertProblem(get(PROVIDERS + "/entra/linked" + query).webSession(web).send(), 400, "bad-request", null);
		assertProblem(get(PROVIDERS + "/ghost/linked").webSession(web).send(), 404, "not-found", null);
	}

	@Test
	public void testUnlinkEveryone() throws Exception {
		ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send());
		link("entra", "jane");
		link("entra", "bob");

		ApiResponse response = ok(post(PROVIDERS + "/entra/unlink-all").webSession(web).send());

		Set<String> unlinked = new TreeSet<>();
		for (JsonNode person : response.json().path("unlinked")) {
			unlinked.add(person.path("username").textValue());
			// Outgoing email isn't set up: shown
			assertTrue(person.toString(), person.path("temporaryPassword").isTextual());
			assertEquals(UserDAO.get().findByUsername(person.path("username").textValue()).getId(),
					person.path("userId").asLong());
		}
		assertEquals(Set.of("bob", "jane"), unlinked);
		assertEquals(0, ok(get(PROVIDERS + "/entra/linked").webSession(web).send()).json().path("total").asLong());
		assertEquals(List.of("sign-in-provider.added", "sign-in-provider.account-unlinked",
				"sign-in-provider.account-unlinked"), actions(SignInAdministrationKinds.PROVIDER));

		// Nobody left
		assertEquals(0, ok(post(PROVIDERS + "/entra/unlink-all").webSession(web).send()).json().path("unlinked")
				.size());
		assertEquals(3, records().size());
		assertProblem(post(PROVIDERS + "/ghost/unlink-all").webSession(web).send(), 404, "not-found", null);
	}

	// The options and the order

	@Test
	public void testTheOptions() throws Exception {
		fx.user("jane");

		JsonNode screen = ok(put(SIGN_IN + "/options").webSession(web).json(new Body().with("passwordLabel",
				"Sign In with Your Firm Password").with("adminAlert", true).with("recipients",
						List.of("admin", " jane "))).send()).json();

		assertEquals("Sign In with Your Firm Password", screen.path("options").path("passwordLabel").textValue());
		assertTrue(screen.path("options").path("adminAlert").booleanValue());
		assertEquals(List.of("admin", "jane"), texts(screen.path("options").path("recipients")));
		assertEquals(List.of("sign-in.options-changed"), actions(SignInAdministrationKinds.OPTIONS));

		// The body: a null recipient, or text Healdan can't keep
		assertProblem(put(SIGN_IN + "/options").webSession(web).json("[]").send(), 400, "bad-request", null);
		assertProblem(put(SIGN_IN + "/options").webSession(web).json(options("Sign In", true, Arrays.asList("admin",
				null))).send(), 400, "bad-request", null);
		assertProblem(put(SIGN_IN + "/options").webSession(web).json(options("Sign\u0000In", true, List.of("admin")))
				.send(), 400, "bad-request", null);
		// The fields
		assertFields(put(SIGN_IN + "/options").webSession(web).json(new Body()).send(), "passwordLabel:required",
				"adminAlert:required", "recipients:required");
		assertFields(put(SIGN_IN + "/options").webSession(web).json(options(" ", false, List.of())).send(),
				"passwordLabel:required");
		// SignInProviders' refusals
		assertProblem(put(SIGN_IN + "/options").webSession(web).json(options("Sign In", true, List.of("nobody")))
				.send(), 409, "refused", "'nobody' isn't a user, so it can't get the alert.");
		assertProblem(put(SIGN_IN + "/options").webSession(web).json(options("Sign In", true, List.of(" "))).send(),
				409, "refused", "Name at least one recipient for the alert.");
		assertEquals(1, records().size());
	}

	@Test
	public void testTheOrder() throws Exception {
		ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send());
		ok(put(PROVIDERS + "/authentik").webSession(web).json(added(SECRET).with("preset", "authentik")
				.with("identityClaim", "sub").with("issuer", "https://auth.firm.example/application/o/h/")).send());

		JsonNode screen = ok(put(SIGN_IN + "/order").webSession(web).json(new Body().with("ids",
				List.of("authentik", "entra"))).send()).json();

		assertEquals(List.of("authentik", "entra"), ids(screen.path("providers")));
		assertEquals(List.of("sign-in.order-changed"), actions(SignInAdministrationKinds.OPTIONS));

		assertProblem(put(SIGN_IN + "/order").webSession(web).json("[]").send(), 400, "bad-request", null);
		assertProblem(put(SIGN_IN + "/order").webSession(web).json(new Body().with("ids", Arrays.asList("entra",
				null))).send(), 400, "bad-request", null);
		assertFields(put(SIGN_IN + "/order").webSession(web).json(new Body()).send(), "ids:required");
		assertProblem(put(SIGN_IN + "/order").webSession(web).json(new Body().with("ids", List.of("ghost"))).send(),
				409, "refused", "The list names a provider that doesn't exist.");
		assertProblem(put(SIGN_IN + "/order").webSession(web).json(new Body().with("ids", List.of("entra", "entra")))
				.send(), 409, "refused", "The list names a provider twice.");
		assertEquals(List.of("authentik", "entra"),
				ids(ok(get(SIGN_IN).webSession(web).send()).json().path("providers")));
		assertEquals(1, actions(SignInAdministrationKinds.OPTIONS).size());
	}

	// Who gets in

	@Test
	public void testNonAdministrator403() throws Exception {
		ok(put(PROVIDERS + "/entra").webSession(web).json(added(SECRET)).send());
		User jane = link("entra", "jane");
		jdbc().update("delete from hd_admin_event");
		MockHttpSession clerk = signInWeb(fx.user("clerk"));
		String token = signInAdmin();

		for (ApiCall call : everyRoute(jane.getId()))
			assertProblem(call.webSession(clerk).send(), 403, "admins-only", null);
		for (ApiCall call : everyRoute(jane.getId()))
			assertProblem(call.token(token).send(), 403, "web-session-only", null);
		assertEquals(List.of(), records());
		assertEquals(1, SignInProviders.get().all().size());
		assertEquals(1, ok(get(PROVIDERS + "/entra").webSession(web).send()).json().path("linked").asInt());
	}

	// Review Focus 3: the client secret is in no answer, problem, record or log line

	@Test
	public void testNoAnswerRecordOrLogHoldsASecret() throws Exception {
		List<String> secrets = List.of(SECRET, "Second-Secret-31dd", "Refused-Secret-0ee4", ROUTE_SECRET);
		List<ApiResponse> answers = new ArrayList<>();
		List<String> logged;
		try (LogCapture log = LogCapture.root()) {
			answers.add(put(PROVIDERS + "/entra").webSession(web).json(added(secrets.get(0))).send());
			answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(secrets.get(1)).with("label",
					"Sign In with Contoso")).send());
			// Refused, at each step of the order
			answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(secrets.get(2)).with("colour", "red"))
					.send());
			answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(secrets.get(2)).with("label", ""))
					.send());
			answers.add(put(PROVIDERS + "/done").webSession(web).json(added(secrets.get(2))).send());
			answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(secrets.get(2)).with("groupsClaim",
					"x".repeat(101))).send());
			User jane = link("entra", "jane");
			answers.add(put(PROVIDERS + "/entra").webSession(web).json(provider(secrets.get(2)).with("identityClaim",
					"sub")).send());
			// And every other route
			for (ApiCall call : everyRoute(jane.getId()))
				answers.add(call.webSession(web).send());
			logged = log.lines();
		}

		// Every route ran, the provider's remove last
		assertEquals(List.of(), SignInProviders.get().all());
		List<String> records = records();
		assertFalse(records.isEmpty());
		for (String secret : secrets) {
			for (ApiResponse answer : answers)
				assertNoSecret(answer.text(), secret);
			for (String line : logged)
				assertNoSecret(line, secret);
			for (String row : records)
				assertNoSecret(row, secret);
		}
	}

	// Helpers

	/** The record's target kinds of the Sign-In routes' rows */
	private static final class SignInAdministrationKinds {

		static final String PROVIDER = "sign-in-provider";

		static final String OPTIONS = "sign-in";
	}

	/** Every Sign-In route, and a person's Unlink, with a body each takes; the provider's remove last */
	private List<ApiCall> everyRoute(long userId) {
		return new ArrayList<>(List.of(get(SIGN_IN),
				put(SIGN_IN + "/options").json(options("Sign In", false, List.of("admin"))),
				put(SIGN_IN + "/order").json(new Body().with("ids", List.of("entra"))),
				post(PROVIDERS).json(new Body().with("id", "auth").with("preset", "authentik")),
				get(PROVIDERS + "/entra"), put(PROVIDERS + "/entra").json(provider(ROUTE_SECRET)),
				post(PROVIDERS + "/entra/check"), post(PROVIDERS + "/entra/enabled").json(new Body().with("enabled",
						false)), get(PROVIDERS + "/entra/linked"),
				post(USERS + "/" + userId + "/unlink"), post(PROVIDERS + "/entra/unlink-all"),
				delete(PROVIDERS + "/entra")));
	}

	/** A new provider's page as its first Save sends it, which adds the provider */
	private Body added(String secret) {
		return provider(secret).with("adding", true);
	}

	/** A provider's page as Save sends it, the Entra preset's, mapping g-lit to Litigation */
	private Body provider(String secret) {
		return new Body().with("preset", "entra").with("label", "Sign In with Microsoft").with("enabled", true)
				.with("issuer", ISSUER).with("clientId", "client-1").with("secret", secret)
				.with("identityClaim", "oid").with("usernameClaim", "preferred_username").with("emailClaim", "email")
				.with("groupsClaim", "groups").with("linkByEmail", true)
				.with("groups", List.of(new Body().with("value", "g-lit").with("groupId", litigation.getId())));
	}

	private static Body options(String passwordLabel, boolean adminAlert, List<?> recipients) {
		return new Body().with("passwordLabel", passwordLabel).with("adminAlert", adminAlert).with("recipients",
				recipients);
	}

	/** An account in Litigation, linked to the provider by its email at its first sign-in there */
	private User link(String providerId, String username) throws Exception {
		User user = fx.user(username, "Litigation");
		jdbc().update("update ld_user set ld_email = ? where ld_id = ?", username + "@firm.example", user.getId());
		UserDAO.get().evict(user.getId());
		SignInProvider p = SignInProviders.get().find(providerId).orElseThrow();
		SignInAccounts.get().decide(p, new IdClaims("https://issuer.example", "oid-" + username, username + ".doe",
				username + "@firm.example", null, null, null, List.of("g-lit"), false));
		return UserDAO.get().findById(user.getId(), true);
	}

	private static ApiResponse ok(ApiResponse response) {
		assertEquals(response.toString(), 200, response.status());
		return response;
	}

	private static List<String> usernames(JsonNode page) {
		List<String> usernames = new ArrayList<>();
		for (JsonNode row : page.path("items"))
			usernames.add(row.path("username").textValue());
		return usernames;
	}

	private static List<String> ids(JsonNode rows) {
		List<String> ids = new ArrayList<>();
		for (JsonNode row : rows)
			ids.add(row.path("id").textValue());
		return ids;
	}

	private static List<String> texts(JsonNode array) {
		List<String> texts = new ArrayList<>();
		for (JsonNode item : array)
			texts.add(item.textValue());
		return texts;
	}

	/** Asserts the text holds the secret neither as it is nor as JSON writes it */
	private static void assertNoSecret(String text, String secret) throws Exception {
		String json = ApiJson.mapper().writeValueAsString(secret);
		assertFalse(text, text.contains(secret) || text.contains(json.substring(1, json.length() - 1)));
	}
}
