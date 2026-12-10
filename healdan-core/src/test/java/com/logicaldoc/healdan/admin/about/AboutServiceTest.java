// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.about;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.branding.HealdanSystemInfo;
import com.logicaldoc.healdan.signin.SignInProvider;
import com.logicaldoc.healdan.signin.Preset;
import com.logicaldoc.healdan.signin.SignInProviders;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; About (Admin app Stage 2 spec section 7.9): Healdan, this server, its parts and its environment, and
 * the report made from them. Review Focus 3: no secret the server holds is in either, whether a name gives it as one,
 * it stands inside another value, or it's only known as a secret elsewhere: a planted variable and property, the
 * database's password, the mail server's password and a sign-in provider's client secret, each planted under names
 * that don't look secret too.
 */
public class AboutServiceTest extends AbstractHealdanTestCase {

	private static final String SMTP_PASSWORD = "Smtp-Pw-71c2-Planted";

	private static final String CLIENT_SECRET = "Cs.9wPz-Planted-4kQ";

	private static final String PROPERTY_SECRET = "Prop-Pw-3e8a";

	private static final List<String> PROPERTIES = List.of("healdan.test.password", "healdan.test.note",
			"healdan.test.options");

	private final Map<String, String> savedConfig = new HashMap<>();

	@After
	public void putBack() throws IOException {
		AboutTestHooks.reset();
		for (String property : PROPERTIES)
			System.clearProperty(property);
		for (Map.Entry<String, String> saved : savedConfig.entrySet())
			if (saved.getValue() == null)
				config().remove(saved.getKey());
			else
				config().setProperty(saved.getKey(), saved.getValue());
	}

	@Test
	public void testHealdanAndThisServer() {
		AboutInfo about = AboutService.get().read();

		assertEquals("LogicalDOC Community Edition", about.basedOn());
		assertEquals(config().getProperty("product.release"), about.version());
		assertNull(about.build());
		assertEquals("LGPL-3.0-only", about.licence().id());
		assertEquals(HealdanSystemInfo.HELP, about.docs());
		assertEquals("PostgreSQL", about.database().product());
		assertTrue(about.database().version(), about.database().version().matches("1[89]\\.\\d+"));
		assertEquals(Runtime.version().toString(), about.java().version());
		assertTrue(about.memory().maxBytes() > 0);
		assertTrue(about.memory().usedBytes() <= about.memory().totalBytes());
		assertTrue(about.system().processors() > 0);
		assertEquals(System.getProperty("os.name"), about.system().name());
		assertEquals(ZoneId.systemDefault().getId(), about.timeZone());
	}

	/**
	 * The build is the commit the image was made from, which its build passes as {@code HEALDAN_REVISION}; a local
	 * build's {@code unknown}, and a blank one, are none. The commit isn't a secret: the Environment tab and the report
	 * show it whole.
	 */
	@Test
	public void testTheBuildIsTheImagesRevision() {
		String commit = "56893ec7e0a1b2c3d4e5f60718293a4b5c6d7e8f";
		AboutTestHooks.plantEnvironment(Map.of(AboutService.REVISION, commit));
		AboutInfo about = AboutService.get().read();

		assertEquals(commit, about.build());
		assertEquals(commit, value(about.environment(), "system", AboutService.REVISION));
		assertTrue(AboutService.report(about, Instant.now()).contains("Build: " + commit + "\n"));

		AboutTestHooks.plantEnvironment(Map.of(AboutService.REVISION, " " + commit + " "));
		assertEquals(commit, AboutService.get().read().build());

		for (String none : List.of("unknown", "UNKNOWN", "", "   ")) {
			AboutTestHooks.plantEnvironment(Map.of(AboutService.REVISION, none));
			about = AboutService.get().read();
			assertNull("'" + none + "'", about.build());
			assertFalse(AboutService.report(about, Instant.now()).contains("Build:"));
		}
	}

