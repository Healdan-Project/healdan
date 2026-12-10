// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.about;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.logicaldoc.healdan.admin.UrlCredentials;

/**
 * What Settings &gt; About's Environment tab and its report show of a value (Admin app Stage 2 spec section 7.9,
 * Review Focus 3). It starts from the masking the Classic Interface's Environment tab has
 * ({@code logicaldoc-webapp}'s {@code HealdanSecrets}, which {@code healdan-core} can't reach and no Healdan change
 * may move) and goes further, in four layers:
 * <ol>
 * <li>a value whose name holds a word a secret's name holds ({@link #SECRET_WORDS}, in any case: {@code pass},
 * {@code pw}, {@code key}, {@code auth}, {@code jwt}, {@code signature}, {@code webhook}, {@code seed} and
 * {@code phrase} anywhere, and {@code sig}, {@code sas}, {@code pat} and {@code otp} only as a whole part of the name,
 * where the Classic tab needs {@code password} or {@code api key}), is shown as {@link #MASK} whole; the shell's
 * {@code PWD} and {@code OLDPWD}, folders, are the exceptions;</li>
 * <li>inside any other value, a private key's PEM block; an assignment whose name holds such a word
 * ({@code -Dapp.password=...}, {@code --token=...}, {@code ?user=a&password=...}); an option so named and its value
 * after a space ({@code --password p4ss}, {@code -storepass changeit}); a JSON member so named; an HTTP
 * {@code Bearer} or {@code Basic} credential; and a JSON Web Token by its shape ({@code eyJ...} in three dotted
 * parts) are masked;</li>
 * <li>the user part of every URL is taken out ({@link UrlCredentials#cut}: {@code scheme://user:secret@host} reads
 * {@code scheme://host});</li>
 * <li>every secret the server is known to hold (see {@link AboutService}: the values the first layer masks, the
 * configuration's secret settings and the sign-in providers' client secrets) is masked wherever it stands in any
 * value, under whatever name: one of {@link #LONG_SECRET} characters or more anywhere, a shorter one where no letter
 * or digit stands beside it. One under {@link #MIN_KNOWN} characters, or a plain switch such as {@code true}, isn't
 * looked for, as it would mask words.</li>
 * </ol>
 * An empty value stays empty, so an administrator sees whether it's set. What none of the layers recognise still
 * shows: a secret of the server's own under a name none of the words is in, that it doesn't know as one, which the
 * Admin Guide's About page says.
 */
public final class EnvironmentMask {

	/** What the tab shows in place of a secret, as the Classic Interface's tab does */
	public static final String MASK = "********";

	/**
	 * The words a secret's name holds: {@code pass} takes {@code password}, {@code passwd} and {@code passphrase} in,
	 * {@code pw} {@code pwd}, {@code signature} an Azure {@code SharedAccessSignature} and S3's
	 * {@code X-Amz-Signature}. The short {@code sig}, {@code sas}, {@code pat} (a personal access token, as
	 * {@code GH_PAT}) and {@code otp} count only as a whole part of a name, with no letter or digit beside them, so
	 * {@code PATH}, {@code CLASSPATH}, {@code SIGTERM} and {@code SASL} stay readable. The index's token filters
	 * ({@code index.tokenfilter.*}) are settings, not tokens.
	 */
	static final String SECRET_WORDS = "pass|pw|secret|token(?!filter)|credential|key|auth|private|cookie|salt|jwt"
			+ "|signature|webhook|seed|phrase|(?<![a-z0-9])(?:sig|sas|pat|otp)(?![a-z0-9])";

	/**
	 * The most characters of a name the patterns inside a value look at on either side of its word, so that a long
	 * run of a name's characters with no {@code =} after it can't take long to scan
	 */
	private static final int NAME_PART = 80;

	/**
	 * The words a LogicalDOC setting's name holds when its value is a secret to look for in other values: narrower
	 * than {@link #SECRET_WORDS}, as the configuration names many plain settings with {@code key}, {@code auth} or
	 * {@code pass} in them ({@code command.keytool}, {@code anonymous.key}, a licence number, the password rules)
	 */
	static final String SECRET_SETTING_WORDS = "password|passwd|secret|token(?!filter)|credential"
			+ "|(?:encryption|security|private|api|access)[._-]?key";

	/** A known secret this short or longer is masked anywhere, even inside a word */
	static final int LONG_SECRET = 12;

	/** A known secret shorter than this isn't looked for */
	static final int MIN_KNOWN = 6;

	private static final Pattern SECRET_NAME = Pattern.compile("(?i).*(?:" + SECRET_WORDS + ").*");

	private static final Pattern SECRET_SETTING = Pattern.compile("(?i).*(?:" + SECRET_SETTING_WORDS + ").*");

	/** A private key's PEM block, or what's left of one cut short */
	private static final Pattern PRIVATE_KEY = Pattern
			.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?(?:-----END [A-Z ]*PRIVATE KEY-----|$)");

	/** An option whose name holds a secret's word, then its value after spaces: --password p4ss, -storepass x */
	private static final Pattern SECRET_OPTION = Pattern.compile("(?i)((?<![^\\s])--?[\\w.-]{0," + NAME_PART + "}(?:"
			+ SECRET_WORDS + ")[\\w.-]{0," + NAME_PART + "}\\s+)(\"[^\"]*\"|'[^']*'|[^\\s\"'-]\\S*)");

