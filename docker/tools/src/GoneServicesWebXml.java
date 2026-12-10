// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Puts healdan-core's GoneServicesFilter first in the web.xml the image ships, ahead of every filter web.xml names
 * (Admin app Stage 2 spec section 9.1). The container runs filters in the order of web.xml's mappings, and those a
 * class's annotation registers after them all, so without this Spring Security, one of web.xml's, would answer a
 * signed-out request to WebDAV, CMIS or the web services 401 and ask for a password, where everyone should get 404.
 * The filter keeps its annotation, which names it by its class too, so Tomcat takes this declaration for it rather
 * than add a second. Any earlier declaration or mapping of it is replaced, so running it twice changes nothing.
 * build.sh runs it on the web.xml the plugins' installs edited; WarGoneServicesTest checks the result.
 * Usage: GoneServicesWebXml <web.xml>
 */
public class GoneServicesWebXml {

    /** The filter's class, and its name, as its annotation names it */
    static final String NAME = "com.logicaldoc.healdan.web.GoneServicesFilter";

    public static void main(String[] args) throws Exception {
        File file = new File(args[0]);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document document = factory.newDocumentBuilder().parse(file);
        Element root = document.getDocumentElement();
        String ns = root.getNamespaceURI();

        // Earlier ones of this filter go, with the whitespace before them
        for (Element old : children(root, "filter", "filter-mapping"))
            if (NAME.equals(childText(old, "filter-name"))) {
                Node before = old.getPreviousSibling();
                if (before != null && before.getNodeType() == Node.TEXT_NODE && before.getTextContent().isBlank())
                    root.removeChild(before);
                root.removeChild(old);
            }

        Element filter = element(document, ns, "filter");
        filter.appendChild(text(document, ns, "filter-name", NAME));
        filter.appendChild(text(document, ns, "filter-class", NAME));
        filter.appendChild(text(document, ns, "async-supported", "true"));
        insertFirst(root, filter, "filter");

        Element mapping = element(document, ns, "filter-mapping");
        mapping.appendChild(text(document, ns, "filter-name", NAME));
        mapping.appendChild(text(document, ns, "url-pattern", "/*"));
        mapping.appendChild(text(document, ns, "dispatcher", "REQUEST"));
        mapping.appendChild(text(document, ns, "dispatcher", "FORWARD"));
        insertFirst(root, mapping, "filter-mapping");

        TransformerFactory transformers = TransformerFactory.newInstance();
        transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        Transformer transformer = transformers.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.transform(new DOMSource(document), new StreamResult(file));
        System.out.println("put " + NAME + " first in " + file);
    }

    /** Puts the element before the first child of that name, or at the end when there's none */
    private static void insertFirst(Element root, Element element, String name) {
        List<Element> same = children(root, name);
        Document document = root.getOwnerDocument();
        if (same.isEmpty()) {
            root.appendChild(document.createTextNode("  "));
            root.appendChild(element);
            root.appendChild(document.createTextNode("\n"));
            return;
        }
        root.insertBefore(element, same.get(0));
        root.insertBefore(document.createTextNode("\n  "), same.get(0));
    }

    private static Element element(Document document, String ns, String name) {
        return document.createElementNS(ns, name);
    }

    private static Element text(Document document, String ns, String name, String value) {
        Element element = element(document, ns, name);
        element.setTextContent(value);
        return element;
    }

    private static List<Element> children(Element parent, String... names) {
        List<Element> found = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE)
                for (String name : names)
                    if (name.equals(node.getLocalName()))
                        found.add((Element) node);
        }
        return found;
    }

    private static String childText(Element parent, String name) {
        List<Element> found = children(parent, name);
        return found.isEmpty() ? null : found.get(0).getTextContent().strip();
    }
}