	@Test
	public void testThePublicAddress() {
		saveConfig("server.url", "https://dms.firm.example/");
		assertEquals("https://dms.firm.example", AboutService.get().read().publicAddress());

		// LogicalDOC's placeholder is no address
		config().setProperty("server.url", "http://server:port");
		assertNull(AboutService.get().read().publicAddress());
	}

	@Test
	public void testThePartsHaveTheRootVersion() throws IOException {
		List<PartRow> parts = AboutService.get().read().parts();

		assertTrue(parts.toString(), parts.contains(new PartRow("healdan-core", AboutTestHooks.rootVersion())));
		assertTrue(parts.toString(), parts.stream().anyMatch(p -> p.id().equals("logicaldoc-core")));
		List<String> ids = parts.stream().map(PartRow::id).toList();
		assertEquals(ids.stream().sorted().toList(), ids);
	}

	@Test
	public void testTheEnvironmentHasEachScope() {
		AboutTestHooks.plantEnvironment(Map.of("HEALDAN_PLAIN", "visible-value", "PWD", "/opt/logicaldoc"));

		List<EnvironmentRow> rows = AboutService.get().read().environment();

		assertEquals("visible-value", value(rows, "system", "HEALDAN_PLAIN"));
		// The shell's folder, which holds pwd in its name, isn't a secret
		assertEquals("/opt/logicaldoc", value(rows, "system", "PWD"));
		assertEquals(System.getProperty("java.version"), value(rows, "java", "java.version"));
		assertEquals("PostgreSQL", value(rows, "database", "db.product.name"));
		// By scope, then by name
		List<String> scopes = rows.stream().map(EnvironmentRow::scope).distinct().toList();
		assertEquals(List.of("system", "java", "database"), scopes);
	}

	/**
	 * Review Focus 3: each secret planted is in neither the page nor the report, under a name that says it's a secret
	 * or not, inside an option, an address or a JSON member, and each kind of secret the server holds: the database's
	 * password, the mail server's password and a provider's client secret
	 */
	@Test
	public void testNoSecretInThePageOrTheReport() throws Exception {
		String jdbcPassword = config().getProperty("jdbc.password");
		assertTrue("The test database's password is long enough to look for", jdbcPassword.length() >= 6);
		saveConfig("default.smtp.password", SMTP_PASSWORD);
		provider("entra", CLIENT_SECRET);

		Map<String, String> planted = new HashMap<>();
		planted.put("HEALDAN_TEST_SECRET", "hunter2");
		planted.put("AWS_SECRET_ACCESS_KEY", "aws-secret-abc123");
		planted.put("MYSQL_PWD", "mysql-pwd-xyz");
		planted.put("JAVA_OPTS", "-Xmx1g -Dapp.credential=opt-cred-77 -Dhttps.proxyPassword='proxy pw 1'");
		planted.put("HTTPS_PROXY", "http://bob:proxy-url-pw@proxy.example:3128");
		planted.put("JDBC_URL", "jdbc:postgresql://db:5432/healdan?user=app&password=query-pw-55&ssl=true");
		planted.put("APP_JSON", "{\"name\":\"x\",\"apiToken\":\"json-token-66\"}");
		planted.put("CURL_HEADER", "Authorization: Bearer bearer-token-12345");
		// Each known secret again, under names that don't look secret
		planted.put("NOTE_ONE", "the database's is " + jdbcPassword);
		planted.put("NOTE_TWO", "say hunter2 and " + PROPERTY_SECRET);
		planted.put("NOTE_THREE", "provider:" + CLIENT_SECRET + ";");
		AboutTestHooks.plantEnvironment(planted);
		System.setProperty("healdan.test.password", PROPERTY_SECRET);
		System.setProperty("healdan.test.note", "mail " + SMTP_PASSWORD);
		System.setProperty("healdan.test.options", "-Dx=1 -Dsmtp.password=" + SMTP_PASSWORD);

		AboutInfo about = AboutService.get().read();
		String page = new ObjectMapper().writeValueAsString(about);
		String report = AboutService.report(about, Instant.parse("2026-12-09T10:00:00Z"));

		List<String> secrets = List.of("hunter2", "aws-secret-abc123", "mysql-pwd-xyz", "opt-cred-77", "proxy pw 1",
				"proxy-url-pw", "query-pw-55", "json-token-66", "bearer-token-12345", jdbcPassword, SMTP_PASSWORD,
				CLIENT_SECRET, PROPERTY_SECRET);
		for (String secret : secrets) {
			assertFalse(secret + " is on the page", page.contains(secret));
			assertFalse(secret + " is in the report", report.contains(secret));
		}

		// What isn't secret still shows, and a secret's row says it's set
		List<EnvironmentRow> rows = about.environment();
		assertEquals(EnvironmentMask.MASK, value(rows, "system", "HEALDAN_TEST_SECRET"));
		assertEquals(EnvironmentMask.MASK, value(rows, "java", "healdan.test.password"));
		assertTrue(value(rows, "system", "JAVA_OPTS").startsWith("-Xmx1g -Dapp.credential=********"));
		assertEquals("http://proxy.example:3128", value(rows, "system", "HTTPS_PROXY"));
		assertEquals("jdbc:postgresql://db:5432/healdan?user=app&password=********&ssl=true",
				value(rows, "system", "JDBC_URL"));
		assertEquals("say ******** and ********", value(rows, "system", "NOTE_TWO"));
		assertEquals("provider:********;", value(rows, "system", "NOTE_THREE"));
		assertTrue(report, report.contains("system HEALDAN_TEST_SECRET=********"));
	}

