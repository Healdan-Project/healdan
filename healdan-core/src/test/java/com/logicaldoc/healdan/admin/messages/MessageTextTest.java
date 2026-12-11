// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.messages;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.Test;

/**
 * What an email message's text may hold ({@link MessageText}): its own values, translated words, dates written out
 * and {@code #if}, and nothing else LogicalDOC's templates can reach.
 */
public class MessageTextTest {

	private static final Set<String> PATHS = Set.of("user.fullName", "url", "date", "error", "product");

	private static List<String> problems(String text) {
		return MessageText.problems(text, PATHS);
	}

	private static void assertKept(String text) {
		assertEquals(text, List.of(), problems(text));
	}

	private static void assertRefused(String text, String quoted) {
		List<String> problems = problems(text);
		assertFalse(text + " was kept", problems.isEmpty());
		assertTrue(text + ": " + problems, problems.stream().anyMatch(problem -> problem.contains(quoted)));
	}

	@Test
	public void testEveryShippedMessageIsKept() {
		for (EmailMessageKind kind : EmailMessageKind.values()) {
			assertEquals(kind + " subject", List.of(), MessageText.problems(kind.defaultSubject(), kind.paths()));
			assertEquals(kind + " body", List.of(), MessageText.problems(kind.defaultBody(), kind.paths()));
		}
	}

	@Test
	public void testPlainTextAndHtmlAreKept() {
		assertKept("");
		assertKept("Hello, this costs $5.00 & <b style=\"color:#fff\">nothing</b> more # really");
		assertKept("## a comment\nA line");
	}

	@Test
	public void testTheMessagesValuesAreKeptInEveryForm() {
		assertKept("$user.fullName ${user.fullName} $!user.fullName $!{url} <a href=\"$url\">$url</a>");
		assertKept("$I18N.get('clickhere') $I18N.format('emailnotifyaccount', $user.fullName)");
		assertKept("$I18N.get(\"clickhere\")");
		assertKept("$DateTool.formatDate($date) $DateTool.format($date, true) $DateTool.format($date, 'yyyy')");
		assertKept("#if($error && $url != 'x')$error#elseif(!$date)none#else ok #end");
		assertKept("#if( $error ) <b>$error</b> #end");
	}

	@Test
	public void testAnotherValueOrPropertyIsRefused() {
		assertRefused("$password", "$password");
		assertRefused("$user.password", "$user.password");
		assertRefused("$user", "$user");
		assertRefused("$user.fullName.class", "$user.fullName.class");
		assertRefused("$url.length()", "$url.length()");
		assertRefused("$user.getPassword()", "$user.getPassword()");
		assertRefused("$url[0]", "$url[0]");
		assertRefused("${user.class.classLoader}", "user.class.classLoader");
	}

	@Test
	public void testLogicalDocsToolsAreRefused() {
		for (String tool : List.of("ClassTool", "SystemTool", "DocTool", "FolderTool", "UserTool", "MailTool",
				"HttpTool", "SecurityTool", "ContextTool", "context", "dictionary", "systemDictionary", "Paths",
				"Math", "LogTool", "StringTool", "CollectionTool", "RegexTool", "SearchTool", "NumberTool"))
			assertRefused("$" + tool + ".newInstance('java.lang.ProcessBuilder')", "$" + tool);
		assertRefused("$context.getBean('DocumentDAO')", "$context");
		assertRefused("$dictionary.ClassTool", "$dictionary.ClassTool");
	}

	@Test
	public void testOnlyTheListedMethodsOfTheWordAndDateToolsAreKept() {
		assertRefused("$DateTool.sleep(100000)", "$DateTool.sleep");
		assertRefused("$DateTool.class", "$DateTool.class");
		assertRefused("$DateTool.format($date, true).class", "$DateTool.format");
		assertRefused("$I18N.clear()", "$I18N.clear()");
		assertRefused("$I18N.get('a').getClass()", "$I18N.get");
		assertRefused("$I18N.get($password)", "$password");
		assertRefused("$I18N.get('a', 'b')", "$I18N.get");
		assertRefused("$I18N.format('a', $ClassTool)", "$ClassTool");
	}

