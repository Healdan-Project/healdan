// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.PlatformTransactionManager;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.communication.EMail;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.PersonNames;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.signin.GroupMapping;
import com.logicaldoc.healdan.signin.IdClaims;
import com.logicaldoc.healdan.signin.Preset;
import com.logicaldoc.healdan.signin.ProviderClient;
import com.logicaldoc.healdan.signin.SecretBox;
import com.logicaldoc.healdan.signin.SignInAccounts;
import com.logicaldoc.healdan.signin.SignInAccounts.Allowed;
import com.logicaldoc.healdan.signin.SignInAdmin;
import com.logicaldoc.healdan.signin.SignInGroupDAO;
import com.logicaldoc.healdan.signin.SignInIdentityDAO;
import com.logicaldoc.healdan.signin.SignInProvider;
import com.logicaldoc.healdan.signin.SignInProviders;
import com.logicaldoc.healdan.signin.SignInTestHooks;
import com.logicaldoc.healdan.support.FakeProvider;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

/**
 * The Admin app's Sign-In service (Admin app Stage 2 spec sections 7.1, 7.2 and 8): every change goes through
 * {@code SignInProviders} and {@code SignInAdmin}, whose rules and messages it keeps, and writes one row of the
 * administration record; the client secret is in no answer and no record.
 */
public class SignInAdministrationTest extends AbstractHealdanTestCase {

	private static final String SECRET = "s3cret-Value-7f1c";

	private static final String NEW_SECRET = "an0ther-Secret-2b9e";

	private static final String ISSUER = "https://login.fake.example/v2.0";

	/** The test context's public address, server.url, which the sign-in pages use */
	private static final RedirectBase BASE = new RedirectBase("http://localhost:8080", true);

	/** LogicalDOC's placeholder for no public address */
	private static final String NO_ADDRESS = "http://server:port";

	/** CE's switch for sending email, in the default run level */
	private static final String SENDING = "aspect.sendingmessages.default";

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final HealdanFixtures fx = new HealdanFixtures();

	private final List<EMail> emails = new CopyOnWriteArrayList<>();

	private final Map<String, String> savedConfig = new HashMap<>();

	private Group litigation;

