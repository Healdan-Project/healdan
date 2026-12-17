// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.messages;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Device;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.healdan.seed.SignInSettingsSeed;
import com.logicaldoc.healdan.seed.ThrottleAlertKeyLineSeed;
import com.logicaldoc.healdan.seed.ThrottleAlertSeed;

/**
 * The emails Healdan still sends from one of LogicalDOC's message templates, which Settings &gt; Email &gt; Messages
 * lists (issue #373): for each, the template's name, the words the page shows, the values its text can use, and the
 * subject and body it shipped with, which Restore Default puts back. LogicalDOC's other templates ({@code newdoc},
 * {@code checkin} and {@code empty}) were sent only from the Classic Interface, so nothing sends them now, and they
 * have no entry.
 * <p>
 * A template is in English alone: LogicalDOC ships no other, and every sender falls back to English.
 */
public enum EmailMessageKind {

	/** {@code TemporaryPasswords}' email */
	TEMPORARY_PASSWORD("temporary-password", "psw.rec1", "Temporary password",
			"Sent to a person with their temporary password, when an administrator adds them, resets their "
					+ "password or unlinks their account from a sign-in provider.",
			"$product - $I18N.get('emailnotifyaccountobject')", """
					$I18N.format('emailnotifyaccount', $user.fullName)<br/>
					$I18N.get('username'): <b>$user.username</b><br/>
					$I18N.get('password'): <b>$password</b><br/>
					$I18N.get('clickhere'): <a href="$url">$url</a><br/><br/>
					$I18N.get('askedtochangepswdatlogin')""",
			List.of(Value.text("password", "The temporary password", "k7#Tq2-wy9Lm"),
					Value.text("url", "Healdan's address", "https://dms.example.com"), Value.USER_FULL_NAME,
					Value.USER_FIRST_NAME, Value.USER_LAST_NAME, Value.USER_USERNAME, Value.USER_EMAIL)),

	/** {@code PasswordResets}' email */
	RESET_LINK("reset-link", "psw.rec2", "Reset link",
			"Sent to a person who asks, on the sign-in page, to choose a new password.",
			"$product - $I18N.get('passwordrequest')", """
					$product - $I18N.get('passwordrequest')<br/><br/>
					$I18N.get('clickhere'): <a href="$url">$url</a>""",
			List.of(Value.text("url", "The link to choose a new password",
					"https://dms.example.com/signin/reset?token=3fJx0aQm"), Value.USER_FULL_NAME,
					Value.USER_FIRST_NAME, Value.USER_LAST_NAME, Value.USER_USERNAME, Value.USER_EMAIL)),

	/** {@code AdminSignInAlert}'s email */
	EMERGENCY_SIGN_IN("emergency-sign-in", SignInSettingsSeed.TEMPLATE, "Emergency account sign-in",
			"Sent to the people Sign-In names, when the emergency account admin signs in with its password.",
			SignInSettingsSeed.SUBJECT, SignInSettingsSeed.BODY,
			List.of(Value.text("ip", "The address the sign-in came from", "203.0.113.24"),
					Value.date("date", "When it signed in"))),

	/**
	 * LogicalDOC's {@code LoginThrottle} alert, whose template Healdan's {@code ThrottleAlertSeed} adds and
	 * {@code ThrottleAlertKeyLineSeed} takes the API key's line out of. {@code LoginThrottle} still puts
	 * {@code suspectedApiKey} in the dictionary, always empty now that a key's block alerts nobody (issue #390), so a
	 * body an administrator edited before keeps its key line and still passes.
	 */
	SIGN_INS_BLOCKED("sign-ins-blocked", ThrottleAlertSeed.TEMPLATE, "Sign-ins blocked",
			"Sent to the sign-in throttle's alert recipients, when repeated failed sign-ins start a block.",
			ThrottleAlertSeed.SUBJECT, ThrottleAlertKeyLineSeed.BODY,
			List.of(Value.text("suspectedUsername", "The username that is blocked, when a username is", "jdoe"),
					Value.text("suspectedIp", "The address that is blocked, when an address is", "203.0.113.24"),
					Value.text("suspectedApiKey", "Always empty: Healdan has no API keys", null),
					Value.date("date", "When the block started"))),

