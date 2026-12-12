// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import jakarta.servlet.annotation.WebFilter;

/**
 * Every address the WAR maps is in exactly one of the block's lists (user app gaps spec 10.2, 10.3): what the gate
 * closes, what it sends to the app, what stays open, and what's refused to everyone already. The addresses are read from
 * the sources: <code>web.xml</code>'s servlet mappings, the JSPs the WAR serves, the mappings LogicalDOC's plugins add to
 * <code>web.xml</code> at install time, LogicalDOC's web socket endpoints, and the <code>@WebServlet</code> and
 * <code>@WebFilter</code> values of the <code>healdan-*</code> modules. So an address a sync adds fails here until
 * someone classifies it: one that serves the Classic Interface and nothing else closes, any other stays open, and the
 * spec's tables name it either way.
 */
public class ClassicAddressesTest {

	/**
	 * Refused to everyone before the gate: the image's <code>/setup*</code>, the GWT sign-in's retired routes, and
	 * WebDAV, CMIS and LogicalDOC's web services, which healdan-core's <code>GoneServicesFilter</code> answers 404
	 */
	static final List<String> ALREADY_REFUSED = List.of("/setup.jsp", "/setup/*", "/pswrecovery", "/login/login",
			"/login/security", "/login/info", "/services/*", "/webdav/*", "/service/cmis/*");

	/**
	 * Filters mapped to every path, which serve no address of their own: <code>GoneServicesFilter</code> answers
	 * <code>ALREADY_REFUSED</code>'s last three and passes everything else on
	 */
	private static final Set<String> EVERY_PATH_FILTERS = Set.of("GoneServicesFilter.java");

	/** Where LogicalDOC defines <code>addServlet</code> and <code>addServletMapping</code>, whose calls pass variables */
	private static final Set<String> PLUGIN_API = Set.of("LogicalDOCPlugin.java", "WebConfigurator.java");

	/** <code>urlrewrite.xml</code>'s types of <code>to</code> that send the browser on, which the gate then sees */
	private static final Set<String> REDIRECTS = Set.of("redirect", "permanent-redirect", "temporary-redirect");

	/** The repository's root; Maven runs a module's tests in the module's folder */
	private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();

	private static final Pattern LITERAL = Pattern.compile("\"([^\"\\\\]*)\"");

	private static Map<String, List<String>> lists() {
		Map<String, List<String>> lists = new LinkedHashMap<>();
		lists.put("CLOSED", ClassicAddresses.CLOSED);
		lists.put("REDIRECTED", ClassicAddresses.REDIRECTED);
		lists.put("OPEN", ClassicAddresses.OPEN);
		lists.put("ALREADY_REFUSED", ALREADY_REFUSED);
		return lists;
	}

	/** @return the names of the lists that cover the address */
	private static List<String> listsCovering(String address) {
		List<String> names = new ArrayList<>();
		lists().forEach((name, patterns) -> {
			if (patterns.stream().anyMatch(pattern -> ClassicAddresses.covers(pattern, address)))
				names.add(name);
		});
		return names;
	}

	@Test
	public void testEveryAddressIsInExactlyOneList() throws Exception {
		Map<String, Set<String>> found = addresses();
		// Each source was read: a moved file would otherwise leave this test checking nothing
		for (String source : new String[] { "web.xml", "JSP", "plugin", "endpoint", "annotation" })
			assertTrue(source + " found nothing", found.values().stream().flatMap(Set::stream).anyMatch(s -> s.startsWith(source)));
		assertTrue(found.containsKey("/download"));
		assertTrue(found.containsKey("/frontend.jsp"));
		assertTrue(found.containsKey("/wk-event"));
		assertTrue(found.containsKey("/app/*"));

		List<String> wrong = new ArrayList<>();
		found.forEach((address, sources) -> {
			List<String> names = listsCovering(address);
			if (names.size() != 1)
				wrong.add(address + " (from " + sources + ") is in " + (names.isEmpty() ? "no list" : names));
		});
		if (!wrong.isEmpty())
			fail("Classify each in ClassicAddresses and the spec's tables (user app gaps spec 10.3):\n"
					+ String.join("\n", wrong));
	}