	private User admin;

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		for (String name : List.of("default.smtp.host", "default.smtp.sender", "smtp.nosend", SENDING, "server.url"))
			savedConfig.put(name, config().getProperty(name));
		config().setProperty("smtp.nosend", "true");
		SignInTestHooks.captureEmails(emails);
		try {
			litigation = fx.group("Litigation");
			admin = fx.admin();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	public void tearDown() throws IOException {
		SignInTestHooks.reset();
		for (Map.Entry<String, String> saved : savedConfig.entrySet())
			if (saved.getValue() == null)
				config().remove(saved.getKey());
			else
				config().setProperty(saved.getKey(), saved.getValue());
		// CE writes the file whenever admin is stored, as a sign-in can, so the next test would read these
		config().write();
		super.tearDown();
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}

	private static SignInAdministration service() {
		return Context.get(SignInAdministration.class);
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static HealdanSettings settings() {
		return HealdanSettings.get();
	}

	/** A draft as the provider's page sends it, from the Entra preset's claims */
	private static ProviderDraft draft(String label, String issuer, String secret, String identityClaim,
			List<GroupMapping> groups) {
		return new ProviderDraft(label, true, issuer, "client-1", secret, identityClaim, "preferred_username", "email",
				"groups", true, groups, Preset.ENTRA.key());
	}

	private ProviderDraft entra(String secret) {
		return draft("Sign In with Microsoft", ISSUER, secret, "oid", List.of(new GroupMapping("g-lit",
				litigation.getId())));
	}

	/** The administration record's rows, each as its area, action, target kind and name, and detail */
	private static List<String> events() {
		return jdbc().query(
				"select hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail from hd_admin_event"
						+ " order by hd_id",
				(rs, n) -> "%s %s %s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getString(5), rs.getString(6)));
	}

	private static int eventCount() {
		return jdbc().queryForObject("select count(*) from hd_admin_event", Integer.class);
	}

	private static void emailSetUp() {
		config().setProperty("default.smtp.host", "smtp.healdan.example");
		config().setProperty("default.smtp.sender", "office@healdan.example");
	}

	/** A local account with a password, in Litigation, and this email */
	private User local(String username, String email) throws Exception {
		User user = fx.user(username, "Litigation");
		jdbc().update("update ld_user set ld_email = ? where ld_id = ?", email, user.getId());
		UserDAO.get().evict(user.getId());
		return UserDAO.get().findById(user.getId(), true);
	}

	/** The account's first sign-in through the provider, which links it by its email */
	private static void link(String providerId, String identity, User user) throws Exception {
		SignInProvider p = SignInProviders.get().find(providerId).orElseThrow();
		Allowed allowed = (Allowed) SignInAccounts.get().decide(p, new IdClaims("https://issuer.example", identity,
				user.getUsername() + ".doe", user.getEmail(), null, null, null, List.of("g-lit"), false));
		assertTrue(allowed.linkedNow());
	}

	private static User reload(User user) throws Exception {
		UserDAO.get().evict(user.getId());
		return UserDAO.get().findById(user.getId(), true);
	}

	/** Neither the record's values nor its text hold the text */
	private static void assertNowhere(String text, Object value) {
		assertFalse(value.toString(), value.toString().contains(text));
		for (RecordComponent component : value.getClass().getRecordComponents()) {
			try {
				Object field = component.getAccessor().invoke(value);
				assertFalse(component.getName(), field != null && field.toString().contains(text));
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	@Test
	public void testTheBean() {
		assertNotNull(service());
	}

	@Test
	public void testCreateFromEachPreset() throws Exception {
		for (Preset preset : Preset.values()) {
			String id = "new-" + preset.key();
			ProviderDetail p = service().create(id, preset.key(), BASE, admin);
			assertEquals(id, p.id());
			assertEquals(preset.key(), p.preset());
			assertEquals(preset.label(), p.label());
			assertEquals(preset.identityClaim(), p.identityClaim());
			assertEquals(preset.usernameClaim(), p.usernameClaim());
			assertEquals(preset.emailClaim(), p.emailClaim());
			assertEquals(preset.groupsClaim(), p.groupsClaim());
			assertEquals(preset.linkByEmail(), p.linkByEmail());
			// Off until saved with what it needs
			assertFalse(p.enabled());
			assertFalse(p.hasSecret());
			assertNull(p.issuer());
			assertNull(p.clientId());
			assertEquals(List.of(), p.groups());
			assertEquals(0, p.linked());
			assertNull(p.checked());
			assertEquals("http://localhost:8080/api/signin/" + id + "/callback", p.redirect());
			assertFalse(p.redirectGuessed());
		}
		// Nothing is stored or recorded until the page is saved
		assertEquals(List.of(), service().providers());
		assertNull(service().provider("new-entra", BASE));
		assertEquals(0, eventCount());

		// A kind nobody knows is Other
		assertEquals(Preset.OTHER.key(), service().create("odd", "keycloak", BASE, admin).preset());
	}

	/**
	 * Whether the server takes a plain http:// issuer, as SignInProviders.httpAllowed() says, on every page: a new one,
	 * a stored one and a save's, so the page can say before Save what the save would refuse
	 */
	@Test
	public void testThePageSaysWhetherAPlainHttpIssuerIsTaken() throws Exception {
		SignInTestHooks.allowHttp(false);
		assertFalse(service().create("new-entra", Preset.ENTRA.key(), BASE, admin).httpAllowed());
		ProviderDetail saved = service().save("entra", entra(SECRET), false, BASE, admin);
		assertFalse(saved.httpAllowed());
		assertFalse(service().provider("entra", BASE).httpAllowed());

		// As the sign-in overlay's HEALDAN_SIGNIN_ALLOW_HTTP=true has it
		SignInTestHooks.allowHttp(true);
		assertTrue(service().create("new-entra", Preset.ENTRA.key(), BASE, admin).httpAllowed());
		assertTrue(service().provider("entra", BASE).httpAllowed());
		assertTrue(service().save("entra", entra(SECRET), false, BASE, admin).httpAllowed());
	}

	@Test
	public void testCreateRefusesAReservedOrTakenId() throws Exception {
		// password's own settings are there too: it's reserved all the same
		settings().set("signin.password.label", "Sign In with a Password");
		for (String reserved : List.of("done", "password", "recheck"))
			assertIdRefused(SignInAdministration.IdRefused.Reason.RESERVED,
					"The id '%s' is already used. Choose another.".formatted(reserved),
					() -> service().create(reserved, "entra", BASE, admin));

		service().save("entra", entra(SECRET), false, BASE, admin);
		assertIdRefused(SignInAdministration.IdRefused.Reason.TAKEN,
				"The id 'entra' is already used. Choose another.", () -> service().create("entra", "entra", BASE, admin));
		// Settings left under an id no provider has
		settings().set("signin.leftover.label", "Left Over");
		assertIdRefused(SignInAdministration.IdRefused.Reason.TAKEN,
				"The id 'leftover' is already used. Choose another.",
				() -> service().create("leftover", "entra", BASE, admin));
		for (String invalid : Arrays.asList("Not An Id", "", null, "a".repeat(33)))
			assertIdRefused(SignInAdministration.IdRefused.Reason.INVALID, "A provider's id can have only lower-case "
					+ "letters, digits and hyphens, and at most 32 characters.",
					() -> service().create(invalid, "entra", BASE, admin));

		// The first save of a new id refuses it the same way
		assertIdRefused(SignInAdministration.IdRefused.Reason.RESERVED,
				"The id 'done' is already used. Choose another.",
				() -> service().save("done", entra(SECRET), false, BASE, admin));
		assertIdRefused(SignInAdministration.IdRefused.Reason.TAKEN,
				"The id 'leftover' is already used. Choose another.",
				() -> service().save("leftover", entra(SECRET), false, BASE, admin));
		assertEquals(1, eventCount());
	}

	private static void assertIdRefused(SignInAdministration.IdRefused.Reason reason, String message,
			org.junit.function.ThrowingRunnable call) {
		SignInAdministration.IdRefused refused = assertThrows(SignInAdministration.IdRefused.class, call);
		assertEquals(reason, refused.reason());
		assertEquals(message, refused.getMessage());
	}

	@Test
	public void testSaveAddsTheProviderAndRecordsItWithoutTheSecret() throws Exception {
		ProviderDetail saved = service().save("entra", entra(SECRET), false, BASE, admin);

		assertEquals("entra", saved.id());
		assertEquals("entra", saved.preset());
		assertEquals("Sign In with Microsoft", saved.label());
		assertTrue(saved.enabled());
		assertEquals(ISSUER, saved.issuer());
		assertEquals("client-1", saved.clientId());
		assertTrue(saved.hasSecret());
		assertEquals(List.of(new ProviderDetail.MapRow("g-lit", litigation.getId(), "Litigation", false)),
				saved.groups());
		assertEquals(saved, service().provider("entra", BASE));
		assertEquals(SECRET, SignInProviders.get().secret("entra"));

		// Review Focus 3: the secret is in no answer and no record
		assertNowhere(SECRET, saved);
		assertNowhere(SECRET, service().provider("entra", BASE));
		assertTrue(service().providers().get(0).hasSecret());
		for (ProviderRow row : service().providers())
			assertNowhere(SECRET, row);
		List<String> events = events();
		assertEquals(1, events.size());
		assertTrue(events.get(0), events.get(0).startsWith("SIGN_IN sign-in-provider.added sign-in-provider null entra "));
		assertTrue(events.get(0), events.get(0).contains("\"clientSecret\":{\"secret\":true}"));
		assertTrue(events.get(0), events.get(0).contains("\"issuer\":{\"before\":null,\"after\":\"" + ISSUER + "\"}"));
		assertTrue(events.get(0), events.get(0).contains("\"groups\":{\"before\":null,\"after\":\"g-lit: Litigation\"}"));
		assertEquals(0, jdbc().queryForObject("select count(*) from hd_admin_event where hd_detail like ?",
				Integer.class, "%" + SECRET + "%").intValue());

		// A new secret is recorded as changed, never by its value
		service().save("entra", entra(NEW_SECRET), false, BASE, admin);
		assertEquals(NEW_SECRET, SignInProviders.get().secret("entra"));
		events = events();
		assertEquals(2, events.size());
		assertEquals("SIGN_IN sign-in-provider.changed sign-in-provider null entra {\"clientSecret\":{\"secret\":true}}",
				events.get(1));
		for (String secret : List.of(SECRET, NEW_SECRET))
			assertEquals(0, jdbc().queryForObject("select count(*) from hd_admin_event where hd_detail like ?",
					Integer.class, "%" + secret + "%").intValue());
	}

	@Test
	public void testSaveKeepsTheSecretWhenTheDraftHasNone() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);

		ProviderDetail saved = service().save("entra",
				draft("Sign In with Contoso", ISSUER, null, "oid", List.of(new GroupMapping("g-lit", litigation.getId()))),
				false, BASE, admin);

		assertEquals("Sign In with Contoso", saved.label());
		assertTrue(saved.hasSecret());
		assertEquals(SECRET, SignInProviders.get().secret("entra"));
		List<String> events = events();
		assertEquals(2, events.size());
		assertEquals("SIGN_IN sign-in-provider.changed sign-in-provider null entra "
				+ "{\"label\":{\"before\":\"Sign In with Microsoft\",\"after\":\"Sign In with Contoso\"}}", events.get(1));

		// A save that changes nothing isn't recorded
		service().save("entra",
				draft("Sign In with Contoso", ISSUER, null, "oid", List.of(new GroupMapping("g-lit", litigation.getId()))),
				false, BASE, admin);
		assertEquals(2, eventCount());
	}

	@Test
	public void testSaveRefusesAnEmptySecretWhenNoneIsStored() throws Exception {
		for (String secret : Arrays.asList(null, "", "  "))
			assertEquals("The client secret can't be empty.",
					assertThrows(HealdanRuleException.class, () -> service().save("entra", entra(secret), false, BASE, admin))
							.getMessage());

		assertEquals(List.of(), service().providers());
		assertEquals(List.of(), settings().names("signin.entra."));
		assertEquals(0, eventCount());
	}

	@Test
	public void testSaveRefusesAnIdentityClaimOrIssuerChangeWhileSomeoneIsLinked() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		link("entra", "oid-jane", local("jane", "jane@firm.example"));
		int before = eventCount();

		HealdanRuleException claim = assertThrows(SignInAdministration.ProviderLinked.class, () -> service().save(
				"entra", draft("Sign In with Microsoft", ISSUER, null, " sub ", List.of()), false, BASE, admin));
		assertEquals("The identity claim can't change while the provider entra has 1 account linked. Unlink its "
				+ "accounts first.", claim.getMessage());
		HealdanRuleException issuer = assertThrows(SignInAdministration.ProviderLinked.class, () -> service().save(
				"entra", draft("Sign In with Microsoft", "https://login.other.example/v2.0", null, "oid", List.of()),
				false, BASE, admin));
		assertEquals("The issuer address can't change while the provider entra has 1 account linked. Unlink its "
				+ "accounts first.", issuer.getMessage());
		// In SignInProviders' words, which it still refuses with behind this
		SignInProvider stored = SignInProviders.get().find("entra").orElseThrow();
		for (String[] change : List.of(new String[] { "sub", ISSUER },
				new String[] { "oid", "https://login.other.example/v2.0" }))
			assertEquals(change[0].equals("sub") ? claim.getMessage() : issuer.getMessage(),
					assertThrows(HealdanRuleException.class, () -> SignInProviders.get().save(new SignInProvider("entra",
							stored.preset(), stored.label(), true, change[1], stored.clientId(), false, change[0],
							stored.usernameClaim(), stored.emailClaim(), stored.groupsClaim(), stored.linkByEmail()),
							null)).getMessage());
		// A value's own rule comes first, as on the Sign-In tab: an identity claim people can change, or an issuer
		// that isn't https://, is refused as that, whoever is linked
		HealdanRuleException mutable = assertThrows(HealdanRuleException.class, () -> service().save("entra",
				draft("Sign In with Microsoft", ISSUER, null, "email", List.of()), false, BASE, admin));
		assertFalse(mutable instanceof SignInAdministration.ProviderLinked);
		assertTrue(mutable.getMessage(), mutable.getMessage().startsWith("The identity claim can't be email"));
		HealdanRuleException plain = assertThrows(HealdanRuleException.class, () -> service().save("entra",
				draft("Sign In with Microsoft", "ftp://login.other.example/", null, "oid", List.of()), false, BASE,
				admin));
		assertFalse(plain instanceof SignInAdministration.ProviderLinked);
		assertEquals("The issuer address must start with https://.", plain.getMessage());
		// A trailing slash put right, and the claim unchanged, aren't locked
		service().save("entra", draft("Sign In with Microsoft", ISSUER + "/", null, "oid",
				List.of(new GroupMapping("g-lit", litigation.getId()))), false, BASE, admin);
		service().save("entra", draft("Sign In with Microsoft", ISSUER, null, "oid",
				List.of(new GroupMapping("g-lit", litigation.getId()))), false, BASE, admin);
		before = eventCount();

		// Nothing changed, the group map included, and nothing was recorded
		assertEquals("oid", service().provider("entra", BASE).identityClaim());
		assertEquals(1, service().provider("entra", BASE).groups().size());
		assertEquals(before, eventCount());
	}

	@Test
	public void testSaveKeepsToThePagesIntent() throws Exception {
		service().save("entra", entra(SECRET), true, false, BASE, admin);
		int before = eventCount();

		// A new provider's page saved under an id a provider has meanwhile: refused as Add Provider refuses it, and
		// the provider that has it stays as it was
		assertIdRefused(SignInAdministration.IdRefused.Reason.TAKEN, "The id 'entra' is already used. Choose another.",
				() -> service().save("entra", draft("Someone Else", ISSUER, NEW_SECRET, "oid", List.of()), true, false,
						BASE, admin));
		assertEquals("Sign In with Microsoft", service().provider("entra", BASE).label());
		assertEquals(SECRET, SignInProviders.get().secret("entra"));
		assertEquals(before, eventCount());

		// A stored provider's page saved after the provider was removed: refused, not added again
		service().remove("entra", admin);
		assertEquals("That provider doesn't exist. Someone may have removed it meanwhile.",
				assertThrows(HealdanRuleException.class,
						() -> service().save("entra", entra(NEW_SECRET), false, false, BASE, admin)).getMessage());
		assertEquals(List.of(), service().providers());
		assertEquals(List.of(), settings().names("signin.entra."));
		assertEquals(before + 1, eventCount());
	}

	/**
	 * Turn On and Turn Off change enabled alone, from the provider as stored, so they can't undo another
	 * administrator's change made since the page was read, and keep the secret and the last Check
	 */
	@Test
	public void testSetEnabledChangesOnlyEnabled() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		// Another administrator's change since this page was read
		ProviderDraft other = new ProviderDraft("Sign In with Contoso", true, ISSUER, "client-1", null, "oid", "upn",
				"mail", "roles", false, List.of(), "entra");
		service().save("entra", other, false, BASE, admin);
		String checked = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
		settings().set("signin.entra.checked", checked);
		settings().set("signin.entra.checked.ok", "true");
		String sealed = settings().get(SignInProviders.secretKey("entra"));
		int before = eventCount();

		ProviderDetail off = service().setEnabled("entra", false, BASE, admin);

		assertFalse(off.enabled());
		assertEquals(off, service().provider("entra", BASE));
		assertEquals("Sign In with Contoso", off.label());
		assertEquals("upn", off.usernameClaim());
		assertEquals("mail", off.emailClaim());
		assertEquals("roles", off.groupsClaim());
		assertFalse(off.linkByEmail());
		assertEquals(List.of(), off.groups());
		assertTrue(off.hasSecret());
		assertEquals(sealed, settings().get(SignInProviders.secretKey("entra")));
		assertEquals(SECRET, SignInProviders.get().secret("entra"));
		// The last Check was of the same connection, so it stays
		assertEquals(checked, settings().get("signin.entra.checked"));
		assertEquals(Boolean.TRUE, off.checkedOk());
		assertNowhere(SECRET, off);
		List<String> events = events();
		assertEquals(before + 1, events.size());
		assertEquals("SIGN_IN sign-in-provider.changed sign-in-provider null entra "
				+ "{\"enabled\":{\"before\":\"true\",\"after\":\"false\"}}", events.get(events.size() - 1));

		// Off again changes nothing, and isn't recorded
		assertFalse(service().setEnabled("entra", false, BASE, admin).enabled());
		assertEquals(before + 1, eventCount());

		// And on again
		assertTrue(service().setEnabled("entra", true, BASE, admin).enabled());
		assertTrue(SignInProviders.get().find("entra").orElseThrow().enabled());
		events = events();
		assertEquals(before + 2, events.size());
		assertEquals("SIGN_IN sign-in-provider.changed sign-in-provider null entra "
				+ "{\"enabled\":{\"before\":\"false\",\"after\":\"true\"}}", events.get(events.size() - 1));
		assertEquals(checked, settings().get("signin.entra.checked"));
	}

	/**
	 * Turn On is refused as a save of the stored values would be, as Turn On through the page's Save is: here a plain
	 * http:// issuer kept from when the server took one. Turn Off always works (final review I3): the provider can be
	 * turned off, and not on again.
	 */
	@Test
	public void testSetEnabledIsRefusedAsASaveOfTheStoredValues() throws Exception {
		SignInTestHooks.allowHttp(true);
		service().save("entra", new ProviderDraft("Sign In", true, "http://login.fake.example/v2.0", "client-1",
				SECRET, "oid", "preferred_username", "email", "groups", true, List.of(), "entra"), false, BASE, admin);
		SignInTestHooks.allowHttp(false);
		String sealed = settings().get(SignInProviders.secretKey("entra"));
		int before = eventCount();

		ProviderDetail off = service().setEnabled("entra", false, BASE, admin);

		assertFalse(off.enabled());
		assertFalse(SignInProviders.get().find("entra").orElseThrow().enabled());
		assertEquals("http://login.fake.example/v2.0", off.issuer());
		assertEquals(sealed, settings().get(SignInProviders.secretKey("entra")));
		List<String> events = events();
		assertEquals(before + 1, events.size());
		assertEquals("SIGN_IN sign-in-provider.changed sign-in-provider null entra "
				+ "{\"enabled\":{\"before\":\"true\",\"after\":\"false\"}}", events.get(events.size() - 1));
		before = eventCount();

		assertEquals("The issuer address must start with https://.",
				assertThrows(HealdanRuleException.class, () -> service().setEnabled("entra", true, BASE, admin))
						.getMessage());

		assertFalse(SignInProviders.get().find("entra").orElseThrow().enabled());
		assertEquals(before, eventCount());
	}

	@Test
	public void testSetEnabledRefusesAProviderThatDoesntExist() {
		assertEquals("That provider doesn't exist. Someone may have removed it meanwhile.",
				assertThrows(HealdanRuleException.class, () -> service().setEnabled("entra", true, BASE, admin))
						.getMessage());
		assertEquals(List.of(), settings().names("signin.entra."));
		assertEquals(0, eventCount());
	}

	@Test
	public void testSaveWithTheKeyMissingAsksForANewKey() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		int before = eventCount();

		// The key file is gone while a stored value is sealed with it
		Path gone = folder.getRoot().toPath().resolve("gone.key");
		SecretBox box = new SecretBox(gone, () -> 1L);
		SignInProviders lost = new SignInProviders(settings(), box, SignInIdentityDAO.get(), SignInGroupDAO.get());
		SignInAdministration service = new SignInAdministration(lost, SignInAdmin.get(), ProviderClient.get(),
				SignInIdentityDAO.get(), AdminEvents.get(), settings(), Context.get(PlatformTransactionManager.class));

		ProviderDraft relabelled = draft("Relabelled", ISSUER, NEW_SECRET, "oid", List.of());
		SignInProviders.SecretKeyMissing refused = assertThrows(SignInProviders.SecretKeyMissing.class,
				() -> service.save("entra", relabelled, false, BASE, admin));
		assertEquals(1L, refused.sealed());
		assertFalse(Files.exists(gone));
		assertEquals("Sign In with Microsoft", service.provider("entra", BASE).label());
		assertEquals(before, eventCount());

		// With the administrator's word, a new key seals the new secret
		ProviderDetail saved = service.save("entra", relabelled, true, BASE, admin);
		assertTrue(Files.exists(gone));
		assertEquals("Relabelled", saved.label());
		assertTrue(saved.hasSecret());
		assertEquals(NEW_SECRET, lost.secret("entra"));
		assertEquals(before + 1, eventCount());
		assertEquals(0, jdbc().queryForObject("select count(*) from hd_admin_event where hd_detail like ?",
				Integer.class, "%" + NEW_SECRET + "%").intValue());
	}

	@Test
	public void testCheckStoresItsTimeAndOutcome() throws Exception {
		try (FakeProvider fake = FakeProvider.start()) {
			fake.asProvider("fake", Preset.ENTRA);
			SignInProviders.get().saveGroups("fake", List.of(new GroupMapping("g-lit", litigation.getId())));
			ProviderRow unchecked = service().providers().get(0);
			assertNull(unchecked.checked());
			assertNull(unchecked.checkedOk());

			Instant start = Instant.now().minusSeconds(1);
			CheckResult answered = service().check("fake", BASE, admin);
			assertTrue(answered.problems().toString(), answered.ok());
			assertEquals(List.of(), answered.problems());
			assertFalse(answered.checked().isBefore(start));

			assertEquals(answered.checked().toString(), settings().get("signin.fake.checked"));
			assertEquals("true", settings().get("signin.fake.checked.ok"));
			ProviderRow row = service().providers().get(0);
			assertEquals(answered.checked(), row.checked());
			assertEquals(Boolean.TRUE, row.checkedOk());
			assertEquals(answered.checked(), service().provider("fake", BASE).checked());
			assertEquals(Boolean.TRUE, service().provider("fake", BASE).checkedOk());
			List<String> events = events();
			assertEquals(1, events.size());
			assertEquals("SIGN_IN sign-in-provider.checked sign-in-provider null fake "
					+ "{\"passed\":{\"before\":null,\"after\":\"true\"}}", events.get(0));

			// A sign-in through the provider writes neither
			ProviderClient client = ProviderClient.get();
			SignInProvider p = SignInProviders.get().find("fake").orElseThrow();
			URI redirect = URI.create("http://localhost:8080/api/signin/fake/callback");
			ProviderClient.Start s = client.start(p, redirect, false);
			ProviderClient.Tokens tokens = client.exchange(p, redirect, fake.authorize(s.authorization()), s.verifier(),
					s.nonce());
			SignInAccounts.get().decide(p, tokens.claims());
			assertEquals(answered.checked().toString(), settings().get("signin.fake.checked"));
			assertEquals("true", settings().get("signin.fake.checked.ok"));
			assertEquals(1, eventCount());
		}

		// The provider no longer answers
		CheckResult failed = service().check("fake", BASE, admin);
		assertFalse(failed.ok());
		assertFalse(failed.problems().isEmpty());
		assertEquals(failed.checked().toString(), settings().get("signin.fake.checked"));
		assertEquals("false", settings().get("signin.fake.checked.ok"));
		assertEquals(Boolean.FALSE, service().providers().get(0).checkedOk());
		assertEquals("SIGN_IN sign-in-provider.checked sign-in-provider null fake "
				+ "{\"passed\":{\"before\":\"true\",\"after\":\"false\"}}", events().get(1));
	}

	/** A request to the address, as the Admin app's routes get one */
	private static MockHttpServletRequest request(String scheme, String host, int port) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/admin/sign-in");
		request.setScheme(scheme);
		request.setServerName(host);
		request.setServerPort(port);
		return request;
	}