	/** LogicalDOC's {@code Session} alert */
	NEW_DEVICE("new-device", "newdevice", "Sign-in from a new device",
			"Sent to a person who signs in from a browser or device they haven't used with Healdan before.",
			"$I18N.get('newloginto') $product $I18N.get('ffrom') $device.browser $I18N.get('on') "
					+ "$device.operativeSystem",
			"""
					$I18N.get('wenoticednewlogin') <b>$user.username</b> $I18N.get('fromnewdevice')<br/>
					$I18N.get('device'): $device.browser $I18N.get('on') $device.operativeSystem<br/>
					$I18N.get('dateandtime'): $DateTool.formatDate($event.date)<br/>
					$I18N.get('ipaddress'): $client.address<br/>
					#if($client.geolocation)
					$I18N.get('ipgeolocation'): $client.geolocation<br/>
					#end
					<br/>
					<b>$I18N.get('ifthiswasyou')</b><br/>$I18N.get('youcanignore')
					<br/><br/>
					<b>$I18N.get('ifthiswasnotyou')</b><br/>$I18N.get('stepstoprotect')<ul>
					<li>$I18N.get('changeyourpasswd')</li>
					<li>$I18N.get('reporttosysadmin')</li></ul>""",
			List.of(Value.of("device.browser", "The browser", "Firefox", Device.class),
					Value.of("device.browserVersion", "The browser's version", "145", Device.class),
					Value.of("device.operativeSystem", "The device's operating system", "macOS", Device.class),
					Value.of("device.type", "The kind of device", "Computer", Device.class),
					Value.of("client.address", "The address the sign-in came from", "203.0.113.24", Client.class),
					Value.of("client.geolocation", "Where that address is, when Healdan knows", null,
							Client.class),
					new Value("event.date", "$DateTool.formatDate($event.date)", "When they signed in", Value.SAMPLE_DATE,
							UserHistory.class),
					Value.USER_FULL_NAME, Value.USER_FIRST_NAME, Value.USER_LAST_NAME, Value.USER_USERNAME,
					Value.USER_EMAIL)),

	/** LogicalDOC's {@code Task} report, sent only for a job that has report recipients */
	JOB_REPORT("job-report", "task.report", "Background job report",
			"Sent to a background job's report recipients each time the job ends, for a job that has any.",
			"$product - $task", """
					<p>$I18N.get('startedon'): <b>$DateTool.format($started, true)</b><br />
					$I18N.get('finishedon'): <b>$DateTool.format($ended, true)</b><br />
					$I18N.get('duration'): <b>$DateTool.printDuration($duration)</b></p>

					<hr />
					<p>#if( $error ) $I18N.get('error'): <b>$error</b></p>

					<hr />
					<p>#end $report</p>""",
			List.of(Value.text("task", "The job's name", "Index Optimizer"),
					new Value("started", "$DateTool.format($started, true)", "When the job started", Value.SAMPLE_DATE,
							null),
					new Value("ended", "$DateTool.format($ended, true)", "When the job ended", Value.SAMPLE_DATE, null),
					new Value("duration", "$DateTool.printDuration($duration)", "How long the job took", 83_000L,
							null),
					Value.text("error", "The job's error, when it failed", null),
					Value.text("report", "The job's report", "Optimized the index of 1,204 documents.")));

	/** The longest subject a template keeps ({@code ld_messagetemplate.ld_subject}) */
	public static final int MAX_SUBJECT = 1000;

	/** The longest body a template keeps ({@code ld_messagetemplate.ld_body}) */
	public static final int MAX_BODY = 4000;

	/** The values every message can use, beside its own */
	static final List<Value> EVERY = List.of(Value.text("product", "This product's name", "Healdan"));

