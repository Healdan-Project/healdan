// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.logs;

import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.ConfigurationSource;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * The levels the logging configuration's file gives, {@code log.xml} on the server: what each logger shipped as,
 * before any Detail Level. Read from the file the live configuration came from, as it is on disk now, with no
 * Log4j object made from it, so that nothing it names (an appender's file) is opened. Element and attribute names
 * are taken in any case, as Log4j takes them; a level Log4j can't read as written, such as a {@code ${...}}
 * reference, is taken as none, so the logger inherits.
 */
final class ShippedLevels {

	/** Log4j's level for a root that gives none */
	private static final Level ROOT_DEFAULT = Level.ERROR;

	/** Each logger the file names, and its own level, null for none */
	private final Map<String, Level> own;

	/** The root's level */
	private final Level root;

	/** Whether the file was read */
	private final boolean read;

	private ShippedLevels(Map<String, Level> own, Level root, boolean read) {
		this.own = own;
		this.root = root;
		this.read = read;
	}

	/**
	 * @param config a live configuration
	 * @return the levels its file gives; none, and the root at Error, when it can't be read
	 */
	static ShippedLevels of(Configuration config) {
		try (InputStream in = open(config.getConfigurationSource())) {
			if (in == null)
				return new ShippedLevels(Map.of(), ROOT_DEFAULT, false);
			return parse(in);
		} catch (Exception e) {
			return new ShippedLevels(Map.of(), ROOT_DEFAULT, false);
		}
	}

	private static InputStream open(ConfigurationSource source) throws Exception {
		if (source == null)
			return null;
		File file = source.getFile();
		if (file != null)
			return Files.newInputStream(file.toPath());
		URI uri = source.getURI();
		if (uri != null && "file".equals(uri.getScheme()))
			return Files.newInputStream(Path.of(uri));
		if (uri != null && "jar".equals(uri.getScheme()))
			return uri.toURL().openStream();
		return null;
	}

	private static ShippedLevels parse(InputStream in) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		factory.setXIncludeAware(false);
		factory.setExpandEntityReferences(false);
		DocumentBuilder builder = factory.newDocumentBuilder();
		Element configuration = builder.parse(in).getDocumentElement();
		Map<String, Level> own = new HashMap<>();
		Level root = ROOT_DEFAULT;
		for (Element loggers : children(configuration, "loggers"))
			for (Element logger : children(loggers, null)) {
				String tag = logger.getTagName().toLowerCase(Locale.ROOT);
				if (tag.equals("root") || tag.equals("asyncroot")) {
					Level level = level(logger);
					root = level != null ? level : ROOT_DEFAULT;
				} else if (tag.equals("logger") || tag.equals("asynclogger")) {
					String name = attribute(logger, "name");
					if (name != null)
						own.put(name, level(logger));
				}
			}
		return new ShippedLevels(own, root, true);
	}

	/** @return the element's child elements with the tag, in any case; all of them for null */
	private static Iterable<Element> children(Element parent, String tag) {
		NodeList nodes = parent.getChildNodes();
		List<Element> found = new ArrayList<>();
		for (int i = 0; i < nodes.getLength(); i++)
			if (nodes.item(i).getNodeType() == Node.ELEMENT_NODE) {
				Element element = (Element) nodes.item(i);
				if (tag == null || element.getTagName().equalsIgnoreCase(tag))
					found.add(element);
			}
		return found;
	}

	private static String attribute(Element element, String name) {
		var attributes = element.getAttributes();
		for (int i = 0; i < attributes.getLength(); i++)
			if (attributes.item(i).getNodeName().equalsIgnoreCase(name))
				return attributes.item(i).getNodeValue().strip();
		return null;
	}

	private static Level level(Element logger) {
		String value = attribute(logger, "level");
		return value == null || value.isEmpty() ? null : Level.toLevel(value, null);
	}

	/**
	 * @return whether the file was read; when not, every logger reads as shipped at the root's Error
	 */
	boolean read() {
		return read;
	}

	/**
	 * @param logger a logger's name
	 * @return whether the file names the logger itself
	 */
	boolean names(String logger) {
		return own.containsKey(logger);
	}

	/**
	 * @param logger a logger the file names
	 * @return its own level as the file gives it, null for none (it inherits)
	 */
	Level own(String logger) {
		return own.get(logger);
	}

	/**
	 * @param logger a logger's name
	 * @return the level the file gives it: its own, else that of the nearest package above it the file names with
	 *         one, else the root's
	 */
	Level level(String logger) {
		String name = logger;
		while (true) {
			Level level = own.get(name);
			if (level != null)
				return level;
			int dot = name.lastIndexOf('.');
			if (dot < 0)
				return root;
			name = name.substring(0, dot);
		}
	}
}
