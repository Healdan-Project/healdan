// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.about;

import java.lang.reflect.Field;
import java.sql.DatabaseMetaData;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.java.plugin.registry.PluginDescriptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.healdan.admin.about.AboutInfo.Database;
import com.logicaldoc.healdan.admin.about.AboutInfo.Java;
import com.logicaldoc.healdan.admin.about.AboutInfo.Licence;
import com.logicaldoc.healdan.admin.about.AboutInfo.Memory;
import com.logicaldoc.healdan.admin.about.AboutInfo.OperatingSystem;
import com.logicaldoc.healdan.admin.storage.StorageAdministration;
import com.logicaldoc.healdan.branding.HealdanSystemInfo;
import com.logicaldoc.healdan.signin.SignInProvider;
import com.logicaldoc.healdan.signin.SignInProviders;
import com.logicaldoc.healdan.util.Texts;
import com.logicaldoc.healdan.web.PublicAddress;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginRegistry;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; About (Admin app Stage 2 spec section 7.9): what Healdan and this server are, read at each call, and
 * the same as a text report for a support request. Nothing is recorded: it only reads.
 * <p>
 * Review Focus 3: no secret is in either. The Environment tab lists what the Classic Interface's Environment tab lists
 * (the environment variables, the Java system properties and the database driver's facts), each value through an
 * {@link EnvironmentMask} that knows every secret the server holds, wherever it can be read without a request: the
 * values the variables and properties name as secrets, the configuration's secret settings by the narrower
 * {@link EnvironmentMask#isSecretSetting} ({@code jdbc.password}, {@code smtp.password}, {@code smtp.clientSecret},
 * {@code proxy.password} and the rest, as written and as LogicalDOC decodes them; not {@code command.keytool} or
 * {@code anonymous.key}), and each sign-in provider's client secret, opened, each provider on its own. The other members are facts read on purpose (a version, a product's
 * name, the public address, which can hold no user part), never a setting's value, and the report is made from the
 * same {@link AboutInfo}, so it shows nothing the page doesn't.
 */
@Service
public class AboutService {

	/** What Healdan is a modified version of, which its credit names through any rebrand */
	public static final String BASED_ON = "LogicalDOC Community Edition";

	/** Healdan's licence */
	public static final Licence LICENCE = new Licence("LGPL-3.0-only", "GNU Lesser General Public License v3.0",
			"https://github.com/Healdan-Project/healdan/blob/master/LICENSE");

	/** The setting LogicalDOC keeps its release in, which Healdan's version follows */
	static final String RELEASE = "product.release";

	/**
	 * The environment variable the image's build sets to the commit it was made from ({@code REVISION}, as CI passes
	 * it), which About shows as the build; a local build's {@code unknown}, and none, are no build
	 */
	public static final String REVISION = "HEALDAN_REVISION";

	private static final Logger log = LoggerFactory.getLogger(AboutService.class);

	private final JdbcTemplate jdbc;

	private final SignInProviders providers;

	/** The environment variables: the process's; tests plant others */
	volatile Supplier<Map<String, String>> environment = System::getenv;

	/** A sign-in provider's client secret, opened, by its id; tests fail one */
	volatile Function<String, String> secretOf;

	@Autowired
	public AboutService(DataSource dataSource, SignInProviders providers) {
		this.jdbc = new JdbcTemplate(dataSource);
		this.providers = providers;
		this.secretOf = defaultSecretOf();
	}

	/** @return how a provider's client secret is read: through {@link SignInProviders#secret} */
	Function<String, String> defaultSecretOf() {
		return providers::secret;
	}

	public static AboutService get() {
		return Context.get(AboutService.class);
	}

	/**
	 * @return About as it is now, its environment masked
	 */
	public AboutInfo read() {
		Map<String, String> variables = new TreeMap<>(environment.get());
		Map<String, String> properties = new TreeMap<>();
		Properties system = System.getProperties();
		for (String name : system.stringPropertyNames())
			properties.put(name, system.getProperty(name));
		Map<String, String> facts = new TreeMap<>(DocumentDAO.get().getDatabaseMetadata());

		EnvironmentMask mask = new EnvironmentMask(knownSecrets(variables, properties));
		List<EnvironmentRow> rows = new ArrayList<>();
		// Masked first, then written so that nothing in a row can reorder or hide the page around it
		variables.forEach((name, value) -> rows.add(new EnvironmentRow(EnvironmentRow.SYSTEM, visible(name),
				visible(mask.shown(name, value)))));
		properties.forEach((name, value) -> rows.add(new EnvironmentRow(EnvironmentRow.JAVA, visible(name),
				visible(mask.shown(name, value)))));
		facts.forEach((name, value) -> rows.add(new EnvironmentRow(EnvironmentRow.DATABASE, visible(name),
				visible(mask.shown(name, value)))));

		Runtime runtime = Runtime.getRuntime();
		return new AboutInfo(release(), build(variables), LICENCE, BASED_ON, HealdanSystemInfo.HELP,
				PublicAddress.configured().map(PublicAddress.Address::base).orElse(null), database(),
				new Java(Runtime.version().toString(), System.getProperty("java.vendor")),
				new Memory(runtime.totalMemory() - runtime.freeMemory(), runtime.totalMemory(), runtime.maxMemory()),
				new OperatingSystem(System.getProperty("os.name"), System.getProperty("os.version"),
						System.getProperty("os.arch"), runtime.availableProcessors()),
				ZoneId.systemDefault().getId(), parts(), List.copyOf(rows));
	}

