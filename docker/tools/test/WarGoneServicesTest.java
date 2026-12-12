// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * The web.xml the image ships maps healdan-core's GoneServicesFilter before every other filter, so WebDAV, CMIS and
 * LogicalDOC's web services answer 404 to a signed-out request too, before Spring Security's Basic sign-in could ask
 * for a password with a 401 (Admin app Stage 2 spec section 9.1). A filter only its annotation registers runs after
 * all of web.xml's, which is why the image's build puts it in web.xml (GoneServicesWebXml). It also checks the class is
 * in the WAR's libraries, under the name web.xml gives it. Running GoneServicesWebXml again changes nothing.
 * The WAR ships none of those services (Healdan-Project/healdan#385): the filter is what keeps their addresses 404
 * for everyone. So it also checks the libraries hold no class of LogicalDOC's webservice, WebDAV, CMIS, Android and
 * iOS plugins, nor of the libraries only they used (OpenCMIS, Jackrabbit, CXF's SOAP front end). Nor of the Dropbox
 * plugin, which the build leaves out too, or Dropbox's SDK, which only it used.
 * Nothing of the Classic Interface ships either (its removal spec, section 8.1): no class of the GUI, SmartGWT or GWT's
 * servlet, in WEB-INF/classes or any library, none of their jars, no page or folder of the GUI's, nothing at the WAR's
 * top but TOP_LEVEL's entries, and the classes that replaced its files (NoWebSockets, SiteFilesServlet) are there.
 * And every address the WAR maps is accounted for: each servlet mapping's URL pattern in the image's web.xml (the plugins' installs' mappings included) and each JSP the WAR serves
 * is one GoneServicesFilter answers (its GONE and MOVED lists, read from the filter in the WAR) or one of KEPT, so an
 * upstream sync that adds an address nobody sorted fails the image's build.
 * Usage: WarGoneServicesTest <the image's web.xml> <the exploded WAR's folder>
 */
public class WarGoneServicesTest {

    /**
     * The addresses the WAR maps that stay, each with its reason. Healdan's own servlets and filters register by
     * annotation, not in web.xml, so they aren't here. An entry the WAR no longer maps fails, so the list stays short.
     */
    static final Map<String, String> KEPT = new LinkedHashMap<>();
    static {
        KEPT.put("/download", "CE's DownloadServlet: the download links in emails LogicalDOC sent (DocTool.downloadUrl)");
        KEPT.put("/download/*", "CE's DownloadServlet, by path");
        KEPT.put("/display", "CE's DisplayServlet: old links, which OldLinkFilter sends to the User app");
        KEPT.put("/display/*", "CE's DisplayServlet, by path (/display/docId/N)");
        KEPT.put("/error.jsp", "web.xml's error page");
    }

    /**
     * What the WAR may hold in its top folder, each with its reason: anything else there is a file or folder Tomcat would
     * serve that nobody sorted, such as one an upstream sync brings. An entry the WAR no longer has fails too.
     */
    static final Map<String, String> TOP_LEVEL = new LinkedHashMap<>();
    static {
        TOP_LEVEL.put("WEB-INF", "the web app's classes, libraries and web.xml, which Tomcat never serves");
        TOP_LEVEL.put("META-INF", "the WAR's manifest, which Tomcat never serves");
        TOP_LEVEL.put("error.jsp", "web.xml's error page (KEPT's /error.jsp)");
    }

    /** The exploded WAR */
    private static Path war;

    /** Each jar of WEB-INF/lib with its class files' names, read once */
    private static final Map<String, List<String>> LIBRARIES = new LinkedHashMap<>();

    public static void main(String[] args) throws Exception {
        File file = new File(args[0]);
        war = Path.of(args[1]);
        Element root = parse(file).getDocumentElement();

        List<Element> mappings = children(root, "filter-mapping");
        Check.isTrue(!mappings.isEmpty(), "web.xml maps no filter");
        if (!mappings.isEmpty()) {
            Element first = mappings.get(0);
            Check.eq(GoneServicesWebXml.NAME, text(first, "filter-name"), "the first filter mapped");
            Check.eq(List.of("/*"), texts(first, "url-pattern"), "its URL patterns");
            Check.eq(List.of("REQUEST", "FORWARD"), texts(first, "dispatcher"), "its dispatchers");
            Check.isTrue(children(first, "servlet-name").isEmpty(), "it names no servlet");
        }
        long mapped = mappings.stream().filter(m -> GoneServicesWebXml.NAME.equals(text(m, "filter-name"))).count();
        Check.eq(1L, mapped, "mappings of " + GoneServicesWebXml.NAME);

        List<Element> filters = children(root, "filter").stream()
                .filter(f -> GoneServicesWebXml.NAME.equals(text(f, "filter-name"))).toList();
        Check.eq(1, filters.size(), "filters named " + GoneServicesWebXml.NAME);
        if (filters.size() == 1) {
            Check.eq(GoneServicesWebXml.NAME, text(filters.get(0), "filter-class"), "its class");
            Check.eq("true", text(filters.get(0), "async-supported"), "its async-supported");
        }

        // The class itself, in healdan-core's jar among the WAR's libraries (not loaded: Tomcat gives the servlet API)
        String classFile = GoneServicesWebXml.NAME.replace('.', '/') + ".class";
        Check.isTrue(WarGoneServicesTest.class.getClassLoader().getResource(classFile) != null,
                classFile + " in the WAR's libraries");

        // None of the removed services' plugins, nor the libraries only they used
        for (String gone : List.of("com/logicaldoc/webservice/WebservicePlugin.class",
                "com/logicaldoc/webdav/WebDAVPlugin.class", "com/logicaldoc/cmis/CmisPlugin.class",
                "com/logicaldoc/android/AndroidPlugin.class", "com/logicaldoc/ios/IOSPlugin.class",
                "org/apache/chemistry/opencmis/commons/PropertyIds.class",
                "org/apache/jackrabbit/webdav/DavException.class", "javax/jcr/Repository.class",
                "org/apache/cxf/jaxws/EndpointImpl.class", "com/logicaldoc/dropbox/DropboxPlugin.class",
                "com/dropbox/core/DbxRequestConfig.class"))
            Check.isTrue(WarGoneServicesTest.class.getClassLoader().getResource(gone) == null,
                    gone + " isn't in the WAR's libraries");

        // Nothing of the Classic Interface is in the WAR (the removal spec's section 8.1)
        assertNoClassUnder("com/logicaldoc/gui/");
        assertNoClassUnder("com/smartgwt/");
        assertNoClass("com/google/gwt/user/server/rpc/RemoteServiceServlet.class");
        assertNoEntry("frontend.jsp", "setup.jsp", "login.jsp", "index.jsp");
        assertNoEntryUnder("frontend/", "login/", "setup/", "sc/", "skin/", "prev/", "fontawesome/");
        assertNoJarNamed("logicaldoc-gui", "smartgwt", "gwt-servlet");
        // Nothing else at the WAR's top, where Tomcat would serve it
        assertOnlyKnownTopLevel();
        // What replaced the GUI's files
        assertClassInLibs("com/logicaldoc/healdan/app/NoWebSockets.class");
        assertClassInLibs("com/logicaldoc/healdan/app/SiteFilesServlet.class");

        // Every address the WAR maps is gone, moved or kept
        assertEveryAddressSorted(root);

        // Again changes nothing: still one filter and one mapping, and still first
        File again = File.createTempFile("web", ".xml");
        try {
            java.nio.file.Files.copy(file.toPath(), again.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            GoneServicesWebXml.main(new String[] { again.getPath() });
            Element twice = parse(again).getDocumentElement();
            List<Element> twiceMappings = children(twice, "filter-mapping");
            Check.eq(mappings.size(), twiceMappings.size(), "filter mappings after a second run");
            Check.eq(children(root, "filter").size(), children(twice, "filter").size(), "filters after a second run");
            Check.eq(GoneServicesWebXml.NAME, text(twiceMappings.get(0), "filter-name"), "first after a second run");
        } finally {
            again.delete();
        }
        Check.done("WarGoneServicesTest");
    }

    /** No class file under the folder, in WEB-INF/classes or in any jar of WEB-INF/lib */
    private static void assertNoClassUnder(String folder) throws IOException {
        Path classes = war.resolve("WEB-INF/classes").resolve(folder);
        if (Files.exists(classes))
            try (Stream<Path> found = Files.walk(classes)) {
                List<String> names = found.filter(f -> f.toString().endsWith(".class"))
                        .map(f -> war.relativize(f).toString()).sorted().toList();
                Check.isTrue(names.isEmpty(), "WEB-INF/classes holds no class under " + folder + ", but has "
                        + names.size() + ", such as " + names.stream().findFirst().orElse(""));
            }
        for (Map.Entry<String, List<String>> jar : libraries().entrySet()) {
            List<String> names = jar.getValue().stream().filter(n -> n.startsWith(folder)).toList();
            Check.isTrue(names.isEmpty(), "WEB-INF/lib/" + jar.getKey() + " holds no class under " + folder
                    + ", but has " + names.size() + ", such as " + names.stream().findFirst().orElse(""));
        }
    }

    /** The class file is in neither WEB-INF/classes nor any jar of WEB-INF/lib */
    private static void assertNoClass(String classFile) throws IOException {
        Check.isTrue(!Files.exists(war.resolve("WEB-INF/classes").resolve(classFile)),
                classFile + " isn't in WEB-INF/classes");
        for (Map.Entry<String, List<String>> jar : libraries().entrySet())
            Check.isTrue(!jar.getValue().contains(classFile),
                    classFile + " isn't in WEB-INF/lib/" + jar.getKey());
    }

    /** No such file or folder in the WAR's top folder, where Tomcat would serve it */
    private static void assertNoEntry(String... names) {
        for (String name : names)
            Check.isTrue(!Files.exists(war.resolve(name)), "the WAR has no " + name);
    }

    /** No such folder in the WAR's top folder */
    private static void assertNoEntryUnder(String... folders) {
        for (String folder : folders)
            Check.isTrue(!Files.exists(war.resolve(folder)), "the WAR has no folder " + folder);
    }

    /** The WAR's top folder holds exactly {@link #TOP_LEVEL}'s entries */
    private static void assertOnlyKnownTopLevel() throws IOException {
        TreeSet<String> found = new TreeSet<>();
        try (Stream<Path> entries = Files.list(war)) {
            entries.forEach(e -> found.add(e.getFileName().toString()));
        }
        for (String entry : found)
            Check.isTrue(TOP_LEVEL.containsKey(entry), "the WAR's top folder has " + entry + ", which Tomcat would "
                    + "serve and nobody sorted: leave it out of the WAR, or add it to WarGoneServicesTest's TOP_LEVEL "
                    + "with its reason (and any address it serves to GoneServicesFilter's lists or KEPT)");
        for (String entry : TOP_LEVEL.keySet())
            Check.isTrue(found.contains(entry), "WarGoneServicesTest's TOP_LEVEL has " + entry
                    + ", which the WAR's top folder no longer holds: take it out");
    }

    /** No jar of WEB-INF/lib whose name starts with any of them */
    private static void assertNoJarNamed(String... prefixes) throws IOException {
        for (String prefix : prefixes)
            for (String jar : libraries().keySet())
                Check.isTrue(!jar.startsWith(prefix), "WEB-INF/lib has no " + prefix + " jar, but has " + jar);
    }

    /** The class file is in a jar of WEB-INF/lib */
    private static void assertClassInLibs(String classFile) throws IOException {
        Check.isTrue(libraries().values().stream().anyMatch(names -> names.contains(classFile)),
                classFile + " is in a jar of WEB-INF/lib");
    }

    /** @return each jar of WEB-INF/lib, by its file name, with the class files it holds */
    private static Map<String, List<String>> libraries() throws IOException {
        if (LIBRARIES.isEmpty())
            try (Stream<Path> jars = Files.list(war.resolve("WEB-INF/lib"))) {
                for (Path path : jars.filter(f -> f.toString().endsWith(".jar")).sorted().toList())
                    try (JarFile jar = new JarFile(path.toFile())) {
                        LIBRARIES.put(path.getFileName().toString(), jar.stream().map(e -> e.getName())
                                .filter(n -> n.endsWith(".class")).toList());
                    }
            }
        return LIBRARIES;
    }

    /**
     * Each servlet mapping's URL pattern in the image's web.xml, and each JSP the WAR serves (outside WEB-INF and
     * META-INF, which Tomcat never serves), is one GoneServicesFilter answers or one of {@link #KEPT}; and each of
     * KEPT is still mapped or served, and isn't one the filter answers.
     */
    private static void assertEveryAddressSorted(Element root) throws Exception {
        TreeSet<String> addresses = new TreeSet<>();
        for (Element mapping : children(root, "servlet-mapping"))
            addresses.addAll(texts(mapping, "url-pattern"));
        try (Stream<Path> files = Files.walk(war)) {
            files.filter(f -> f.toString().endsWith(".jsp")).map(f -> war.relativize(f).toString().replace('\\', '/'))
                    .filter(f -> !f.startsWith("WEB-INF/") && !f.startsWith("META-INF/"))
                    .forEach(f -> addresses.add("/" + f));
        }
        Check.isTrue(addresses.contains("/download"), "web.xml maps /download: " + addresses);

        Filter filter = new Filter();
        for (String address : addresses) {
            boolean answered = filter.answers(address);
            Check.isTrue(answered || KEPT.containsKey(address), "the WAR maps " + address + ", which is neither gone "
                    + "nor kept: add it to GoneServicesFilter's GONE (or MOVED, for a page), or to "
                    + "WarGoneServicesTest's KEPT with its reason");
            Check.isTrue(!(answered && KEPT.containsKey(address)), "WarGoneServicesTest's KEPT has " + address
                    + ", which GoneServicesFilter answers: take it out of one of them");
        }
        for (String kept : KEPT.keySet())
            Check.isTrue(addresses.contains(kept), "WarGoneServicesTest's KEPT has " + kept
                    + ", which the WAR no longer maps or serves: take it out");
    }

    /** GoneServicesFilter's own lists and normalisation, from its class in the WAR's libraries */
    private static final class Filter {

        private final List<String> gone;

        private final List<String> moved;

        private final Method normalised;

        @SuppressWarnings("unchecked")
        Filter() throws Exception {
            Class<?> filter = Class.forName(GoneServicesWebXml.NAME);
            gone = (List<String>) field(filter, "GONE").get(null);
            moved = (List<String>) field(filter, "MOVED").get(null);
            normalised = filter.getDeclaredMethod("normalised", String.class);
            normalised.setAccessible(true);
            Check.isTrue(gone.contains("/frontend") && moved.contains("/frontend.jsp"),
                    "GoneServicesFilter's lists read: " + gone + ", " + moved);
        }

        private static Field field(Class<?> type, String name) throws NoSuchFieldException {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        }

        /**
         * @param pattern a URL pattern: an exact path, a path ending in {@code /*}, an extension ({@code *.x}) or
         *        {@code /}, the default servlet's
         * @return whether the filter answers every address the pattern maps, as an address in {@link #gone} or
         *         {@link #moved} counts with everything under it; never for an extension or the default servlet
         */
        boolean answers(String pattern) throws Exception {
            if (pattern.startsWith("*.") || pattern.equals("/") || pattern.equals("/*") || pattern.isEmpty())
                return false;
            String path = pattern.endsWith("/*") ? pattern.substring(0, pattern.length() - 2) : pattern;
            String normal = (String) normalised.invoke(null, path);
            for (String address : gone)
                if (normal.equals(address) || normal.startsWith(address + "/"))
                    return true;
            for (String address : moved)
                if (normal.equals(address) || normal.startsWith(address + "/"))
                    return true;
            return false;
        }
    }

    private static Document parse(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(file);
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> found = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++)
            if (nodes.item(i).getNodeType() == Node.ELEMENT_NODE && name.equals(nodes.item(i).getLocalName()))
                found.add((Element) nodes.item(i));
        return found;
    }

    private static List<String> texts(Element parent, String name) {
        return children(parent, name).stream().map(e -> e.getTextContent().strip()).toList();
    }

    private static String text(Element parent, String name) {
        List<String> texts = texts(parent, name);
        return texts.isEmpty() ? null : texts.get(0);
    }
}