	@Test
	public void testTheListsDontOverlap() {
		lists().forEach((name, patterns) -> {
			assertEquals(name + " names a pattern twice", patterns.size(), new TreeSet<>(patterns).size());
			for (String pattern : patterns)
				assertEquals(name + ": " + pattern, List.of(name), listsCovering(pattern));
		});
	}

	@Test
	public void testTheFilterIsMappedToWhatItCloses() {
		List<String> mapped = Arrays.asList(ClassicGateFilter.class.getAnnotation(WebFilter.class).urlPatterns());
		List<String> expected = new ArrayList<>(ClassicAddresses.REDIRECTED);
		expected.addAll(ClassicAddresses.CLOSED);
		assertEquals(new TreeSet<>(expected), new TreeSet<>(mapped));
		assertEquals(expected.size(), mapped.size());
		assertEquals(0, ClassicGateFilter.class.getAnnotation(WebFilter.class).value().length);
	}

	@Test
	public void testCovers() {
		assertTrue(ClassicAddresses.covers("/frontend/*", "/frontend/document"));
		assertTrue(ClassicAddresses.covers("/frontend/*", "/frontend"));
		assertTrue(ClassicAddresses.covers("/frontend/*", "/frontend/*"));
		assertFalse(ClassicAddresses.covers("/frontend/*", "/frontend.jsp"));
		assertFalse(ClassicAddresses.covers("/frontend/*", "/frontendx/a"));
		assertTrue(ClassicAddresses.covers("/echo", "/echo"));
		assertFalse(ClassicAddresses.covers("/echo", "/echo/x"));
		assertTrue(ClassicAddresses.redirected("/mobile/index.html"));
		assertTrue(ClassicAddresses.redirected("/frontend.jsp"));
		assertFalse(ClassicAddresses.redirected("/frontend/document"));
	}

	/** @return every address the sources map, each with where it was found */
	private static Map<String, Set<String>> addresses() throws Exception {
		Map<String, Set<String>> found = new TreeMap<>();
		for (String pattern : webXml())
			add(found, pattern, "web.xml");
		for (String jsp : jsps())
			add(found, jsp, "JSP");
		for (Path source : javaSources("logicaldoc-")) {
			String text = Files.readString(source, StandardCharsets.ISO_8859_1);
			if (!PLUGIN_API.contains(source.getFileName().toString()))
				for (String pattern : pluginMappings(text, source))
					add(found, pattern, "plugin " + ROOT.relativize(source));
			// None today; a sync that adds one is classified like Healdan's
			for (String pattern : annotated(text, source))
				add(found, pattern, "upstream annotation " + ROOT.relativize(source));
			Matcher endpoint = Pattern.compile("@ServerEndpoint\\(\\s*(?:value\\s*=\\s*)?\"([^\"]+)\"").matcher(text);
			while (endpoint.find())
				add(found, endpoint.group(1), "endpoint " + ROOT.relativize(source));
		}
		for (Path source : javaSources("healdan-")) {
			String text = Files.readString(source, StandardCharsets.UTF_8);
			for (String pattern : annotated(text, source))
				if (!("/*".equals(pattern) && EVERY_PATH_FILTERS.contains(source.getFileName().toString())))
					add(found, pattern, "annotation " + ROOT.relativize(source));
		}
		return found;
	}

	private static void add(Map<String, Set<String>> found, String address, String source) {
		found.computeIfAbsent(address, a -> new TreeSet<>()).add(source);
	}

	/** @return the URL patterns of <code>web.xml</code>'s servlet mappings (its filters' patterns are no address) */
	private static List<String> webXml() throws Exception {
		File file = ROOT.resolve("logicaldoc-webapp/src/main/webapp/WEB-INF/web.xml").toFile();
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(false);
		factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		Document xml = factory.newDocumentBuilder().parse(file);
		List<String> patterns = new ArrayList<>();
		NodeList mappings = xml.getElementsByTagName("servlet-mapping");
		for (int i = 0; i < mappings.getLength(); i++) {
			NodeList urls = ((Element) mappings.item(i)).getElementsByTagName("url-pattern");
			for (int j = 0; j < urls.getLength(); j++)
				patterns.add(urls.item(j).getTextContent().trim());
		}
		// Download and Display are all the Classic Interface's removal leaves (its spec, section 6.2)
		assertTrue("web.xml maps no servlet", patterns.size() >= 4);
		return patterns;
	}

