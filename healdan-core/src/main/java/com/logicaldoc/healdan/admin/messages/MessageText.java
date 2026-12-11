// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.messages;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.velocity.Template;
import org.apache.velocity.VelocityContext;
import org.apache.velocity.context.InternalContextAdapterImpl;
import org.apache.velocity.runtime.RuntimeServices;
import org.apache.velocity.runtime.RuntimeSingleton;
import org.apache.velocity.runtime.parser.node.ASTDirective;
import org.apache.velocity.runtime.parser.node.ASTIdentifier;
import org.apache.velocity.runtime.parser.node.ASTMethod;
import org.apache.velocity.runtime.parser.node.ASTReference;
import org.apache.velocity.runtime.parser.node.ASTStringLiteral;
import org.apache.velocity.runtime.parser.node.Node;
import org.apache.velocity.runtime.parser.node.SimpleNode;

import com.logicaldoc.core.automation.Automation;
import com.logicaldoc.healdan.util.StorableText;

/**
 * Checks the text of an email message before Healdan keeps it or makes a preview from it (issue #373). LogicalDOC
 * writes a message from its template with Velocity, and gives every template its automation tools, which read and
 * write documents, call other servers and load any class: text an administrator types in the Admin app would
 * otherwise run on the server with all of that. So a message's text may hold only:
 * <ul>
 * <li>the message's own values, each exactly as listed ({@code $user.fullName}), and no other property of them;</li>
 * <li>a translated word or sentence, {@code $I18N.get('key')} and {@code $I18N.format('key', value, ...)};</li>
 * <li>a date or a length of time written out, through {@link #DATE_METHODS} of {@code $DateTool};</li>
 * <li>{@code #if}, {@code #elseif}, {@code #else} and {@code #end}, comparing those.</li>
 * </ul>
 * The text is read with Velocity's own parser, the one that will run it, and every part of what it finds has to be on
 * the list: anything else, known or not, is refused. A refusal names what isn't allowed, as it was typed.
 * <p>
 * Velocity keeps a {@code #macro} for every later text of the server the moment a parsed text is set up
 * ({@code init}), so a text that holds one, bare or inside a double-quoted text, is refused before that
 * ({@link #refusedUnread}). A {@code #} before a word is a call of the macro of that name at each send, whenever the
 * macro was made, so only a word no macro would have is plain text: a colour or a character's number
 * ({@link #NOT_A_MACRO}).
 */
final class MessageText {

	/** {@code $DateTool}'s methods a message can call: each only writes a date, or a length of time, as text */
	static final Set<String> DATE_METHODS = Set.of("format", "formatDate", "formatDateShort", "formatDateLong",
			"printDuration");

	/** The tool that gives a translated word */
	private static final String WORDS = "I18N";

	/** The tool that writes a date */
	private static final String DATES = "DateTool";

	/** How many arguments {@code $I18N.get} and {@code $I18N.format} take */
	private static final Map<String, int[]> WORD_METHODS = Map.of("get", new int[] { 1, 1 }, "format",
			new int[] { 2, 6 });

	/** The parts of a parsed text that only hold other parts, or plain text */
	private static final Set<String> PLAIN = Set.of("ASTprocess", "ASTBlock", "ASTText", "ASTEscape",
			"ASTEscapedDirective", "ASTComment", "ASTTextblock", "ASTIfStatement", "ASTElseStatement",
			"ASTElseIfStatement", "ASTExpression", "ASTAndNode", "ASTOrNode", "ASTNotNode", "ASTEQNode", "ASTNENode",
			"ASTLTNode", "ASTGTNode", "ASTLENode", "ASTGENode", "ASTIntegerLiteral", "ASTFloatingPointLiteral",
			"ASTTrue", "ASTFalse");

	/** The longest piece of the text a refusal quotes */
	private static final int MAX_QUOTED = 60;

	/** The most problems a refusal lists */
	private static final int MAX_PROBLEMS = 5;

	static final String NOT_READ = "Healdan can't read this as a message. Check that each #if has its #end, and "
			+ "that every bracket and quote is closed.";

	static final String OTHER = "A message can't use lists, maps, ranges or arithmetic.";

	/** What LogicalDOC's {@code Automation} refuses anywhere in a text, and logs as an error ({@code forbidRuntimeUsage}) */
	private static final Pattern RUNTIME = Pattern.compile("java\\.lang\\.Runtime|\\.\\s*(getRuntime|runtime)");

	static final String NO_RUNTIME = "A message can't hold java.lang.Runtime, or the word runtime or getRuntime "
			+ "straight after a full stop: LogicalDOC refuses any text that does. Word that part another way.";

	/** A word after a {@code #} that is plain text: a colour, as in a style, or a character's number ({@code &#xA0;}) */
	private static final Pattern NOT_A_MACRO = Pattern
			.compile("[0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8}|x[0-9a-fA-F]{1,6}");

	private static final String NO_DIRECTIVE = "A message can't use #%s. It can use #if, #elseif, #else and #end.";

	private static final String NO_QUOTES = "A message can't use a $ or a # inside double quotes: %s. Use single quotes.";

	private MessageText() {
	}