	/** A JSON Web Token by its shape: a header and a claims part, each base64url JSON, then a signature */
	private static final Pattern JWT = Pattern
			.compile("(?<![A-Za-z0-9_-])eyJ[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]*");

	/** The shell's working folders, which hold {@code pwd} in their names */
	private static final Set<String> NOT_SECRET = Set.of("PWD", "OLDPWD");

	/**
	 * name=value, quoted or not, whose name holds a secret's word: -D options, --options, a query's parameters. The
	 * name starts where no name's character stands before it, so a run of them is tried from its start alone.
	 */
	private static final Pattern SECRET_ASSIGNMENT = Pattern.compile("(?i)((?<![\\w.-])[\\w.-]{0," + NAME_PART + "}(?:"
			+ SECRET_WORDS + ")[\\w.-]{0," + NAME_PART + "}\\s*=)(\"[^\"]*\"|'[^']*'|[^\\s&]*)");

	/** "name": "value" in JSON, whose name holds a secret's word */
	private static final Pattern SECRET_MEMBER = Pattern.compile("(?i)(\"[^\"]{0," + NAME_PART + "}(?:" + SECRET_WORDS
			+ ")[^\"]{0," + NAME_PART + "}\"\\s*:\\s*)\"(?:[^\"\\\\]|\\\\.)*\"");

	/** An HTTP credential written out, as in an Authorization header: 8 characters or more, so not a word after it */
	private static final Pattern HTTP_CREDENTIAL = Pattern
			.compile("(?i)\\b(bearer|basic)(\\s+)[A-Za-z0-9._~+/=-]{8,}");

	/** A value that is a switch, never looked for as a secret */
	private static final Pattern SWITCH = Pattern.compile("(?i)true|false|yes|no|on|off|enabled|disabled");

	/** Each known secret's pattern, the longest first, so a secret holding another is masked whole */
	private final List<Pattern> known;

	/**
	 * @param knownSecrets the secrets the server holds, to mask wherever they stand; nulls, short ones and switches
	 *        are left out
	 */
	public EnvironmentMask(Collection<String> knownSecrets) {
		Set<String> secrets = new LinkedHashSet<>();
		for (String secret : knownSecrets)
			if (isKnowable(secret)) {
				secrets.add(secret);
				// As it's typed elsewhere too: a value's padding (a file's trailing space or newline) isn't the secret's
				secrets.add(secret.strip());
			}
		known = secrets.stream().sorted(Comparator.comparingInt(String::length).reversed())
				.map(EnvironmentMask::pattern).toList();
	}

	/**
	 * @param name a variable's, a property's or a setting's name
	 * @return whether its value is a secret by its name alone
	 */
	public static boolean isSecretName(String name) {
		return name != null && !NOT_SECRET.contains(name.toUpperCase(Locale.ROOT))
				&& SECRET_NAME.matcher(name).matches();
	}

	/**
	 * @param name a LogicalDOC setting's name
	 * @return whether its value is a secret to look for in other values ({@link #SECRET_SETTING_WORDS})
	 */
	public static boolean isSecretSetting(String name) {
		return name != null && SECRET_SETTING.matcher(name).matches();
	}

	/**
	 * @param value a value a name gives as a secret
	 * @return whether it's one to look for in other values: long enough not to mask words, and not a switch
	 */
	static boolean isKnowable(String value) {
		return value != null && value.strip().length() >= MIN_KNOWN && !SWITCH.matcher(value.strip()).matches();
	}

	/**
	 * @param name the variable's, the property's or the setting's name
	 * @param value its value
	 * @return what About shows of it
	 */
	public String shown(String name, String value) {
		if (value == null || value.isEmpty())
			return value;
		if (isSecretName(name))
			return MASK;

		// The known secrets first, while each stands whole: the layers below can cut one in two (a value with & in an
		// assignment, a URL user part with @ and /), and its remainder would no longer match; and again last
		String shown = known(value);
		shown = PRIVATE_KEY.matcher(shown).replaceAll(Matcher.quoteReplacement(MASK));
		shown = SECRET_ASSIGNMENT.matcher(shown).replaceAll("$1" + Matcher.quoteReplacement(MASK));
		shown = SECRET_OPTION.matcher(shown).replaceAll("$1" + Matcher.quoteReplacement(MASK));
		shown = SECRET_MEMBER.matcher(shown).replaceAll("$1\"" + Matcher.quoteReplacement(MASK) + "\"");
		shown = HTTP_CREDENTIAL.matcher(shown).replaceAll("$1$2" + Matcher.quoteReplacement(MASK));
		shown = JWT.matcher(shown).replaceAll(Matcher.quoteReplacement(MASK));
		shown = UrlCredentials.cut(shown);
		return known(shown);
	}

	/** @return the text with every known secret in it masked, the longest first */
	private String known(String text) {
		String shown = text;
		for (Pattern secret : known)
			shown = secret.matcher(shown).replaceAll(Matcher.quoteReplacement(MASK));
		return shown;
	}

	private static Pattern pattern(String secret) {
		if (secret.length() >= LONG_SECRET)
			return Pattern.compile(Pattern.quote(secret));
		// Only where it stands alone: a few letters inside words would mask the words
		return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(secret) + "(?![\\p{L}\\p{N}])");
	}
}