	@Test
	public void testTheReport() {
		// A right-to-left override and a line separator, which would reorder or break what follows
		String hidden = "a" + (char) 0x202E + "b" + (char) 0x2028 + "c";
		AboutTestHooks.plantEnvironment(Map.of("HEALDAN_TWO_LINES", "one\ntwo", "HEALDAN_HIDDEN", hidden));
		AboutInfo about = AboutService.get().read();
		// The page shows them written out too
		assertEquals("a\\u202eb\\u2028c", value(about.environment(), "system", "HEALDAN_HIDDEN"));

		String report = AboutService.report(about, Instant.parse("2026-12-09T10:00:00Z"));

		assertTrue(report, report.startsWith("Healdan\nVersion: " + about.version() + "\n"));
		assertFalse("No build row without a build", report.contains("Build:"));
		assertTrue(report.contains("Based on: LogicalDOC Community Edition\n"));
		assertTrue(report.contains("\nThis Server\n"));
		assertTrue(report.contains("Time zone: " + about.timeZone() + "\n"));
		assertTrue(report.contains("\nhealdan-core " + version(about, "healdan-core") + "\n"));
		// A row is one line, whatever its value holds
		assertTrue(report.contains("\nsystem HEALDAN_TWO_LINES=one\\ntwo\n"));
		assertTrue(report, report.contains("\nsystem HEALDAN_HIDDEN=a\\u202eb\\u2028c\n"));
		assertTrue(AboutService.report(new AboutInfo("9.3.2" + (char) 0x202E, null, about.licence(), about.basedOn(),
				about.docs(), null, about.database(), about.java(), about.memory(), about.system(), about.timeZone(),
				List.of(), List.of()), Instant.EPOCH).startsWith("Healdan\nVersion: 9.3.2\\u202e\n"));
		assertTrue(report.endsWith("Made 2026-12-09T10:00:00Z\n"));
	}