	/** @return the JSPs the WAR serves, as addresses: the GWT module's war folder, and each built module's webapp folder */
	private static List<String> jsps() throws IOException {
		List<Path> roots = new ArrayList<>();
		roots.add(ROOT.resolve("logicaldoc-gui/war"));
		modules("logicaldoc-").stream().map(m -> m.resolve("src/main/webapp")).filter(Files::isDirectory)
				.forEach(roots::add);
		List<String> addresses = new ArrayList<>();
		for (Path root : roots) {
			try (Stream<Path> files = Files.walk(root)) {
				files.filter(f -> f.toString().endsWith(".jsp"))
						.map(f -> "/" + root.relativize(f).toString().replace(File.separatorChar, '/'))
						.filter(a -> !a.startsWith("/WEB-INF/")).forEach(addresses::add);
			}
		}
		return addresses;
	}

	/**
	 * @return the folders of the modules the root POM builds whose names start with the prefix. A module the build
	 *         leaves out (WebDAV, CMIS, LogicalDOC's web services and mobile pages, Healdan-Project/healdan#385, and
	 *         Dropbox after them) keeps its folder, but the WAR has none of its addresses
	 */
	private static List<Path> modules(String modulePrefix) throws IOException {
		List<Path> modules = new ArrayList<>();
		Matcher module = Pattern.compile("<module>\\s*([^<\\s]+)\\s*</module>")
				.matcher(Files.readString(ROOT.resolve("pom.xml"), StandardCharsets.UTF_8));
		while (module.find())
			if (module.group(1).startsWith(modulePrefix))
				modules.add(ROOT.resolve(module.group(1)));
		assertFalse("the root POM builds no " + modulePrefix + " module", modules.isEmpty());
		return modules;
	}

	private static List<Path> javaSources(String modulePrefix) throws IOException {
		List<Path> sources = new ArrayList<>();
		for (Path module : modules(modulePrefix)) {
			Path main = module.resolve("src/main/java");
			if (!Files.isDirectory(main))
				continue;
			try (Stream<Path> files = Files.walk(main)) {
				files.filter(f -> f.toString().endsWith(".java")).forEach(sources::add);
			}
		}
		assertFalse(modulePrefix + " has no sources", sources.isEmpty());
		return sources;
	}

	/** @return the paths a LogicalDOC plugin's <code>addServlet</code> and <code>addServletMapping</code> calls map */
	static List<String> pluginMappings(String text, Path source) {
		List<String> patterns = new ArrayList<>();
		Matcher call = Pattern.compile("\\baddServlet(Mapping)?\\(([^;{]*)\\)\\s*;").matcher(text);
		while (call.find()) {
			List<String> arguments = arguments(call.group(2));
			String mapping;
			if (call.group(1) != null)
				// addServletMapping(name, pattern)
				mapping = arguments.get(arguments.size() - 1);
			else if (arguments.size() < 3 || (arguments.size() == 3 && !arguments.get(1).matches("[\\w.]+\\.class")
					&& arguments.get(2).matches("\\d+")))
				// WebConfigurator's addServlet(name, className[, loadOnStartup]) maps nothing
				continue;
			else
				// LogicalDOCPlugin's addServlet(name, servletClass, pattern[, loadOnStartup]), the class given as
				// Servlet.class or held in a variable
				mapping = arguments.get(2);
			Matcher literal = LITERAL.matcher(mapping);
			assertTrue(source + ": a servlet mapped to " + mapping + ", which this test can't read. Find the "
					+ "address it maps, classify it in ClassicAddresses and the spec's tables (user app gaps spec "
					+ "10.3), and teach ClassicAddressesTest to read it",
					literal.matches() && literal.group(1).startsWith("/"));
			patterns.add(literal.group(1));
		}
		return patterns;
	}