	/**
	 * A value a message's text can use.
	 *
	 * @param path the reference without its {@code $}, such as {@code user.fullName}: the only form of the value the
	 *        text may hold
	 * @param insert what the page puts into the text for it, such as {@code $user.fullName}, or a date inside the tool
	 *        that writes it
	 * @param description what it is, for the page's list
	 * @param sample what the preview shows for it, null for a value that is often missing
	 * @param owner the class LogicalDOC reads the value from when it sends, for a path with a dot, so a test can tell
	 *        the property still exists; null for a value handed over as it is
	 */
	public record Value(String path, String insert, String description, Object sample, Class<?> owner) {

		/** The date a preview shows */
		static final Date SAMPLE_DATE = Date.from(java.time.Instant.parse("2026-03-04T14:30:00Z"));

		static final Value USER_FULL_NAME = of("user.fullName", "The person's full name", "Alex Morgan", User.class);

		static final Value USER_FIRST_NAME = of("user.firstName", "The person's first name", "Alex", User.class);

		static final Value USER_LAST_NAME = of("user.name", "The person's last name", "Morgan", User.class);

		static final Value USER_USERNAME = of("user.username", "The person's username", "amorgan", User.class);

		static final Value USER_EMAIL = of("user.email", "The person's email address", "alex.morgan@example.com",
				User.class);

		static Value text(String path, String description, String sample) {
			return new Value(path, "$" + path, description, sample, null);
		}

		static Value date(String path, String description) {
			return new Value(path, "$DateTool.formatDate($" + path + ")", description, SAMPLE_DATE, null);
		}

		static Value of(String path, String description, Object sample, Class<?> owner) {
			return new Value(path, "$" + path, description, sample, owner);
		}
	}

	private final String key;

	private final String template;

	private final String title;

	private final String sentWhen;

	private final String defaultSubject;

	private final String defaultBody;

	private final List<Value> values;

	EmailMessageKind(String key, String template, String title, String sentWhen, String defaultSubject,
			String defaultBody, List<Value> values) {
		this.key = key;
		this.template = template;
		this.title = title;
		this.sentWhen = sentWhen;
		this.defaultSubject = defaultSubject;
		this.defaultBody = defaultBody;
		this.values = values;
	}

	/**
	 * @param key a message's key, as the page's address gives it
	 * @return the message, or null for a key no message has
	 */
	public static EmailMessageKind ofKey(String key) {
		for (EmailMessageKind kind : values())
			if (kind.key.equals(key))
				return kind;
		return null;
	}

	/** @return the message's name in an address, lower case with dashes, which never changes */
	public String key() {
		return key;
	}

	/** @return the name of LogicalDOC's message template */
	public String template() {
		return template;
	}

	/** @return the message's name on the page */
	public String title() {
		return title;
	}

	/** @return a sentence that says when the message is sent, and to whom */
	public String sentWhen() {
		return sentWhen;
	}

	/** @return the subject the message shipped with */
	public String defaultSubject() {
		return defaultSubject;
	}

	/** @return the body the message shipped with */
	public String defaultBody() {
		return defaultBody;
	}

	/** @return the values the message's text can use, its own first, then those every message has */
	public List<Value> allowed() {
		return java.util.stream.Stream.concat(values.stream(), EVERY.stream()).toList();
	}

	/** @return the paths of {@link #allowed()} */
	Set<String> paths() {
		return allowed().stream().map(Value::path).collect(Collectors.toUnmodifiableSet());
	}

	/**
	 * @param locale the language the message is made in
	 * @return what the preview gives the message's text: each value's sample by its name, a value with a dot as a map
	 *         of its properties, and the language
	 */
	Map<String, Object> samples(Locale locale) {
		Map<String, Object> samples = new LinkedHashMap<>();
		for (Value value : allowed()) {
			int dot = value.path().indexOf('.');
			if (dot < 0) {
				if (value.sample() != null)
					samples.put(value.path(), value.sample());
				continue;
			}
			@SuppressWarnings("unchecked")
			Map<String, Object> properties = (Map<String, Object>) samples.computeIfAbsent(value.path().substring(0, dot),
					root -> new LinkedHashMap<String, Object>());
			if (value.sample() != null)
				properties.put(value.path().substring(dot + 1), value.sample());
		}
		samples.put("locale", locale);
		return samples;
	}
}