	@Test
	public void testTheRedirectBaseIsTheSignInPages() {
		// The public address, whatever the request's
		assertEquals(BASE, RedirectBase.of(request("https", "office.firm.example", 8443)));

		// None set: a request over HTTPS is the address the sign-in pages use
		config().setProperty("server.url", NO_ADDRESS);
		assertEquals(new RedirectBase("https://office.firm.example:8443", true),
				RedirectBase.of(request("https", "office.firm.example", 8443)));
		// Plain HTTP from elsewhere isn't, and is only a guess
		assertEquals(new RedirectBase("http://office.firm.example:8080", false),
				RedirectBase.of(request("http", "office.firm.example", 8080)));
	}

	@Test
	public void testCheckWithNoPublicAddressSaysSo() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		config().setProperty("server.url", NO_ADDRESS);
		RedirectBase guess = RedirectBase.of(request("http", "office.firm.example", 8080));

		CheckResult check = service().check("entra", guess, admin);

		assertFalse(check.ok());
		assertEquals(SignInAdministration.NO_PUBLIC_ADDRESS, check.problems().get(0));
		assertEquals("false", settings().get("signin.entra.checked.ok"));
		// The page says its redirect address is a guess, from the address it was asked for
		ProviderDetail page = service().provider("entra", guess);
		assertEquals("http://office.firm.example:8080/api/signin/entra/callback", page.redirect());
		assertTrue(page.redirectGuessed());
	}

	@Test
	public void testCheckOverAnHttpsRequestWithNoPublicAddressTestsTheSecret() throws Exception {
		config().setProperty("server.url", NO_ADDRESS);
		try (FakeProvider fake = FakeProvider.start()) {
			fake.asProvider("fake", Preset.ENTRA);
			RedirectBase https = RedirectBase.of(request("https", "office.firm.example", 8443));
			assertTrue(https.usable());

			CheckResult check = service().check("fake", https, admin);

			// As the Sign-In tab's Check: the sign-in pages would use this address, so the secret is tested, and passes
			assertTrue(check.problems().toString(), check.ok());
			assertEquals("client_secret_basic", fake.lastClientAuthentication());
			assertEquals("true", settings().get("signin.fake.checked.ok"));
			ProviderDetail page = service().provider("fake", https);
			assertEquals("https://office.firm.example:8443/api/signin/fake/callback", page.redirect());
			assertFalse(page.redirectGuessed());
		}
	}

	@Test
	public void testASaveOfTheIssuerClientIdOrSecretForgetsTheLastCheck() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		List<GroupMapping> map = List.of(new GroupMapping("g-lit", litigation.getId()));
		String checked = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();

		// The label, the claims, link-by-email, on or off and the map leave it
		settings().set("signin.entra.checked", checked);
		settings().set("signin.entra.checked.ok", "true");
		service().save("entra", new ProviderDraft("Sign In with Contoso", false, ISSUER, "client-1", null, "oid",
				"upn", "mail", "roles", false, List.of(), "entra"), false, BASE, admin);
		assertEquals(checked, settings().get("signin.entra.checked"));
		assertEquals("true", settings().get("signin.entra.checked.ok"));
		assertEquals(Boolean.TRUE, service().providers().get(0).checkedOk());

		// Each of the issuer, the client id and the secret forgets it
		for (ProviderDraft changed : List.of(draft("Sign In", "https://login.other.example/v2.0", null, "oid", map),
				new ProviderDraft("Sign In", true, "https://login.other.example/v2.0", "client-2", null, "oid",
						"preferred_username", "email", "groups", true, map, "entra"),
				new ProviderDraft("Sign In", true, "https://login.other.example/v2.0", "client-2", NEW_SECRET, "oid",
						"preferred_username", "email", "groups", true, map, "entra"))) {
			settings().set("signin.entra.checked", checked);
			settings().set("signin.entra.checked.ok", "true");

			service().save("entra", changed, false, BASE, admin);

			assertNull(changed.toString(), settings().get("signin.entra.checked"));
			assertNull(changed.toString(), settings().get("signin.entra.checked.ok"));
			ProviderRow row = service().providers().get(0);
			assertNull(row.checked());
			assertNull(row.checkedOk());
		}
	}

	/** A save of the issuer, the client id or the secret while Check waits for the provider: its answer isn't kept */
	@Test
	public void testCheckKeepsNothingForValuesASaveReplacedMeanwhile() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		List<GroupMapping> map = List.of(new GroupMapping("g-lit", litigation.getId()));
		List<ProviderDraft> saves = List.of(draft("Sign In", "https://login.other.example/v2.0", null, "oid", map),
				new ProviderDraft("Sign In", true, "https://login.other.example/v2.0", "client-2", null, "oid",
						"preferred_username", "email", "groups", true, map, "entra"),
				new ProviderDraft("Sign In", true, "https://login.other.example/v2.0", "client-2", NEW_SECRET, "oid",
						"preferred_username", "email", "groups", true, map, "entra"));
		for (ProviderDraft meanwhile : saves) {
			ProviderClient answering = new ProviderClient(SignInProviders.get()) {
				@Override
				public Check check(SignInProvider p, URI redirect, boolean publicRedirect) {
					try {
						service().save("entra", meanwhile, false, BASE, admin);
					} catch (PersistenceException e) {
						throw new IllegalStateException(e);
					}
					return new Check(true, List.of(), redirect);
				}
			};
			SignInAdministration service = new SignInAdministration(SignInProviders.get(), SignInAdmin.get(),
					answering, SignInIdentityDAO.get(), AdminEvents.get(), settings(),
					Context.get(PlatformTransactionManager.class));
			int before = eventCount();

			CheckResult answered = service.check("entra", BASE, admin);

			// Answered, but kept nowhere and not recorded: the list shows no outcome for the values now stored
			assertTrue(answered.ok());
			assertNull(meanwhile.toString(), settings().get("signin.entra.checked"));
			assertNull(meanwhile.toString(), settings().get("signin.entra.checked.ok"));
			assertNull(service().providers().get(0).checkedOk());
			assertEquals(List.of(), jdbc().queryForList(
					"select hd_action from hd_admin_event where hd_action = 'sign-in-provider.checked'", String.class));
			assertTrue(eventCount() > before);
		}
	}

	@Test
	public void testCheckRefusesAProviderThatDoesntExist() {
		assertEquals("That provider doesn't exist.",
				assertThrows(HealdanRuleException.class, () -> service().check("ghost", BASE, admin)).getMessage());
		assertEquals(List.of(), settings().names("signin.ghost."));
		assertEquals(0, eventCount());
	}

	/** The stored provider's page sent back as it is but for its label and group map, with no secret typed */
	private static ProviderDraft resent(ProviderDetail page, String label, List<GroupMapping> groups) {
		return new ProviderDraft(label, page.enabled(), page.issuer(), page.clientId(), null, page.identityClaim(),
				page.usernameClaim(), page.emailClaim(), page.groupsClaim(), page.linkByEmail(), groups, page.preset());
	}

	/** Each save and remove makes the next sign-in fetch the discovery document again, for the provider as it now is */
	@Test
	public void testSavesForgetTheDiscoveryDocument() throws Exception {
		try (FakeProvider fake = FakeProvider.start()) {
			SignInProvider p = fake.asProvider("fake");
			URI redirect = SignInProviders.callback(BASE.base(), "fake");
			ProviderClient.get().start(p, redirect, false);
			ProviderClient.get().start(p, redirect, false);
			assertEquals(1, fake.discoveryRequests());

			ProviderDetail page = service().provider("fake", BASE);
			service().save("fake", resent(page, "Sign In with Fake", List.of()), false, BASE, admin);
			ProviderClient.get().start(SignInProviders.get().find("fake").orElseThrow(), redirect, false);
			assertEquals(2, fake.discoveryRequests());

			// Only the group map changing
			service().save("fake", resent(page, "Sign In with Fake", List.of(new GroupMapping("Staff",
					litigation.getId()))), false, BASE, admin);
			ProviderClient.get().start(p, redirect, false);
			assertEquals(3, fake.discoveryRequests());

			service().remove("fake", admin);
			ProviderClient.get().start(p, redirect, false);
			assertEquals(4, fake.discoveryRequests());
		}
	}

	@Test
	public void testRemoveIsRefusedWithSomeoneLinked() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		settings().set("signin.entra.checked", Instant.now().toString());
		settings().set("signin.entra.checked.ok", "true");
		User jane = local("jane", "jane@firm.example");
		link("entra", "oid-jane", jane);
		int before = eventCount();

		assertEquals("The provider entra still has 1 account linked. Unlink its accounts first.",
				assertThrows(SignInAdministration.ProviderLinked.class, () -> service().remove("entra", admin))
						.getMessage());
		assertNotNull(service().provider("entra", BASE));
		assertEquals(before, eventCount());

		service().unlink(jane.getId(), admin);
		before = eventCount();
		service().remove("entra", admin);

		assertNull(service().provider("entra", BASE));
		assertEquals(List.of(), service().providers());
		// The last Check goes with it
		assertNull(settings().get("signin.entra.checked"));
		assertNull(settings().get("signin.entra.checked.ok"));
		List<String> events = events();
		assertEquals(before + 1, events.size());
		assertEquals("SIGN_IN sign-in-provider.removed sign-in-provider null entra null", events.get(before));

		HealdanRuleException gone = assertThrows(HealdanRuleException.class, () -> service().remove("entra", admin));
		assertEquals("That provider doesn't exist.", gone.getMessage());
		assertFalse(gone instanceof SignInAdministration.ProviderLinked);
	}

	@Test
	public void testReorder() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		service().save("authentik", draft("Sign In with Authentik", "https://auth.firm.example/application/o/h/", SECRET,
				"sub", List.of()), false, BASE, admin);
		assertEquals(List.of("entra", "authentik"), service().providers().stream().map(ProviderRow::id).toList());
		int before = eventCount();

		assertEquals("The list names a provider that doesn't exist.", assertThrows(HealdanRuleException.class,
				() -> service().reorder(List.of("authentik", "ghost"), admin)).getMessage());
		assertEquals("The list names a provider twice.", assertThrows(HealdanRuleException.class,
				() -> service().reorder(List.of("authentik", "authentik"), admin)).getMessage());
		assertEquals(before, eventCount());

		service().reorder(List.of("authentik", "entra"), admin);
		assertEquals(List.of("authentik", "entra"), service().providers().stream().map(ProviderRow::id).toList());
		List<String> events = events();
		assertEquals(before + 1, events.size());
		assertEquals("SIGN_IN sign-in.order-changed sign-in null null "
				+ "{\"order\":{\"before\":\"entra, authentik\",\"after\":\"authentik, entra\"}}", events.get(before));

		// The same order again changes nothing
		service().reorder(List.of("authentik", "entra"), admin);
		assertEquals(before + 1, eventCount());
	}

	@Test
	public void testUnlinkGivesATemporaryPasswordOnlyWhenItWasntEmailed() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		User jane = local("jane", "jane@firm.example");
		link("entra", "oid-jane", jane);
		User bob = local("bob", "bob@firm.example");
		link("entra", "oid-bob", bob);
		int before = eventCount();

		// Outgoing email isn't set up: the password is shown
		UnlinkResult shown = service().unlink(jane.getId(), admin);
		assertEquals(jane.getId(), shown.userId());
		assertEquals("jane", shown.username());
		assertEquals(PersonNames.of(reload(jane)), shown.name());
		assertNotNull(shown.temporaryPassword());
		assertFalse(shown.toString(), shown.toString().contains(shown.temporaryPassword()));
		assertEquals(List.of(), emails);

		// It is: the password is emailed, and not shown
		emailSetUp();
		UnlinkResult emailed = service().unlink(bob.getId(), admin);
		assertEquals("bob", emailed.username());
		assertNull(emailed.temporaryPassword());
		assertEquals(1, emails.size());

		List<String> events = events();
		assertEquals(before + 2, events.size());
		// Aimed at the provider by its id, and at the person by their user id, as their Activity tab finds it
		assertEquals("SIGN_IN sign-in-provider.account-unlinked sign-in-provider " + jane.getId() + " entra "
				+ "{\"account\":{\"before\":\"" + PersonNames.recorded(reload(jane)) + "\",\"after\":null}}",
				events.get(before));
		assertEquals("SIGN_IN sign-in-provider.account-unlinked sign-in-provider " + bob.getId() + " entra "
				+ "{\"account\":{\"before\":\"" + PersonNames.recorded(reload(bob)) + "\",\"after\":null}}",
				events.get(before + 1));
		assertEquals(0, jdbc().queryForObject("select count(*) from hd_admin_event where hd_detail like ?",
				Integer.class, "%" + shown.temporaryPassword() + "%").intValue());

		// Someone not linked is refused, with SignInAdmin's message
		assertEquals("That account isn't linked to a sign-in provider.",
				assertThrows(SignInAdministration.NotLinked.class, () -> service().unlink(jane.getId(), admin))
						.getMessage());
		User never = local("never", "never@firm.example");
		assertEquals("That account isn't linked to a sign-in provider.",
				assertThrows(SignInAdministration.NotLinked.class, () -> service().unlink(never.getId(), admin))
						.getMessage());
		// No such account: SignInAdmin's refusal as it is
		assertFalse(assertThrows(HealdanRuleException.class,
				() -> service().unlink(999_999L, admin)) instanceof SignInAdministration.NotLinked);
		assertEquals(before + 2, eventCount());
	}

	@Test
	public void testUnlinkEveryoneGivesOneResultAPerson() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		service().save("other", draft("Sign In", "https://login.other.example/v2.0", SECRET, "oid",
				List.of(new GroupMapping("g-lit", litigation.getId()))), false, BASE, admin);
		User jane = local("jane", "jane@firm.example");
		link("entra", "oid-jane", jane);
		User bob = local("bob", "bob@firm.example");
		link("entra", "oid-bob", bob);
		User carol = local("carol", "carol@firm.example");
		link("other", "oid-carol", carol);
		int before = eventCount();

		List<UnlinkResult> results = service().unlinkEveryone("entra", admin);

		assertEquals(Set.of("jane", "bob"), results.stream().map(UnlinkResult::username).collect(Collectors.toSet()));
		for (UnlinkResult result : results)
			assertNotNull(result.temporaryPassword());
		assertEquals(0, SignInIdentityDAO.get().countLinked("entra"));
		assertEquals(1, SignInIdentityDAO.get().countLinked("other"));
		assertEquals(before + 2, eventCount());
		assertEquals(Set.of(jane.getId(), bob.getId()), Set.copyOf(jdbc().queryForList(
				"select hd_targetid from hd_admin_event where hd_action = 'sign-in-provider.account-unlinked'",
				Long.class)));
		assertEquals(0, service().providers().get(0).linked());

		// Nobody left: no result, no record
		assertEquals(List.of(), service().unlinkEveryone("entra", admin));
		assertEquals(before + 2, eventCount());
	}

	@Test
	public void testLinkedPagesAndFilters() throws Exception {
		service().save("entra", entra(SECRET), false, BASE, admin);
		for (String name : List.of("jane", "bob", "carol"))
			link("entra", "oid-" + name, local(name, name + "@firm.example"));

		Page<LinkedRow> all = service().linked("entra", null, 0, 2);
		assertEquals(3, all.total());
		assertEquals(List.of("bob", "carol"), all.items().stream().map(LinkedRow::username).toList());
		assertEquals(List.of("jane"),
				service().linked("entra", null, 2, 2).items().stream().map(LinkedRow::username).toList());
		LinkedRow jane = service().linked("entra", " JAN ", 0, 10).items().get(0);
		assertEquals("jane", jane.username());
		assertEquals("email", jane.how());
		assertNotNull(jane.linked());
		assertNotNull(jane.lastSignIn());
		assertEquals(1, service().linked("entra", "jan", 0, 10).total());
		// By the name too, as CE's full name gives it, and what's typed taken as it is
		assertEquals("jane jane", jane.name());
		assertEquals(List.of("jane"),
				service().linked("entra", "NE JA", 0, 10).items().stream().map(LinkedRow::username).toList());
		assertEquals(0, service().linked("entra", "%", 0, 10).total());
		assertEquals(0, service().linked("entra", "nobody", 0, 10).total());
		assertEquals(0, service().linked("ghost", null, 0, 10).total());
		assertEquals(3, service().providers().get(0).linked());
		assertEquals(3, service().provider("entra", BASE).linked());
	}

	@Test
	public void testTheGroupMap() throws Exception {
		User author = fx.user("author");
		Group own = author.getUserGroup();
		Group archive = fx.group("Archive");
		service().save("entra", entra(SECRET), false, BASE, admin);
		int before = eventCount();

		// A person's own group, or a group that doesn't exist, is refused, and nothing changes
		assertEquals("The group with id %d is a person's own group, which can't be mapped.".formatted(own.getId()),
				assertThrows(HealdanRuleException.class, () -> service().save("entra",
						draft("Sign In with Microsoft", ISSUER, null, "oid", List.of(new GroupMapping("a", own.getId()))),
						false, BASE, admin)).getMessage());
		assertEquals("There is no Healdan group with id 999999.", assertThrows(HealdanRuleException.class,
				() -> service().save("entra",
						draft("Sign In with Microsoft", ISSUER, null, "oid", List.of(new GroupMapping("a", 999999L))),
						false, BASE, admin))
				.getMessage());
		assertEquals(1, service().provider("entra", BASE).groups().size());
		assertEquals(before, eventCount());

		List<GroupMapping> both = List.of(new GroupMapping("g-lit", litigation.getId()),
				new GroupMapping("g-old", archive.getId()));
		service().save("entra", draft("Sign In with Microsoft", ISSUER, null, "oid", both), false, BASE, admin);
		assertEquals("SIGN_IN sign-in-provider.changed sign-in-provider null entra {\"groups\":{\"before\":\"g-lit: "
				+ "Litigation\",\"after\":\"g-lit: Litigation; g-old: Archive\"}}", events().get(before));

		// The Healdan group is deleted: the page shows its row so, and the next save drops it
		GroupDAO.get().delete(archive.getId(), 1);
		List<ProviderDetail.MapRow> rows = service().provider("entra", BASE).groups();
		assertEquals(List.of(new ProviderDetail.MapRow("g-lit", litigation.getId(), "Litigation", false),
				new ProviderDetail.MapRow("g-old", archive.getId(), "Archive", true)), rows);

		service().save("entra", draft("Sign In with Microsoft", ISSUER, null, "oid", both), false, BASE, admin);
		assertEquals(List.of(new GroupMapping("g-lit", litigation.getId())), SignInProviders.get().groups("entra"));
		assertEquals("SIGN_IN sign-in-provider.changed sign-in-provider null entra {\"groups\":{\"before\":\"g-lit: "
				+ "Litigation; g-old: Archive\",\"after\":\"g-lit: Litigation\"}}", events().get(before + 1));

		// A new row naming the deleted group is refused, as one naming no group is
		assertThrows(HealdanRuleException.class, () -> service().save("entra",
				draft("Sign In with Microsoft", ISSUER, null, "oid", both), false, BASE, admin));

		// An empty row is left out, as the Sign-In tab leaves it out
		int saved = eventCount();
		service().save("entra", draft("Sign In with Microsoft", ISSUER, null, "oid",
				Arrays.asList(new GroupMapping("g-lit", litigation.getId()), null)), false, BASE, admin);
		assertEquals(List.of(new GroupMapping("g-lit", litigation.getId())), SignInProviders.get().groups("entra"));
		assertEquals(saved, eventCount());
	}

	@Test
	public void testOptions() throws Exception {
		SignInOptions defaults = service().options();
		assertEquals(SignInProviders.DEFAULT_PASSWORD_LABEL, defaults.passwordLabel());
		assertFalse(defaults.adminAlert());
		assertEquals(List.of("admin"), defaults.recipients());
		User jane = local("jane", "jane@firm.example");

		service().saveOptions(new SignInOptions("Sign In with Your Firm Password", true, List.of("admin", " jane ")),
				admin);

		assertEquals(new SignInOptions("Sign In with Your Firm Password", true, List.of("admin", "jane")),
				service().options());
		List<String> events = events();
		assertEquals(1, events.size());
		assertEquals("SIGN_IN sign-in.options-changed sign-in null null {\"adminAlert\":{\"before\":\"false\",\"after\":"
				+ "\"true\"},\"passwordLabel\":{\"before\":\"Sign In with a Password\",\"after\":\"Sign In with Your "
				+ "Firm Password\"},\"recipients\":{\"before\":\"admin\",\"after\":\"admin, jane\"}}", events.get(0));

		// The same again changes nothing
		service().saveOptions(new SignInOptions("Sign In with Your Firm Password", true, List.of("admin", "jane")),
				admin);
		assertEquals(1, eventCount());

		// SignInProviders' refusals, and text Healdan can't keep
		assertEquals("'nobody' isn't a user, so it can't get the alert.", assertThrows(HealdanRuleException.class,
				() -> service().saveOptions(new SignInOptions("Sign In", true, List.of("nobody")), admin))
				.getMessage());
		assertEquals("Name at least one recipient for the alert.", assertThrows(HealdanRuleException.class,
				() -> service().saveOptions(new SignInOptions("Sign In", true, List.of()), admin)).getMessage());
		assertTrue(assertThrows(HealdanRuleException.class,
				() -> service().saveOptions(new SignInOptions("Sign In", true, List.of("ja\u0000ne")), admin))
				.getMessage().endsWith("characters Healdan can't keep."));
		assertEquals(1, eventCount());
		assertEquals(jane.getUsername(), service().options().recipients().get(1));
	}
}