	/**
	 * @param text a subject or a body
	 * @param paths the values the message can use, each without its {@code $}
	 * @return a sentence for each thing in the text a message can't hold, {@link #MAX_PROBLEMS} at most and each once;
	 *         empty for text Healdan keeps
	 */
	static List<String> problems(String text, Set<String> paths) {
		if (text == null || text.isEmpty())
			return List.of();
		if (!StorableText.holds(text))
			return List.of("The text holds " + StorableText.CANT_KEEP + ".");
		if (RUNTIME.matcher(text).find())
			return List.of(NO_RUNTIME);
		SimpleNode root;
		Set<String> problems = new LinkedHashSet<>();
		try {
			Automation.initialize();
			Template template = new Template();
			template.setName("healdan-message");
			root = RuntimeSingleton.parse(new StringReader(text), template);
			// Before init, which would keep a #macro of the text for every text of the server
			refusedUnread(root, problems);
			if (problems.isEmpty())
				root.init(new InternalContextAdapterImpl(new VelocityContext()), RuntimeSingleton.getRuntimeServices());
		} catch (Exception | Error e) {
			/*
			 * Velocity's parser throws its own errors for text it can't split into tokens, and runs out of stack on
			 * text nested too deep
			 */
			if (e instanceof VirtualMachineError fatal && !(e instanceof StackOverflowError))
				throw fatal;
			return List.of(NOT_READ);
		}
		if (problems.isEmpty())
			check(root, paths, problems);
		return new ArrayList<>(problems).subList(0, Math.min(problems.size(), MAX_PROBLEMS));
	}

	/**
	 * Finds what setting the parsed text up would keep in Velocity for good: a {@code #macro}, and a double-quoted
	 * text Velocity would fill in, which is parsed and set up in its turn. Reads only what the parser left.
	 */
	private static void refusedUnread(Node node, Set<String> problems) {
		if (node instanceof ASTDirective directive && "macro".equals(directive.getDirectiveName()))
			problems.add(NO_DIRECTIVE.formatted("macro"));
		if (node instanceof ASTStringLiteral && node.getFirstToken() != null) {
			String image = node.getFirstToken().image;
			if (image != null && image.startsWith("\"") && (image.indexOf('$') >= 0 || image.indexOf('#') >= 0))
				problems.add(NO_QUOTES.formatted(quoted(image)));
		}
		for (int i = 0; i < node.jjtGetNumChildren(); i++)
			refusedUnread(node.jjtGetChild(i), problems);
	}

	private static void check(Node node, Set<String> paths, Set<String> problems) {
		String kind = node.getClass().getSimpleName();
		if (node instanceof ASTReference reference) {
			checkReference(reference, paths, problems);
			return;
		}
		if (node instanceof ASTStringLiteral literal) {
			// Velocity fills in a double-quoted text's references itself, past this check
			String image = literal.literal();
			if (image.startsWith("\"") && (image.indexOf('$') >= 0 || image.indexOf('#') >= 0))
				problems.add(NO_QUOTES.formatted(quoted(image)));
			return;
		}
		if (node instanceof ASTDirective directive) {
			/*
			 * A # before a word is a call of the macro of that name, looked up at each send, and plain text only
			 * while there is none. So only a word no macro would have is kept: a colour in a style, such as #fff, or
			 * a character's number, and not while a macro has it.
			 */
			String name = directive.getDirectiveName();
			RuntimeServices velocity = RuntimeSingleton.getRuntimeServices();
			if (name != null && NOT_A_MACRO.matcher(name).matches() && directive.jjtGetNumChildren() == 0
					&& velocity.getDirective(name) == null && !velocity.isVelocimacro(name, null))
				return;
			problems.add(NO_DIRECTIVE.formatted(cut(directive.getDirectiveName())));
			return;
		}
		if ("ASTSetDirective".equals(kind)) {
			problems.add("A message can't use #set. It can use #if, #elseif, #else and #end.");
			return;
		}
		if (!PLAIN.contains(kind)) {
			// Lists, maps, ranges and arithmetic: Velocity keeps no text for some of them once read
			problems.add(OTHER);
			return;
		}
		for (int i = 0; i < node.jjtGetNumChildren(); i++)
			check(node.jjtGetChild(i), paths, problems);
	}

	private static void checkReference(ASTReference reference, Set<String> paths, Set<String> problems) {
		String root = reference.getRootString();
		int parts = reference.jjtGetNumChildren();
		if ((WORDS.equals(root) || DATES.equals(root)) && parts == 1
				&& reference.jjtGetChild(0) instanceof ASTMethod method) {
			String name = method.getMethodName();
			// A method's first child is its name; the rest are what it's given
			int given = method.jjtGetNumChildren() - 1;
			int[] takes = WORDS.equals(root) ? WORD_METHODS.get(name)
					: DATE_METHODS.contains(name) ? new int[] { 1, 3 } : null;
			if (takes == null || given < takes[0] || given > takes[1]) {
				problems.add(notAllowed(reference));
				return;
			}
			for (int i = 1; i < method.jjtGetNumChildren(); i++)
				check(method.jjtGetChild(i), paths, problems);
			return;
		}
		StringBuilder path = new StringBuilder(root == null ? "" : root);
		for (int i = 0; i < parts; i++) {
			if (!(reference.jjtGetChild(i) instanceof ASTIdentifier identifier)) {
				problems.add(notAllowed(reference));
				return;
			}
			path.append('.').append(identifier.getIdentifier());
		}
		if (!paths.contains(path.toString()))
			problems.add(notAllowed(reference));
	}

	private static String notAllowed(ASTReference reference) {
		return "%s isn't one of the values this message can use.".formatted(quoted(reference.literal()));
	}

	private static String quoted(String text) {
		return cut(text == null ? "" : text.strip().replaceAll("\\s+", " "));
	}

	private static String cut(String text) {
		String shown = text == null ? "" : text;
		return shown.length() <= MAX_QUOTED ? shown : StorableText.cut(shown, MAX_QUOTED) + "...";
	}
}