	@Test
	public void testADoubleQuotedTextThatVelocityWouldFillInIsRefused() {
		assertRefused("$I18N.get(\"$ClassTool.newInstance('x')\")", "double quotes");
		assertRefused("#if($url == \"#set($x = 1)\")a#end", "double quotes");
	}

	@Test
	public void testEveryOtherDirectiveIsRefused() {
		assertRefused("#set($x = $url)", "#set");
		assertRefused("#set($x = $ClassTool.newInstance('a'))$x", "#set");
		assertRefused("#foreach($x in [1..3])$x#end", "#foreach");
		assertRefused("#evaluate('$ClassTool')", "#evaluate");
		assertRefused("#parse('WEB-INF/web.xml')", "#parse");
		assertRefused("#include('context.properties')", "#include");
		assertRefused("#macro(m)x#end #m()", "#macro");
		assertRefused("#define($b)x#end", "#define");
		// LogicalDOC's own directive where it is registered, and a stray #end where it isn't
		assertRefused("#ifnull($url)x#end", "");
		assertRefused("#fff($ClassTool.newInstance('x'))", "#fff");
		assertRefused("#if($url == [1, 2])x#end", MessageText.OTHER);
		assertRefused("#if($url == {'a': 1})x#end", MessageText.OTHER);
		assertRefused("#if($date > 1 + 2)x#end", MessageText.OTHER);
	}

	@Test
	public void testARefusedMacroIsNeverKeptByVelocity() {
		// Velocity keeps a #macro for every later text once a parsed text is set up, so it's refused before that
		assertRefused("#macro(hdkept)$ClassTool.newInstance('x')#end", "#macro");
		assertRefused("$I18N.get(\"#macro(hdquoted)x#end\")", "double quotes");
		assertRefused("#if($url)#macro(hdnested)x#end#end", "#macro");
		for (String name : List.of("hdkept", "hdquoted", "hdnested"))
			assertFalse(name, org.apache.velocity.runtime.RuntimeSingleton.getRuntimeServices().isVelocimacro(name, null));
	}

	@Test
	public void testAWordAfterAHashIsTextOnlyWhereNoMacroWouldHaveIt() {
		// A colour and a character's number
		assertKept("<b style=\"color:#fff;background:#00ff00\">a</b>&#xA0;&#160;b #c0ffee80");
		// Any other word is a macro's call at each send, whenever the macro is made
		assertRefused("<p>Hello</p> #pwn", "#pwn");
		assertRefused("#pwn()", "#pwn");
		assertRefused("#ffff0", "#ffff0");
	}

	@Test
	public void testWhatLogicalDocRefusesAndLogsIsRefusedInWords() {
		assertEquals(List.of(MessageText.NO_RUNTIME), problems("The job has ended. runtime: $date"));
		assertEquals(List.of(MessageText.NO_RUNTIME), problems("See java.lang.Runtime"));
		assertEquals(List.of(MessageText.NO_RUNTIME), problems("$url.getRuntime()"));
		assertKept("The runtime of the job, at run time. Runtime is long.");
	}

	@Test
	public void testTextNestedTooDeepIsRefusedNotAFault() {
		assertEquals(List.of(MessageText.NOT_READ), problems("#if(" + "(".repeat(3900)));
		assertEquals(List.of(MessageText.NOT_READ), problems("#if(" + "(".repeat(1900) + "$url" + ")".repeat(1900) + ")x#end"));
	}

	@Test
	public void testTextVelocityCantReadIsRefused() {
		assertEquals(List.of(MessageText.NOT_READ), problems("#if($error) never closed"));
		assertEquals(List.of(MessageText.NOT_READ), problems("$I18N.get('unclosed"));
	}

	@Test
	public void testTextHealdanCantKeepIsRefused() {
		assertRefused("a\u0000b", "can't keep");
	}

	@Test
	public void testALongPieceIsCutAndProblemsAreFew() {
		String problem = problems("$" + "a".repeat(500)).get(0);
		assertTrue(problem, problem.length() < 200);
		StringBuilder many = new StringBuilder();
		for (int i = 0; i < 30; i++)
			many.append("$bad").append(i).append(' ');
		assertEquals(5, problems(many.toString()).size());
	}
}