	/**
	 * @param variables the environment variables
	 * @return the commit the image was made from, as its build set {@link #REVISION}, trimmed, written as a row is;
	 *         null when it's unset, blank or a local build's {@code unknown}
	 */
	static String build(Map<String, String> variables) {
		String revision = variables.get(REVISION);
		if (revision == null || revision.isBlank() || revision.strip().equalsIgnoreCase("unknown"))
			return null;
		return visible(revision.strip());
	}

	/**
	 * Download as a Report: the page as text, for a support request, masked as the page is.
	 *
	 * @param about About as {@link #read()} gave it
	 * @param made when the report is made
	 * @return the report, a line for each fact, part and row; a value's line breaks written as {@code \n}
	 */
	public static String report(AboutInfo about, Instant made) {
		StringBuilder text = new StringBuilder();
		line(text, "Healdan");
		line(text, "Version: " + StringUtils.defaultString(about.version(), "unknown"));
		if (about.build() != null)
			line(text, "Build: " + about.build());
		line(text, "Licence: %s (%s)".formatted(about.licence().name(), about.licence().id()));
		line(text, "Based on: " + about.basedOn());
		line(text, "Docs: " + about.docs());
		line(text, "");
		line(text, "This Server");
		line(text, "Public address: " + StringUtils.defaultString(about.publicAddress(), "not set"));
		line(text, "Database: %s %s".formatted(about.database().product(), about.database().version()));
		line(text, "Java: %s (%s)".formatted(about.java().version(), about.java().vendor()));
		line(text, "Memory: %s used of %s, at most %s".formatted(mb(about.memory().usedBytes()),
				mb(about.memory().totalBytes()), mb(about.memory().maxBytes())));
		OperatingSystem system = about.system();
		line(text, "System: %s %s (%s), %d processors".formatted(system.name(), system.version(),
				system.architecture(), system.processors()));
		line(text, "Time zone: " + about.timeZone());
		line(text, "");
		line(text, "Parts");
		for (PartRow part : about.parts())
			line(text, part.id() + " " + part.version());
		line(text, "");
		line(text, "Environment");
		for (EnvironmentRow row : about.environment())
			line(text, "%s %s=%s".formatted(row.scope(), row.name(), StringUtils.defaultString(row.value())));
		line(text, "");
		line(text, "Made " + made);
		return text.toString();
	}

	/**
	 * @return every secret the server holds that a value could repeat: the values a variable's or property's name
	 *         gives as secrets, the configuration's secret settings, and the sign-in providers' client secrets
	 */
	private List<String> knownSecrets(Map<String, String> variables, Map<String, String> properties) {
		List<String> secrets = new ArrayList<>();
		variables.forEach((name, value) -> secret(secrets, name, value));
		properties.forEach((name, value) -> secret(secrets, name, value));
		ContextProperties config = Context.get().getConfig();
		// context.properties' own keys and context-override.properties', which ContextProperties keeps apart: a
		// secret set only in the override file is one the server holds too
		Set<String> names = new TreeSet<>(config.stringPropertyNames());
		names.addAll(overrideNames(config));
		for (String name : names)
			if (EnvironmentMask.isSecretSetting(name)) {
				// As it's written, and as LogicalDOC reads it: a _b64_ value (one with a line break) decoded, ${...}
				// expanded
				secrets.add(config.getProperty(name));
				try {
					secrets.add(config.getString(name));
				} catch (RuntimeException e) {
					// A _b64_ value that isn't base64, which LogicalDOC can't read either
					log.warn("About couldn't decode the setting {} to mask it: {}", name, Texts.causes(e));
				}
			}
		List<SignInProvider> all;
		try {
			all = providers.all();
		} catch (RuntimeException e) {
			// Then the secrets aren't looked for, which only matters if one was typed somewhere else too
			log.warn("About couldn't list the sign-in providers to mask their secrets: {}", Texts.causes(e));
			all = List.of();
		}
		for (SignInProvider provider : all)
			try {
				secrets.add(secretOf.apply(provider.id()));
			} catch (RuntimeException e) {
				// Each on its own, so one that can't be read doesn't keep the others' from being looked for
				log.warn("About couldn't read the client secret of the sign-in provider {} to mask it: {}",
						provider.id(), Texts.causes(e));
			}
		// The storage backends' S3 secrets, through healdan-storage's port, when it's there
		for (StorageAdministration storage : StorageAdministration.ports())
			try {
				secrets.addAll(storage.secrets());
			} catch (PersistenceException | RuntimeException e) {
				log.warn("About couldn't read the storage backends' secrets to mask them: {}", Texts.causes(e));
			}
		secrets.removeIf(Objects::isNull);
		return secrets;
	}

