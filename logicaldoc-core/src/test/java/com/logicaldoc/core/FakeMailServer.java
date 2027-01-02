// SPDX-FileCopyrightText: 2027 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

import com.logicaldoc.core.communication.EMailSender;

/**
 * A mail server on this computer that takes every email and keeps only who each was for, until it is closed.
 * LogicalDOC's sender uses it meanwhile.
 */
public class FakeMailServer implements AutoCloseable {

	private final List<String> recipients = new CopyOnWriteArrayList<>();

	private final ServerSocket server;

	private final String originalHost;

	private final int originalPort;

	public FakeMailServer() throws IOException {
		server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
		EMailSender sender = EMailSender.get();
		originalHost = sender.getHost();
		originalPort = sender.getPort();
		sender.setHost("127.0.0.1");
		sender.setPort(server.getLocalPort());
		Thread.ofVirtual().name("fake-mail-server").start(this::accept);
	}

	/**
	 * @return the address of each email's recipient so far, oldest first
	 */
	public List<String> getRecipients() {
		return List.copyOf(recipients);
	}

	private void accept() {
		while (!server.isClosed()) {
			try {
				Socket client = server.accept();
				Thread.ofVirtual().start(() -> talk(client));
			} catch (IOException e) {
				// Closed
				return;
			}
		}
	}

	private void talk(Socket client) {
		try (client;
				BufferedReader in = new BufferedReader(
						new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))) {
			OutputStream out = client.getOutputStream();
			say(out, "220 ready");
			String recipient = null;
			for (String line = in.readLine(); line != null; line = in.readLine()) {
				String command = line.toUpperCase(Locale.ROOT);
				if (command.startsWith("RCPT TO:")) {
					recipient = line.substring(line.indexOf('<') + 1, line.indexOf('>'));
					say(out, "250 ok");
				} else if (command.equals("DATA")) {
					say(out, "354 go on");
					while (!".".equals(in.readLine()))
						; // the email itself
					recipients.add(recipient);
					say(out, "250 taken");
				} else if (command.equals("QUIT")) {
					say(out, "221 bye");
					return;
				} else {
					say(out, "250 ok");
				}
			}
		} catch (IOException e) {
			// The sender hung up
		}
	}

	private static void say(OutputStream out, String line) throws IOException {
		out.write((line + "\r\n").getBytes(StandardCharsets.UTF_8));
		out.flush();
	}

	@Override
	public void close() throws IOException {
		EMailSender.get().setHost(originalHost);
		EMailSender.get().setPort(originalPort);
		server.close();
	}
}
