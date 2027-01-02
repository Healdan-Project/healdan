// SPDX-FileCopyrightText: 2027 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;

import org.junit.Test;

import com.logicaldoc.core.AbstractCoreTestCase;
import com.logicaldoc.core.FakeMailServer;
import com.logicaldoc.core.LogCapture;
import com.logicaldoc.core.communication.EMail;
import com.logicaldoc.core.communication.EMailSender;
import com.logicaldoc.core.threading.ThreadPools;

/**
 * The email about a sign-in from a new device ({@link Session}) goes to an account with an address, and an account
 * without one, or with the one LogicalDOC ships {@code admin} with, gets none, with nothing in the log
 */
public class SessionNewDeviceAlertTest extends AbstractCoreTestCase {

	private static final String PASSWORD = "NewDevice-Test!";

	private static final long SEND_WAIT_MS = 20000L;

	@Test
	public void testAnAccountWithAnAddressGetsTheEmail() throws Exception {
		assertEquals(List.of("author@acme.com"), signInFromANewDevice("author@acme.com"));
	}

	@Test
	public void testAnAccountWithAnEmptyAddressGetsNone() throws Exception {
		assertEquals(List.of(), signInFromANewDevice(""));
	}

	@Test
	public void testAnAccountWithNoAddressGetsNone() throws Exception {
		assertEquals(List.of(), signInFromANewDevice(null));
	}

	@Test
	public void testAnAccountWithTheShippedAddressGetsNone() throws Exception {
		assertEquals(List.of(), signInFromANewDevice("admin@admin.net"));
	}

	@Test
	public void testTheShippedAddressCountsHoweverItIsWritten() throws Exception {
		assertEquals(List.of(), signInFromANewDevice(" Admin@Admin.net "));
	}

	// Who got an email, once the sending is over, having checked that nothing went wrong in it
	private List<String> signInFromANewDevice(String address) throws Exception {
		try (Connection con = getConnection();
				PreparedStatement ps = con
						.prepareStatement("update ld_user set ld_password = ?, ld_email = ? where ld_id = 4")) {
			ps.setString(1, HealdanKeys.hash(PASSWORD));
			ps.setString(2, address);
			assertEquals(1, ps.executeUpdate());
		}

		Device device = new Device();
		device.setBrowser("Firefox");
		device.setBrowserVersion("140");
		device.setOperativeSystem("Linux");
		Client client = new Client("c1", "10.0.0.9", "host");
		client.setDevice(device);

		try (FakeMailServer server = new FakeMailServer();
				LogCapture sender = new LogCapture(EMailSender.class);
				LogCapture email = new LogCapture(EMail.class)) {
			SessionManager.get().newSession("author", PASSWORD, client);
			assertNotEquals("the device wasn't recorded as new", 0L, client.getDevice().getId());

			awaitSending();
			assertEquals(List.of(), problems(sender));
			assertEquals(List.of(), problems(email));
			return server.getRecipients();
		}
	}

	// newSession hands the email to the pool before it returns, so an idle pool has nothing left to send
	private static void awaitSending() throws Exception {
		ThreadPoolExecutor pool = ThreadPools.get().getPool("Email");
		long deadline = System.currentTimeMillis() + SEND_WAIT_MS;
		while (pool.getCompletedTaskCount() < pool.getTaskCount() && System.currentTimeMillis() < deadline)
			Thread.sleep(50);
		assertTrue("the email is still being sent", pool.getCompletedTaskCount() == pool.getTaskCount());
	}

	private static List<String> problems(LogCapture log) {
		return log.getLines().stream().filter(line -> line.startsWith("ERROR") || line.startsWith("WARN")).toList();
	}
}