	/**
	 * @return the keys context-override.properties sets, which {@link ContextProperties} keeps in a field of its own
	 *         that no method lists; none if it can't be read
	 */
	private static Set<String> overrideNames(ContextProperties config) {
		try {
			Field field = ContextProperties.class.getDeclaredField("overrideProperties");
			field.setAccessible(true);
			return field.get(config) instanceof Properties overrides ? overrides.stringPropertyNames() : Set.of();
		} catch (ReflectiveOperationException | RuntimeException e) {
			log.warn("About couldn't read context-override.properties' settings to mask them: {}", Texts.causes(e));
			return Set.of();
		}
	}

	private static void secret(List<String> secrets, String name, String value) {
		if (EnvironmentMask.isSecretName(name) && value != null)
			secrets.add(value);
	}

	/**
	 * @return the text with each character that would reorder, hide or break what follows it on a page (a format
	 *         character such as a right-to-left override, a line or paragraph separator) written out as a backslash,
	 *         {@code u} and its four hex digits; null for null
	 */
	static String visible(String text) {
		if (text == null)
			return null;
		StringBuilder shown = null;
		// By code point, so a format character outside the BMP (the tag characters, U+E0001 to U+E007F) is found too
		for (int i = 0; i < text.length();) {
			int c = text.codePointAt(i);
			int next = i + Character.charCount(c);
			if (isInvisible(c)) {
				if (shown == null)
					shown = new StringBuilder(text.length() + 8).append(text, 0, i);
				writeOut(shown, c);
			} else if (shown != null)
				shown.append(text, i, next);
			i = next;
		}
		return shown != null ? shown.toString() : text;
	}

	/** Writes the code point out as a backslash, {@code u} and four hex digits; one outside the BMP as its surrogates */
	private static void writeOut(StringBuilder text, int c) {
		for (char half : Character.toChars(c))
			text.append(String.format(Locale.ROOT, "\\u%04x", (int) half));
	}

	private static boolean isInvisible(int c) {
		int type = Character.getType(c);
		return type == Character.FORMAT || type == Character.LINE_SEPARATOR
				|| type == Character.PARAGRAPH_SEPARATOR;
	}

	private static String release() {
		return StringUtils.trimToNull(Context.get().getConfig().getProperty(RELEASE));
	}

	private Database database() {
		return jdbc.execute((ConnectionCallback<Database>) connection -> {
			DatabaseMetaData meta = connection.getMetaData();
			return new Database(meta.getDatabaseProductName(),
					meta.getDatabaseMajorVersion() + "." + meta.getDatabaseMinorVersion());
		});
	}

	/** @return each plugin the registry holds, by id */
	private static List<PartRow> parts() {
		List<PartRow> parts = new ArrayList<>();
		for (PluginDescriptor plugin : PluginRegistry.getInstance().getPlugins())
			parts.add(new PartRow(plugin.getId(), String.valueOf(plugin.getVersion())));
		parts.sort(Comparator.comparing(PartRow::id));
		return List.copyOf(parts);
	}

	private static String mb(long bytes) {
		return String.format(Locale.ROOT, "%,d MB", bytes / (1024 * 1024));
	}

	/**
	 * Adds a line, its line breaks, other control characters and what {@link #visible} writes out written out, so
	 * each row stays one line and nothing reorders the report
	 */
	private static void line(StringBuilder text, String line) {
		StringBuilder clean = new StringBuilder(line.length());
		for (int i = 0; i < line.length();) {
			int c = line.codePointAt(i);
			int next = i + Character.charCount(c);
			switch (c) {
			case '\n' -> clean.append("\\n");
			case '\r' -> clean.append("\\r");
			case '\t' -> clean.append(' ');
			default -> {
				if (Character.isISOControl(c) || isInvisible(c))
					writeOut(clean, c);
				else
					clean.append(line, i, next);
			}
			}
			i = next;
		}
		text.append(clean).append('\n');
	}
}
