// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import java.io.File;
import java.util.ArrayList;
import java.util.List;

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
 * Usage: WarGoneServicesTest <the image's web.xml>
 */
public class WarGoneServicesTest {

    public static void main(String[] args) throws Exception {
        File file = new File(args[0]);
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
