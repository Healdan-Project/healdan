// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.logging.log4j.Level;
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
import com.logicaldoc.core.security.authentication.AuthenticationChain;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.util.spring.Context;

/**
 * A normal event is logged as information: a warning means something unusual
 * happened. CE logged a folder's delete, and a file read through its PDF
 * conversion for want of a parser of its own, as warnings, and signing in as
 * another account as an error, whether allowed or refused.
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
     * Applying a folder's rights to its subfolders counts the rights it
     * removed, where CE gave the count of folders it pointed at the top one's
     */
    @Test
    public void testAppliedRightsCountTheRightsRemoved() throws Exception {
        FolderDAO dao = FolderDAO.get();
        String below = dao.findFolderIdInTree(1200L, true).stream().filter(id -> id != 1200L).map(String::valueOf)
                .collect(Collectors.joining(","));
        int folders = dao.queryForInt("select count(*) from ld_folder where ld_id in (%s)".formatted(below));
        int rights = dao.queryForInt("select count(*) from ld_folder_acl where ld_folderid in (%s)".formatted(below));
        assertNotEquals("the fixture tells the two counts apart", folders, rights);

        FolderHistory transaction = new FolderHistory();
        transaction.setUser(UserDAO.get().findById(User.USERID_ADMIN, true));
        transaction.setSessionId("test-session");
        try (LogCapture log = new LogCapture(HibernateFolderDAO.class)) {
            dao.applySecurityToTree(1200L, transaction);

            assertTrue(log.getLines().toString(),
                    log.getLines().contains("WARN Removed %d specific rights in tree 1200".formatted(rights)));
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

    /** Signing in as another account, as that account allows, is info */
    @Test
    public void testAnAllowedImpersonation() throws Exception {
        UserDAO.get().jdbcUpdate("insert into ld_impersonator(ld_userid, ld_username) values (2, 'admin')");

        try (LogCapture log = new LogCapture(AuthenticationChain.class)) {
            User user = Context.get(AuthenticationChain.class).authenticate("admin>boss", "admin");

            assertEquals("boss", user.getUsername());
            assertEquals("admin", user.getImpersonator());
            assertTrue(log.getLines().toString(), log.getLines().contains("INFO User admin impersonates boss"));
            assertNoWarning(log);
        }
    }

    /**
     * Signing in as another account that doesn't allow it is refused, and a
     * warning, as a failed sign-in is, not an error: the Admin app's Errors
     * screen catches every error the server logs
     */
    @Test
    public void testARefusedImpersonation() throws Exception {
        try (LogCapture log = new LogCapture(AuthenticationChain.class)) {
            assertNull(Context.get(AuthenticationChain.class).authenticate("admin>boss", "admin"));

            assertTrue(log.getLines().toString(),
                    log.getLines().contains("WARN User admin not allowed to impersonate boss"));
            assertTrue(log.getLines().toString(),
                    log.getLines().stream().noneMatch(line -> level(line).isMoreSpecificThan(Level.ERROR)));
        }
    }

    /**
     * The server's log.xml lets these classes' info through to dms.log: the
     * nearest configured logger lets info through, and each logger up to the
     * root passes it on, as the root writes dms.log
     */
    @Test
    public void testTheServersLogKeepsTheseLines() throws Exception {
        Document xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(Path.of("..", "logicaldoc-webapp", "src", "main", "resources", "log.xml").toFile());
        NodeList loggers = xml.getElementsByTagName("Logger");
        Map<String, Element> configured = new HashMap<>();
        for (int i = 0; i < loggers.getLength(); i++) {
            Element logger = (Element) loggers.item(i);
            configured.put(logger.getAttribute("name"), logger);
        }
        Element root = (Element) xml.getElementsByTagName("Root").item(0);
        assertTrue("the root writes dms.log", refs(root).contains("DMS"));

        for (Class<?> source : List.of(HibernateFolderDAO.class, ParserFactory.class, AuthenticationChain.class)) {
            String level = null;
            for (String n = source.getName(); !n.isEmpty();
                    n = n.contains(".") ? n.substring(0, n.lastIndexOf('.')) : "") {
                Element logger = configured.get(n);
                if (logger == null)
                    continue;
                if (level == null)
                    level = logger.getAttribute("level");
                assertTrue(n + " passes " + source.getName() + "'s lines on to the root, or writes dms.log itself",
                        !"false".equalsIgnoreCase(logger.getAttribute("additivity")) || refs(logger).contains("DMS"));
                if ("false".equalsIgnoreCase(logger.getAttribute("additivity")))
                    break;
            }
            if (level == null)
                level = root.getAttribute("level");
            assertTrue(source.getName() + " at " + level,
                    Level.toLevel(level, Level.OFF).isLessSpecificThan(Level.INFO));
        }
    }

    /** The appenders a logger names */
    private static List<String> refs(Element logger) {
        NodeList refs = logger.getElementsByTagName("AppenderRef");
        List<String> names = new ArrayList<>();
        for (int i = 0; i < refs.getLength(); i++)
            names.add(((Element) refs.item(i)).getAttribute("ref"));
        return names;
    }

    private static long count(LogCapture log, String regex) {
        return log.getLines().stream().filter(line -> line.matches(regex)).count();
    }

    /** Nothing at warn or above: no WARN, ERROR or FATAL */
    private static void assertNoWarning(LogCapture log) {
        assertTrue(log.getLines().toString(),
                log.getLines().stream().noneMatch(line -> level(line).isMoreSpecificThan(Level.WARN)));
    }

    /** A captured line's level */
    private static Level level(String line) {
        return Level.toLevel(line.substring(0, line.indexOf(' ')));
    }
}
