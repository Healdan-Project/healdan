// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.folder.HibernateFolderDAO;
import com.logicaldoc.core.parser.CatchAllParser;
import com.logicaldoc.core.parser.ParserFactory;
import com.logicaldoc.core.parser.TXTParser;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;

/**
 * A normal event is logged as information: a warning means something unusual
 * happened. CE logged a folder's delete, and a file read through its PDF
 * conversion for want of a parser of its own, as warnings.
 */
public class NormalEventsInfoTest extends AbstractCoreTestCase {

    /** Each of the tree delete's lines is info (CE logs the folders' twice) */
    @Test
    public void testAFolderTreesDelete() throws Exception {
        FolderHistory transaction = new FolderHistory();
        transaction.setUser(UserDAO.get().findById(User.USERID_ADMIN, true));

        try (LogCapture log = new LogCapture(HibernateFolderDAO.class)) {
            FolderDAO.get().deleteTree(1200L, PersistentObject.DELETED_CODE_DEFAULT, transaction);

            assertNull(FolderDAO.get().findById(1200L));
            assertTrue(log.getLines().toString(), count(log, "INFO Deleted \\d+ folders in tree test - 1200") > 0);
            assertEquals(log.getLines().toString(), 1,
                    count(log, "INFO Deleted \\d+ folder aliases in tree test - 1200"));
            assertEquals(log.getLines().toString(), 1, count(log, "INFO Deleted \\d+ documents in tree test - 1200"));
            assertNoWarning(log);
        }
    }

    /**
     * A file with no parser of its own is read through its PDF conversion, as
     * CE means it to be: a picture, or a drawing, whose conversion has its text
     */
    @Test
    public void testAFileWithNoParserOfItsOwn() {
        try (LogCapture log = new LogCapture(ParserFactory.class)) {
            for (String extension : List.of("png", "jpg", "odg")) {
                assertTrue(extension, ParserFactory.getParser("picture." + extension) instanceof CatchAllParser);
                assertTrue(log.getLines().toString(),
                        log.getLines().contains("INFO Unable to find a specific parser for extension " + extension));
            }
            assertNoWarning(log);
        }

        try (LogCapture log = new LogCapture(ParserFactory.class)) {
            assertTrue(ParserFactory.getParser("notes.txt") instanceof TXTParser);
            assertEquals(List.of(), log.getLines());
        }
    }

    /** The server's log.xml lets both classes' info through to dms.log */
    @Test
    public void testTheServersLogKeepsTheseLines() throws Exception {
        Document xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(Path.of("..", "logicaldoc-webapp", "src", "main", "resources", "log.xml").toFile());
        NodeList loggers = xml.getElementsByTagName("Logger");
        Map<String, String> levels = new HashMap<>();
        for (int i = 0; i < loggers.getLength(); i++) {
            Element logger = (Element) loggers.item(i);
            levels.put(logger.getAttribute("name"), logger.getAttribute("level"));
        }
        String root = ((Element) xml.getElementsByTagName("Root").item(0)).getAttribute("level");

        for (Class<?> source : List.of(HibernateFolderDAO.class, ParserFactory.class))
            assertEquals(source.getName(), "info", level(levels, root, source.getName()));
    }

    /** The level of a logger's nearest configured ancestor, itself included */
    private static String level(Map<String, String> levels, String root, String name) {
        for (String n = name; !n.isEmpty(); n = n.contains(".") ? n.substring(0, n.lastIndexOf('.')) : "")
            if (levels.containsKey(n))
                return levels.get(n);
        return root;
    }

    private static long count(LogCapture log, String regex) {
        return log.getLines().stream().filter(line -> line.matches(regex)).count();
    }

    private static void assertNoWarning(LogCapture log) {
        assertTrue(log.getLines().toString(), log.getLines().stream().noneMatch(line -> line.startsWith("WARN")));
    }
}