	/** @return a call's arguments, split at the commas outside parentheses, braces and string literals */
	private static List<String> arguments(String list) {
		List<String> arguments = new ArrayList<>();
		int depth = 0;
		boolean quoted = false;
		StringBuilder current = new StringBuilder();
		for (char c : list.toCharArray()) {
			if (c == '"')
				quoted = !quoted;
			else if (!quoted && (c == '(' || c == '{'))
				depth++;
			else if (!quoted && (c == ')' || c == '}'))
				depth--;
			else if (!quoted && depth == 0 && c == ',') {
				arguments.add(current.toString().trim());
				current.setLength(0);
				continue;
			}
			current.append(c);
		}
		arguments.add(current.toString().trim());
		return arguments;
	}

	/**
	 * The gate sees what the browser asks for (<code>REQUEST</code> dispatches), so a rule in LogicalDOC's
	 * <code>urlrewrite.xml</code> that forwards inside the server could reach the Classic Interface past it. Every rule
	 * sends the browser on instead, to an address the gate then judges.
	 */
	@Test
	public void testUrlRewriteOnlyRedirects() throws Exception {
		File file = ROOT.resolve("logicaldoc-webapp/src/main/webapp/WEB-INF/urlrewrite.xml").toFile();
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		Document xml = factory.newDocumentBuilder().parse(file);
		NodeList targets = xml.getElementsByTagName("to");
		assertTrue("urlrewrite.xml has no rule", targets.getLength() > 0);
		for (int i = 0; i < targets.getLength(); i++) {
			Element to = (Element) targets.item(i);
			// UrlRewriteFilter's default type is forward
			String type = to.getAttribute("type").isEmpty() ? "forward" : to.getAttribute("type");
			assertTrue("urlrewrite.xml's rule to " + to.getTextContent().trim() + " is a " + type + ", which the "
					+ "gate doesn't see: make it a redirect, or map ClassicGateFilter for that dispatch too",
					REDIRECTS.contains(type));
		}
		assertEquals("urlrewrite.xml has a class-rule, which can forward: check it against the gate", 0,
				xml.getElementsByTagName("class-rule").getLength());
	}

	/**
	 * @return the URL patterns of each <code>@WebServlet</code> and <code>@WebFilter</code> in a source, which must be
	 *         string literals, so this test can read them
	 */
	static List<String> annotated(String text, Path source) {
		List<String> patterns = new ArrayList<>();
		Matcher annotation = Pattern.compile("@Web(?:Servlet|Filter)\\(").matcher(text);
		while (annotation.find()) {
			String arguments = inside(text, annotation.end(), source);
			// Only the annotation's own elements count, never those of one nested in it, such as @WebInitParam's value
			String expression = arguments;
			boolean named = false;
			boolean patterned = false;
			for (String element : arguments(arguments)) {
				Matcher name = Pattern.compile("(?s)(\\w+)\\s*=\\s*(.*)").matcher(element);
				if (!name.matches())
					continue;
				named = true;
				if (name.group(1).equals("urlPatterns") || name.group(1).equals("value")) {
					expression = name.group(2);
					patterned = true;
				}
			}
			assertFalse(source + ": an annotation with named elements but no urlPatterns or value",
					named && !patterned);
			assertTrue(source + ": write its URL patterns as string literals, so ClassicAddressesTest reads them (in "
					+ "an upstream file, which Healdan doesn't edit, teach this test to read it instead): " + expression,
					expression.trim().matches("(?s)\\{?\\s*\"[^\"]*\"(\\s*,\\s*\"[^\"]*\")*\\s*,?\\s*\\}?"));
			Matcher literal = LITERAL.matcher(expression);
			while (literal.find())
				patterns.add(literal.group(1));
		}
		return patterns;
	}