	/**
	 * Fix round 1: LogicalDOC's settings whose names hold key but aren't secrets (a command, a licence number, the
	 * anonymous key's shipped word) aren't looked for in other values, while its secret settings still are, a multi-line
	 * one as LogicalDOC decodes it
	 */
	@Test
	public void testOnlySecretSettingsAreLookedFor() {
		saveConfig("command.keytool", "keytool");
		saveConfig("default.anonymous.key", "default");
		saveConfig("converter.AcmeCadConverter.licenseKey", "123456");
		saveConfig("converter.OnlyOfficeConverter.security.key", "office-jwt-key-77");
		// LogicalDOC writes a value holding a line break encoded
		saveConfig("default.smtp.password", "_b64_" + java.util.Base64.getEncoder()
				.encodeToString("two-line-pw\nsecond-half".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		AboutTestHooks.plantEnvironment(Map.of("NOTE_PLAIN", "run keytool as default with 123456",
				"NOTE_OFFICE", "office office-jwt-key-77", "NOTE_MAIL", "mail two-line-pw\nsecond-half end"));

		List<EnvironmentRow> rows = AboutService.get().read().environment();

		assertEquals("run keytool as default with 123456", value(rows, "system", "NOTE_PLAIN"));
		assertEquals("office ********", value(rows, "system", "NOTE_OFFICE"));
		assertEquals("mail ******** end", value(rows, "system", "NOTE_MAIL"));
	}

	/**
	 * The code review of #375: a known secret is masked whole before the other layers can cut it (an & in an
	 * assignment's value), and as typed elsewhere without the padding its setting holds
	 */
	@Test
	public void testAKnownSecretIsMaskedWhole() {
		EnvironmentMask mask = new EnvironmentMask(List.of("ab&cd1234567", "padded-secret-9 \n"));

		assertEquals("?user=u&password=********", mask.shown("NOTE", "?user=u&password=ab&cd1234567"));
		assertEquals("value ******** here", mask.shown("NOTE", "value padded-secret-9 here"));
	}

	/** The code review of #375: a secret set only in context-override.properties is looked for too */
	@Test
	public void testAnOverrideOnlySecretIsLookedFor() throws Exception {
		java.lang.reflect.Field field = ContextProperties.class.getDeclaredField("overrideProperties");
		field.setAccessible(true);
		java.util.Properties overrides = (java.util.Properties) field.get(config());
		overrides.setProperty("default.acme.password", "override-only-pw-42");
		try {
			AboutTestHooks.plantEnvironment(Map.of("NOTE_OVERRIDE", "mail override-only-pw-42"));
			assertEquals("mail ********", value(AboutService.get().read().environment(), "system", "NOTE_OVERRIDE"));
		} finally {
			overrides.remove("default.acme.password");
		}
	}

	/** The code review of #375: a format character outside the BMP, a tag character, is written out too */
	@Test
	public void testATagCharacterIsWrittenOut() {
		String tag = new String(Character.toChars(0xE0041));
		assertEquals("a\\udb40\\udc41b", AboutService.visible("a" + tag + "b"));
		AboutTestHooks.plantEnvironment(Map.of("HEALDAN_TAGGED", "a" + tag + "b"));
		String report = AboutService.report(AboutService.get().read(), Instant.EPOCH);
		assertTrue(report, report.contains("\nsystem HEALDAN_TAGGED=a\\udb40\\udc41b\n"));
	}

	/** Fix round 1: a provider whose secret can't be read doesn't keep the others' from being looked for */
	@Test
	public void testEachProvidersSecretIsLookedFor() throws Exception {
		provider("aaa", "first-provider-secret");
		provider("bbb", CLIENT_SECRET);
		AboutTestHooks.failSecretOf("aaa");
		AboutTestHooks.plantEnvironment(Map.of("NOTE_PROVIDER", "client " + CLIENT_SECRET));

		assertEquals("client ********", value(AboutService.get().read().environment(), "system", "NOTE_PROVIDER"));
	}

	@Test
	public void testTheMask() {
		EnvironmentMask mask = new EnvironmentMask(List.of("known-secret-1", "short1", "true", "abc"));

		// By name, as the Classic tab does, and the names it misses
		for (String name : List.of("DB_PASSWORD", "jdbc.password", "SMTP_PASSWD", "CLIENT_SECRET", "GITHUB_TOKEN",
				"API_KEY", "AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY", "MYSQL_PWD", "GPG_PASSPHRASE",
				"X_AUTH_HEADER", "SESSION_COOKIE", "SALT", "SSH_PRIVATE", "healdan.secretKey", "Db_Credentials",
				// Fix round 1: shorter names
				"SMTP_PASS", "HEALDAN_DB_PASS", "db.pass", "DB_PW", "ldap.pw", "APP_JWT"))
			assertEquals(name, EnvironmentMask.MASK, mask.shown(name, "value"));
		for (String name : List.of("PATH", "JAVA_HOME", "PWD", "OLDPWD", "index.tokenfilter.stemmer", "LANG"))
			assertEquals(name, "value", mask.shown(name, "value"));
		// An empty secret still says it's empty
		assertEquals("", mask.shown("DB_PASSWORD", ""));
		assertNull(mask.shown("DB_PASSWORD", null));

		// Inside a value
		assertEquals("-Xmx1g -Dapp.token=******** -Dapp.secret=******** -Dfile.encoding=UTF-8",
				mask.shown("CATALINA_OPTS", "-Xmx1g -Dapp.token=\"two words\" -Dapp.secret='more' -Dfile.encoding=UTF-8"));
		assertEquals("run --password=******** --verbose", mask.shown("ARGS", "run --password=p4ss --verbose"));
		assertEquals("https://proxy.example:3128/x", mask.shown("HTTPS_PROXY", "https://bob:pa:ss@proxy.example:3128/x"));
		assertEquals("https://proxy.example", mask.shown("GIT_URL", "https://ghp_token123@proxy.example"));
		assertEquals("{\"user\":\"u\",\"password\":\"********\"}",
				mask.shown("SPRING_APPLICATION_JSON", "{\"user\":\"u\",\"password\":\"p\\\"w\"}"));
		assertEquals("Authorization: Bearer ********", mask.shown("HEADER", "Authorization: Bearer abcdefgh.ijk"));
		assertEquals("basic setup", mask.shown("MODE", "basic setup"));
		// Fix round 1: shorter names inside values, an option and its value apart, a private key, a bare JWT
		assertEquals("-Xmx1g -Ddb.pass=******** -Dldap.pw=******** -Dfile.encoding=UTF-8",
				mask.shown("CATALINA_OPTS", "-Xmx1g -Ddb.pass=s3cr3t -Dldap.pw=x -Dfile.encoding=UTF-8"));
		assertEquals("run --password ******** --verbose", mask.shown("ARGS", "run --password p4ss --verbose"));
		assertEquals("keytool -storepass ******** -alias healdan -keypass ********",
				mask.shown("CMD", "keytool -storepass changeit -alias healdan -keypass \"a b\""));
		assertEquals("run --password --verbose", mask.shown("ARGS", "run --password --verbose"));
		assertEquals("key: ******** end", mask.shown("TLS", "key: -----BEGIN RSA PRIVATE KEY-----\nMIIEow\nAbc=\n"
				+ "-----END RSA PRIVATE KEY----- end"));
		assertEquals("cut: ********", mask.shown("TLS", "cut: -----BEGIN PRIVATE KEY-----\nMIIEow"));
		assertEquals("the ******** one", mask.shown("NOTE", "the eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.c2lnbmF0dXJl one"));

		// A known secret, anywhere, and a short one only standing alone
		assertEquals("x********y", mask.shown("NOTE", "xknown-secret-1y"));
		assertEquals("is ******** here, short10 not", mask.shown("NOTE", "is short1 here, short10 not"));
		// A switch and one too short aren't looked for
		assertEquals("true abc", mask.shown("NOTE", "true abc"));
	}

	/**
	 * Phase 4's final review: more words a secret's name holds, the short ones only as a whole part of the name, so
	 * that PATH and CATALINA_* stay readable; and a value the masks scan can't take long, however it's made
	 */
	@Test
	public void testTheMasksFurtherWords() {
		EnvironmentMask mask = new EnvironmentMask(List.of());
		for (String name : List.of("SLACK_WEBHOOK_URL", "AZURE_SAS", "STORAGE_SAS_URL", "URL_SIG", "REQUEST_SIGNATURE",
				"GH_PAT", "ci.pat", "OTP_SEED", "MFA_OTP", "RANDOM_SEED", "WALLET_PHRASE", "RECOVERY_PHRASE"))
			assertEquals(name, EnvironmentMask.MASK, mask.shown(name, "value"));
		for (String name : List.of("PATH", "CLASSPATH", "LD_LIBRARY_PATH", "JAVA_HOME", "CATALINA_OPTS",
				"CATALINA_BASE", "PATTERN", "SIGTERM_WAIT", "BASE_URL", "DATABASE", "OTPLIB", "SASL_MECH", "PATCH"))
			assertEquals(name, "value", mask.shown(name, "value"));

		// Inside a value: an Azure SAS, an S3 presigned address's signature, a URL's sig
		assertEquals("BlobEndpoint=https://a.blob.example/;SharedAccessSignature=********&sig=********",
				mask.shown("AZURE_STORAGE", "BlobEndpoint=https://a.blob.example/;SharedAccessSignature=sv=2022&sig=abc"));
		assertEquals("https://b.example/f?sv=2022-11-02&sig=********",
				mask.shown("BLOB_URL", "https://b.example/f?sv=2022-11-02&sig=Zm9vYmFy%3D"));
		assertEquals("https://s3.example/f?X-Amz-Date=20261209&X-Amz-Signature=********",
				mask.shown("DOWNLOAD", "https://s3.example/f?X-Amz-Date=20261209&X-Amz-Signature=0a1b2c3d"));
		assertEquals("-Dhook.webhook=******** -Dfile.encoding=UTF-8",
				mask.shown("CATALINA_OPTS", "-Dhook.webhook=https://hooks.example/T0/B1 -Dfile.encoding=UTF-8"));
		// The words left readable inside a value too
		assertEquals("-Dpath=/x -Dsigterm.wait=5 -Dcatalina.base=/y",
				mask.shown("JAVA_OPTS", "-Dpath=/x -Dsigterm.wait=5 -Dcatalina.base=/y"));

		// A long run of the characters a name is made of, with no = or space after it, takes no time to scan
		for (String value : List.of("a".repeat(10_000), "pass".repeat(2_500), "-" + "pass".repeat(2_500),
				"\"" + "pass".repeat(2_500), "x=" + "pass".repeat(2_500) + " y", "--" + "a.b-".repeat(2_500))) {
			long began = System.nanoTime();
			mask.shown("NOTE", value);
			long millis = (System.nanoTime() - began) / 1_000_000;
			assertTrue(value.substring(0, 8) + "... took " + millis + " ms", millis < 500);
		}
	}

	private static void provider(String id, String secret) throws Exception {
		SignInProvider p = SignInProvider.fromPreset(id, Preset.ENTRA);
		SignInProviders.get().save(new SignInProvider(id, Preset.ENTRA, "Entra", false,
				"https://login." + id + ".example/v2.0", "client-" + id, false, p.identityClaim(), p.usernameClaim(),
				p.emailClaim(), p.groupsClaim(), p.linkByEmail()), secret);
		assertEquals(secret, SignInProviders.get().secret(id));
	}

	private static String version(AboutInfo about, String id) {
		return about.parts().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow().version();
	}

	private static String value(List<EnvironmentRow> rows, String scope, String name) {
		List<EnvironmentRow> found = new ArrayList<>(
				rows.stream().filter(r -> r.scope().equals(scope) && r.name().equals(name)).toList());
		assertEquals(scope + " " + name, 1, found.size());
		assertNotNull(found.get(0));
		return found.get(0).value();
	}

	private void saveConfig(String name, String value) {
		savedConfig.putIfAbsent(name, config().getProperty(name));
		config().setProperty(name, value);
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}
}
