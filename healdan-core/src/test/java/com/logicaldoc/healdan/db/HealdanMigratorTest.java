// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.flywaydb.core.api.MigrationVersion;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanStartupException;
import com.logicaldoc.healdan.TestDatabase;
import com.logicaldoc.healdan.db.HealdanMigrator.Status;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

public class HealdanMigratorTest extends AbstractHealdanTestCase {

	private HealdanMigrator migrator;

	private JdbcTemplate jdbc;

	/** The databases a test made besides its own, dropped after it */
	private final List<String> freshDatabases = new ArrayList<>();

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		migrator = Context.get(HealdanMigrator.class);
		jdbc = new JdbcTemplate(Context.get(DataSource.class));
	}

	@Override
	public void tearDown() throws IOException {
		try {
			super.tearDown();
		} finally {
			freshDatabases.forEach(TestDatabase::drop);
		}
	}

	@Test
	public void testMigratesFreshCeSchema() {
		assertEquals(MigrationVersion.fromVersion("19"), migrator.currentVersion());
		for (String t : List.of("hd_setting", "hd_counter", "hd_client", "hd_matter", "hd_searchfolder", "hd_local_value", "hd_api_token", "hd_hold_device",
				"hd_signin_identity", "hd_signin_group", "hd_email", "hd_storage_backend", "hd_storage_store",
				"hd_storage_file", "hd_storage_held", "hd_storage_event", "hd_trash", "hd_trash_member",
				"hd_admin_event", "hd_error", "hd_error_hour", "hd_reindex_job", "hd_reindex_doc",
				"hd_unreadable_text", "hd_password_reset", "hd_link_removal", "hd_class_columns",
				"hd_property_classes"))
			assertTrue(t, tableExists(jdbc, t));
		assertEquals(1L, jdbc.queryForObject("select next_value from hd_counter where name='docnumber'", Long.class).longValue());
		// V9 makes backend 1, Original, CE's own store folder
		assertEquals("Original local", jdbc.queryForObject(
				"select hd_name || ' ' || hd_kind from hd_storage_backend where ld_id = 1 and ld_deleted = 0", String.class));
	}

	@Test
	public void testRerunIsNoOp() {
		int rows = historyRows();
		assertEquals(Status.MIGRATED, migrator.migrate());
		assertEquals(rows, historyRows());
	}

	@Test
	public void testFailingScriptFailsStartup() {
		int rows = historyRows();

		// V9999__broken.sql comes after every real script: it makes a table, then fails on a line that isn't SQL
		HealdanStartupException e = assertThrows(HealdanStartupException.class, () -> migrator
				.migrate("classpath:healdan/db/migration/{vendor}", "classpath:healdan/db/failing/{vendor}"));

		// The message says how to recover: PostgreSQL rolled the script back, and its success column is a boolean
		assertTrue(e.getMessage(), e.getMessage().endsWith(HealdanMigrator.RECOVERY));
		assertFalse(e.getMessage(), e.getMessage().contains("success = 0"));
		// The script ran, past its create table, rather than Flyway refusing it before it began
		assertEquals(e.getMessage(), "42601", sqlState(e));
		// PostgreSQL rolled the script back whole: no table and no history row is left behind
		assertFalse(tableExists(jdbc, "hd_broken"));
		assertEquals(rows, historyRows());
	}

	/**
	 * migrateTo stops at its version, as the move from MariaDB needs: a later
	 * script is left for the next migrate, and isn't run or recorded
	 */
	@Test
	public void testMigrateToRunsNothingAfterItsVersion() {
		DataSource ds = freshCeDatabase();
		JdbcTemplate fresh = new JdbcTemplate(ds);
		HealdanMigrator target = new HealdanMigrator(ds);
		String[] withLater = { "classpath:healdan/db/migration/{vendor}", "classpath:healdan/db/failing/{vendor}" };

		// V9999__broken.sql comes after every real script and fails: migrating to 13 doesn't reach it
		assertEquals(Status.MIGRATED, target.migrateTo("13", withLater));

		assertEquals(MigrationVersion.fromVersion("13"), target.currentVersion());
		assertEquals(Integer.valueOf(0), fresh.queryForObject(
				"select count(*) from hd_schema_history where version = '9999'", Integer.class));
		assertFalse(tableExists(fresh, "hd_broken"));

		// Without a target the same locations run the scripts after it, then fail on it as before
		assertThrows(HealdanStartupException.class, () -> target.migrate(withLater));
		assertEquals(MigrationVersion.fromVersion("19"), target.currentVersion());
	}

	@Test
	public void testMisnamedScriptFailsStartup() {
		// Flyway ignores a script whose name it can't parse unless naming is validated
		assertThrows(HealdanStartupException.class, () -> migrator.migrate("classpath:healdan/db/migration/{vendor}",
				"classpath:healdan/db/misnamed/{vendor}"));
	}

	@Test
	public void testMigrationOutcomeIsLogged() {
		DataSource ds = freshCeDatabase();

		try (LogCapture log = LogCapture.of(HealdanMigrator.class)) {
			assertEquals(Status.MIGRATED, new HealdanMigrator(ds).migrate());
			assertTrue(log.lines().toString(),
					log.lines().contains("INFO Healdan's tables: 19 migrations applied, schema version 19"));
		}
	}

	/**
	 * Ruling R35: V7 widens the sealed refresh token's column, keeping the
	 * tokens it holds, and drops those of tokens already revoked
	 */
	@Test
	public void testV7WidensTheRefreshTokenAndClearsRevokedOnes() {
		DataSource ds = freshCeDatabase();
		JdbcTemplate fresh = new JdbcTemplate(ds);
		MigrationTestSupport.migrateTo(ds, "6");
		String insert = "insert into hd_api_token (ld_id, ld_lastmodified, ld_creation, ld_recordversion, ld_deleted, "
				+ "ld_tenantid, hd_userid, hd_hash, hd_name, hd_lastused, hd_expires, hd_provider, hd_refresh) values "
				+ "(?, current_timestamp, current_timestamp, 1, ?, 1, 5, ?, 'Helper', current_timestamp, "
				+ "current_timestamp, 'fake', ?)";
		fresh.update(insert, 1L, 0, "h1", "v1:kept");
		fresh.update(insert, 2L, 1, "h2", "v1:revoked");
		String tooLongForV6 = "v1:" + "A".repeat(5000);
		assertThrows(RuntimeException.class, () -> fresh.update(insert, 3L, 0, "h3", tooLongForV6));

		assertEquals(Status.MIGRATED, new HealdanMigrator(ds).migrate());

		assertEquals("v1:kept", fresh.queryForObject("select hd_refresh from hd_api_token where ld_id = 1",
				String.class));
		assertEquals(null, fresh.queryForObject("select hd_refresh from hd_api_token where ld_id = 2", String.class));
		String longest = "v1:" + "A".repeat(65_532);
		fresh.update(insert, 3L, 0, "h3", longest);
		assertEquals(longest, fresh.queryForObject("select hd_refresh from hd_api_token where ld_id = 3",
				String.class));
	}

	@Test
	public void testSkipsWithoutCeSchema() {
		assertEquals(Status.SKIPPED_NO_CE_SCHEMA, new HealdanMigrator(freshDatabase()).migrate());
	}

	@Test
	public void testUpgradePatternKeepsData() {
		DataSource ds = freshCeDatabase();
		JdbcTemplate fresh = new JdbcTemplate(ds);
		MigrationTestSupport.migrateTo(ds, "1");
		fresh.update("insert into hd_client (ld_id, ld_lastmodified, ld_creation, ld_recordversion, ld_deleted, ld_tenantid, hd_number, hd_name) "
				+ "values (1, current_timestamp, current_timestamp, 1, 0, 1, 998, 'Demo')");

		assertEquals(Status.MIGRATED, new HealdanMigrator(ds).migrate());

		assertEquals("Demo", fresh.queryForObject("select hd_name from hd_client where hd_number=998", String.class));
	}

	@Test
	public void testRefusesUnsupportedDatabase() {
		for (String product : List.of("Oracle", "Microsoft SQL Server", "MySQL", "HSQL Database Engine")) {
			HealdanStartupException e = assertThrows(product, HealdanStartupException.class,
					() -> HealdanMigrator.defaultLocation(metaData(product, "8.0.36")));
			assertTrue(e.getMessage(),
					e.getMessage().contains("PostgreSQL only; found " + product + " 8.0.36"));
		}
	}

	@Test
	public void testRefusesMysqlBeforeAnyDdl() {
		DataSource real = freshDatabase();
		new JdbcTemplate(real).execute("create table ld_user (ld_id bigint)");
		List<String> statements = new ArrayList<>();

		HealdanStartupException e = assertThrows(HealdanStartupException.class,
				() -> new HealdanMigrator(posingAs(real, "MySQL", "8.0.36", statements)).migrate());

		assertTrue(e.getMessage(), e.getMessage().contains("PostgreSQL only; found MySQL 8.0.36"));
		assertEquals(List.of(), statements);
		assertFalse(tableExists(new JdbcTemplate(real), "hd_schema_history"));
		assertFalse(tableExists(new JdbcTemplate(real), "hd_setting"));
	}

	@Test
	public void testRefusesMariadbAndNamesTheMove() {
		// MySQL Connector/J reports MariaDB as product "MySQL" with a version naming MariaDB
		for (DatabaseMetaData meta : List.of(metaData("MariaDB", "11.4.2-MariaDB-ubu2404"),
				metaData("MySQL", "5.5.5-10.11.6-MariaDB"), metaData("MySQL", "11.4.2-MariaDB-ubu2404"))) {
			HealdanStartupException e = assertThrows(HealdanStartupException.class,
					() -> HealdanMigrator.defaultLocation(meta));
			assertTrue(e.getMessage(), e.getMessage().contains(HealdanMigrator.MOVE_PAGE));
			assertTrue(e.getMessage(), e.getMessage().startsWith("Healdan runs on PostgreSQL, and this database is MariaDB."));
		}
		assertEquals("classpath:healdan/db/migration/postgresql",
				HealdanMigrator.defaultLocation(metaData("PostgreSQL", "18.4")));
	}

	private int historyRows() {
		return jdbc.queryForObject("select count(*) from \"hd_schema_history\"", Integer.class);
	}

	private static boolean tableExists(JdbcTemplate jdbc, String table) {
		return jdbc.queryForObject(
				"select count(*) from information_schema.tables where table_schema = current_schema() and table_name = ?",
				Integer.class, table) > 0;
	}

	/**
	 * @return the SQL state of the first SQLException among the causes, or null
	 */
	private static String sqlState(Throwable thrown) {
		for (Throwable cause = thrown; cause != null; cause = cause.getCause())
			if (cause instanceof SQLException sql)
				return sql.getSQLState();
		return null;
	}

	/**
	 * @return an empty database of its own on the test server, dropped after
	 *         the test
	 */
	private DataSource freshDatabase() {
		String name = TestDatabase.create();
		freshDatabases.add(name);
		return TestDatabase.dataSource(name);
	}

	/**
	 * @return a database of its own with LogicalDOC's schema, which V13 alters, dropped after the test
	 */
	private DataSource freshCeDatabase() {
		DataSource ds = freshDatabase();
		try (Connection con = ds.getConnection()) {
			TestDatabase.load(con, List.of("sql/logicaldoc-core.sql"));
		} catch (SQLException | IOException e) {
			throw new IllegalStateException(e);
		}
		return ds;
	}

	private static DatabaseMetaData metaData(String product, String version) {
		return (DatabaseMetaData) Proxy.newProxyInstance(HealdanMigratorTest.class.getClassLoader(),
				new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> {
					if (method.getName().equals("getDatabaseProductName"))
						return product;
					if (method.getName().equals("getDatabaseProductVersion"))
						return version;
					throw new SQLException("Unexpected call to " + method.getName());
				});
	}

	/**
	 * A data source on a real database whose metadata reports another product,
	 * recording every statement a caller prepares or creates.
	 */
	private static DataSource posingAs(DataSource real, String product, String version, List<String> statements) {
		return (DataSource) Proxy.newProxyInstance(HealdanMigratorTest.class.getClassLoader(),
				new Class<?>[] { DataSource.class }, (proxy, method, args) -> {
					Object result = invoke(real, method, args);
					if (!(result instanceof Connection con))
						return result;
					return Proxy.newProxyInstance(HealdanMigratorTest.class.getClassLoader(),
							new Class<?>[] { Connection.class }, (cproxy, cmethod, cargs) -> {
								if (cmethod.getName().startsWith("prepare")
										|| cmethod.getName().equals("createStatement"))
									statements.add(cmethod.getName() + (cargs == null ? "" : " " + cargs[0]));
								Object cresult = invoke(con, cmethod, cargs);
								if (!(cresult instanceof DatabaseMetaData meta))
									return cresult;
								return Proxy.newProxyInstance(HealdanMigratorTest.class.getClassLoader(),
										new Class<?>[] { DatabaseMetaData.class }, (mproxy, mmethod, margs) -> {
											if (mmethod.getName().equals("getDatabaseProductName"))
												return product;
											if (mmethod.getName().equals("getDatabaseProductVersion"))
												return version;
											if (mmethod.getName().equals("getConnection"))
												return cproxy;
											return invoke(meta, mmethod, margs);
										});
							});
				});
	}

	private static Object invoke(Object target, java.lang.reflect.Method method, Object[] args) throws Throwable {
		try {
			return method.invoke(target, args);
		} catch (InvocationTargetException e) {
			throw e.getCause();
		}
	}
}