	/**
	 * @param from the index just after an annotation's opening parenthesis
	 * @return what the annotation holds, up to its own closing parenthesis, counting nested parentheses and string
	 *         literals, so an annotation after it is never taken in
	 */
	private static String inside(String text, int from, Path source) {
		int depth = 1;
		boolean quoted = false;
		for (int i = from; i < text.length(); i++) {
			char c = text.charAt(i);
			if (quoted && c == '\\')
				i++;
			else if (c == '"')
				quoted = !quoted;
			else if (!quoted && c == '(')
				depth++;
			else if (!quoted && c == ')' && --depth == 0)
				return text.substring(from, i);
		}
		fail(source + ": an annotation this test can't read, as its parentheses don't close");
		return null;
	}

	@Test
	public void testReadsTheSourcesForms() {
		Path here = Path.of("X.java");
		assertEquals(List.of("/frontend/dropbox", "/data/dropbox.xml", "/webdav/*"),
				pluginMappings("addServlet(\"DropboxService\", DropboxServiceImpl.class, \"/frontend/dropbox\");\n"
						+ "addServlet(\"DropboxData\", DropboxDataServlet.class, \"/data/dropbox.xml\");\n"
						+ "config.addServlet(SERVLET_NAME, WebdavServlet.class.getName(), 4);\n"
						+ "config.addServletInitParam(SERVLET_NAME, \"resource-path-prefix\", \"/webdav\", null);\n"
						+ "config.addServletMapping(SERVLET_NAME, \"/webdav/*\");", here));
		// A mapping this test can't read fails, naming what to do
		for (String call : new String[] { "addServlet(\"X\", X.class, MAPPING);",
				"addServlet(\"X\", X.class, \"x\");", "config.addServletMapping(NAME, PATH);",
				"addServlet(\"X\", X.class, \"/a\" + B, 4);" }) {
			try {
				pluginMappings(call, here);
				fail(call);
			} catch (AssertionError expected) {
				assertTrue(call, expected.getMessage().contains("classify it in ClassicAddresses"));
			}
		}
		assertEquals(List.of("/a"), pluginMappings("addServlet(\"X\", X.class, \"/a\", 4);", here));
		// A servlet's class held in a variable still maps its address, and a mapping this test can't read still fails
		assertEquals(List.of("/foo", "/bar"), pluginMappings("addServlet(\"Foo\", servletClass, \"/foo\");\n"
				+ "addServlet(\"Bar\", classes.get(0), \"/bar\", 4);", here));
		try {
			pluginMappings("addServlet(\"Foo\", servletClass, MAPPING);", here);
			fail("A mapping in a constant is no literal");
		} catch (AssertionError expected) {
			assertTrue(expected.getMessage().contains("classify it in ClassicAddresses"));
		}
		assertEquals(List.of("/api/*"), annotated("@WebServlet(urlPatterns = \"/api/*\", loadOnStartup = 2, "
				+ "initParams = @WebInitParam(name = \"hide\", value = \"true\"))\npublic class A {}", here));
		assertEquals(List.of("/a", "/b"), annotated("@WebFilter({ \"/a\", \"/b\" })\npublic class A {}", here));
		assertEquals(List.of("/a"), annotated("@WebServlet(\"/a\")\npublic class A {}", here));
		// A nested annotation's value is never the address, wherever it comes
		assertEquals(List.of("/real"), annotated("@WebServlet(name = \"x\", initParams = @WebInitParam(name = \"a\", "
				+ "value = \"b\"), urlPatterns = \"/real\")\npublic class A {}", here));
		// Nor is an annotation that follows it
		assertEquals(List.of("/x", "/y"), annotated("@WebServlet(\"/x\")\n@SuppressWarnings(\"serial\")\npublic class A {}\n"
				+ "@WebFilter(urlPatterns = { \"/y\" })\n@MultipartConfig(maxFileSize = 10)\nfinal class B {}", here));
		try {
			annotated("@WebFilter(servletNames = \"X\")\npublic class A {}", here);
			fail("No urlPatterns");
		} catch (AssertionError expected) {
			assertTrue(expected.getMessage().contains("no urlPatterns or value"));
		}
		try {
			annotated("@WebFilter(urlPatterns = { OldLink.DISPLAY, \"/a\" })\npublic class A {}", here);
			fail("A constant is no literal");
		} catch (AssertionError expected) {
			assertTrue(expected.getMessage().contains("string literals"));
		}
	}
}
