// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.api.model.ZipPlanView;
import com.logicaldoc.healdan.matter.MatterLocator;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Download as ZIP (user app gaps spec section 8): several documents, or a
 * folder's tree, as one archive. The selection is repeated query parameters,
 * {@code doc} for doc #s and {@code folder} for folder ids, as a download is a
 * {@code GET}, which the web session allows as a plain navigation. Both routes
 * make the checks {@link ZipPlan} describes.
 */
@Component
@Path("/v1/zip")
@Produces(MediaType.APPLICATION_JSON)
public class ZipResource {

	private static final Logger log = LoggerFactory.getLogger(ZipResource.class);

	/** The archive's media type */
	static final String ZIP = "application/zip";

	/**
	 * @param docNumbers the doc #s to put at the archive's top
	 * @param folderIds the folders to put in, each under its own name
	 * @return what the archive would hold
	 */
	@GET
	@Path("plan")
	public ZipPlanView plan(@QueryParam("doc") List<String> docNumbers, @QueryParam("folder") List<String> folderIds) {
		return plan(docNumbers, folderIds, Caller.current().user()).view();
	}

	/**
	 * The archive, streamed. Every check is made before the answer starts, and
	 * storage is tried there too: the first file of each Store the archive
	 * takes from but the first document's is opened and closed again, as each
	 * Store has a storage backend of its own, and then the first document's
	 * file is opened and kept for the body ({@link HeldStreams}), so it never
	 * waits unread while another is fetched. Storage that can't be reached is then
	 * a {@code 503}, never a {@code 200} that stops short. A file that fails
	 * after the answer began cuts it short: the archive is left unfinished,
	 * with no central directory, and the connection closed with no end to the
	 * body ({@link ConnectionAbort}), so the browser shows a failed download.
	 * Each document is recorded as downloaded once its file is in the archive,
	 * and each folder named as exported before the first byte.
	 * {@code HEAD} answers the headers alone, opening and recording nothing.
	 *
	 * @param docNumbers the doc #s to put at the archive's top
	 * @param folderIds the folders to put in, each under its own name
	 * @param request the request, to tell a {@code HEAD}
	 * @param response the servlet's response, to close its connection on a
	 *        failure partway
	 * @return the archive, as an attachment
	 */
	@GET
	@Produces(MediaType.WILDCARD)
	public Response download(@QueryParam("doc") List<String> docNumbers, @QueryParam("folder") List<String> folderIds,
			@Context Request request, @Context HttpServletResponse response) {
		// JAX-RS answers HEAD with this method too
		boolean head = HttpMethod.HEAD.equals(request.getMethod());
		Caller caller = Caller.current();
		User user = caller.user();
		Session session = caller.session();
		ZipPlan plan = plan(docNumbers, folderIds, user);
		String disposition = DocumentResource.disposition(plan.name());
		if (head)
			return Response.ok((StreamingOutput) out -> {
				// No body
			}, ZIP).header(HttpHeaders.CONTENT_DISPOSITION, disposition).build();

		ZipPlan.Entry first = plan.entries().stream().filter(e -> !e.folder()).findFirst().orElse(null);
		// The other Stores first: a try can fetch a whole file, while the first file's stream would wait unread
		tryEachStore(plan, first);
		// Held, so it's closed at the request's end if the body never takes it
		InputStream firstStream = first == null ? null
				: HeldStreams.hold(DocumentResource.openStream(resource(first.document())));

		for (Folder folder : plan.folders())
			recordExport(folder, user, session);

		StreamingOutput body = out -> write(plan, first, firstStream, out, response, user, session);
		return Response.ok(body, ZIP).header(HttpHeaders.CONTENT_DISPOSITION, disposition).build();
	}

	/** Where a folder sits: its Store's id, null outside one */
	@FunctionalInterface
	interface StoreOf {
		Long of(long folderId) throws PersistenceException;
	}

	/** Test seam: how a folder's Store is found, {@link MatterLocator}'s way but in a test that counts */
	static volatile StoreOf storeOf = folderId -> MatterLocator.get().locate(folderId).storeId();

	/**
	 * Opens and closes again the first file of each Store the archive takes
	 * from, but the first document's, which is opened after it: a Store's files
	 * are on its storage backend, so one that can't be reached is answered
	 * {@code 503} before the first byte. Each is closed at once, as a stream
	 * left waiting while other files are sent could be closed by the far end.
	 * A Store is looked for once for each document named, by its folder, and
	 * once for each folder named, whose whole tree is in one Store.
	 */
	private static void tryEachStore(ZipPlan plan, ZipPlan.Entry first) {
		// By the folder looked at: a document named's folder, or a folder named
		Map<Long, Long> stores = new HashMap<>();
		Set<Long> tried = new HashSet<>();
		try {
			for (ZipPlan.Entry entry : plan.entries()) {
				if (entry.folder())
					continue;
				long folderId = entry.top() != null ? entry.top().getId() : entry.document().getFolder().getId();
				Long store = stores.get(folderId);
				if (store == null) {
					Long located = storeOf.of(folderId);
					store = located != null ? located : Long.valueOf(-1L);
					stores.put(folderId, store);
				}
				if (!tried.add(store) || entry == first)
					continue;
				// Opened, the Store's storage answers; one that can't be is answered as the first file's would be
				InputStream probe = DocumentResource.openStream(resource(entry.document()));
				try {
					probe.close();
				} catch (IOException e) {
					log.debug("Couldn't close a file opened to try its storage", e);
				}
			}
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't tell which Stores a ZIP takes from", e);
		}
	}

	private static ZipPlan plan(List<String> docNumbers, List<String> folderIds, User user) {
		List<Long> docs = numbers(docNumbers, "doc");
		List<Long> folders = numbers(folderIds, "folder");
		try {
			return ZipPlan.of(docs, folders, user);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read what a ZIP would hold", e);
		}
	}

	/**
	 * @return the values as whole numbers from 0 up
	 * @throws ApiProblem {@code 400} for any other value
	 */
	private static List<Long> numbers(List<String> values, String parameter) {
		List<Long> numbers = new ArrayList<>();
		if (values == null)
			return numbers;
		for (String value : values) {
			long number;
			try {
				number = Long.parseLong(value.strip());
			} catch (NumberFormatException e) {
				number = -1;
			}
			if (number < 0)
				throw ApiProblem.badRequest("Each %s must be a whole number from 0 up.".formatted(parameter));
			numbers.add(number);
		}
		return numbers;
	}

	private static StoreResource resource(Document document) {
		return StoreResource.builder().docId(document.getId()).fileVersion(document.getFileVersion()).build();
	}

	/**
	 * Writes the archive: each entry in turn, a folder's as a name ending in
	 * {@code /}, a document's with its current file, recorded as downloaded
	 * once it's in. The first document's file comes already open. A file that
	 * can't be opened or read, or any other failure once bytes have gone,
	 * cuts the archive short ({@link #cutShort}); a file read in full whose
	 * close fails is in, and logged; a failure to write, the client gone,
	 * goes up as it is, the archive left unfinished too.
	 */
	private static void write(ZipPlan plan, ZipPlan.Entry first, InputStream firstStream, OutputStream out,
			HttpServletResponse response, User user, Session session) throws IOException {
		InputStream waiting = firstStream;
		Unfinished zip = new Unfinished(out);
		boolean finished = false;
		try {
			for (ZipPlan.Entry entry : plan.entries()) {
				if (entry.folder()) {
					zip.putNextEntry(new ZipEntry(entry.path() + "/"));
					zip.closeEntry();
					continue;
				}
				Document document = entry.document();
				InputStream in;
				if (entry == first) {
					in = HeldStreams.release(waiting);
					waiting = null;
				} else {
					in = open(document);
				}
				boolean read = false;
				try {
					ZipEntry file = new ZipEntry(entry.path());
					// The file's date, written in UTC as well as in the DOS form, which is read in the extractor's own zone
					Date dated = document.getDate() != null ? document.getDate() : document.getLastModified();
					if (dated != null)
						file.setLastModifiedTime(FileTime.fromMillis(dated.getTime()));
					zip.putNextEntry(file);
					copy(in, zip, document);
					zip.closeEntry();
					read = true;
				} finally {
					close(in, document, read);
				}
				DocumentResource.recordDownload(document, user, session);
			}
			zip.close();
			finished = true;
		} catch (FileFailed e) {
			log.warn("A ZIP was cut short: the file of document {} couldn't be read: {}", e.docId,
					e.getCause().toString());
			cutShort(out, response);
		} catch (RuntimeException e) {
			// A fault, as ProblemMapper would log it, but its answer would follow the archive's bytes as if whole
			log.error("A ZIP was cut short by a failure", e);
			cutShort(out, response);
		} finally {
			if (!finished)
				zip.abandon();
			// Never thrown: it would take the place of the failure that left it unread
			if (waiting != null)
				close(HeldStreams.release(waiting), first.document(), false);
		}
	}

	/**
	 * Closes a document's file. A file read in full whose close fails is in
	 * the archive, so that's a warn line and the archive goes on, as
	 * {@code TextReads.closeFailed} has it for a reader; after a failure the
	 * close's own is a debug line.
	 */
	private static void close(InputStream in, Document document, boolean read) {
		try {
			in.close();
		} catch (IOException e) {
			if (read)
				log.warn("The file of document {} was read in full into a ZIP, but couldn't be closed: {}",
						document.getId(), e.toString());
			else
				log.debug("Couldn't close the file of document {} after a failure", document.getId(), e);
		}
	}

	/** Copies a file into the archive, telling a failure to read it from a failure to write */
	private static void copy(InputStream in, OutputStream zip, Document document) throws IOException {
		byte[] buffer = new byte[64 * 1024];
		while (true) {
			int read;
			try {
				read = in.read(buffer);
			} catch (IOException | RuntimeException e) {
				throw new FileFailed(document, e);
			}
			if (read < 0)
				return;
			zip.write(buffer, 0, read);
		}
	}

	/**
	 * Ends an archive cut short, once the failure is logged: what was written
	 * goes to the client, unfinished, and the connection is closed with no end
	 * to the body, so the browser shows a failed download. Nothing is thrown:
	 * CXF would write its error answer after the archive's bytes and end the
	 * body as if it were whole.
	 */
	private static void cutShort(OutputStream out, HttpServletResponse response) {
		try {
			out.flush();
		} catch (IOException e) {
			log.debug("Couldn't send the start of a ZIP cut short", e);
		}
		// ConnectionAbort warns when a Tomcat response doesn't take it
		ConnectionAbort.closeNow(response);
	}

	/**
	 * @return the document's current file
	 * @throws FileFailed if it can't be opened
	 */
	private static InputStream open(Document document) throws FileFailed {
		try {
			return DocumentResource.openStream(resource(document));
		} catch (RuntimeException e) {
			throw new FileFailed(document, e.getCause() != null ? e.getCause() : e);
		}
	}

	/** A document's file that couldn't be opened or read partway through the archive */
	private static final class FileFailed extends IOException {

		private static final long serialVersionUID = 1L;

		final long docId;

		FileFailed(Document document, Throwable cause) {
			super("The file of document " + document.getId() + " couldn't be read", cause);
			this.docId = document.getId();
		}
	}

	/** A ZIP that can be left unfinished: no central directory, which only a whole archive has */
	private static final class Unfinished extends ZipOutputStream {

		Unfinished(OutputStream out) {
			super(out, StandardCharsets.UTF_8);
		}

		/** Frees the compressor and writes nothing more */
		void abandon() {
			def.end();
		}
	}

	/**
	 * Records CE's folder event {@code EXPORTED} on a folder that goes in, as
	 * CE's own ZIP export does. A failure to record it is logged and doesn't
	 * stop the download, as with a document's download.
	 */
	private static void recordExport(Folder folder, User user, Session session) {
		try {
			FolderHistory history = new FolderHistory();
			history.setSession(session);
			history.setUser(user);
			history.setEvent(FolderEvent.EXPORTED);
			FolderDAO.get().saveFolderHistory(folder, history);
		} catch (PersistenceException | RuntimeException e) {
			log.warn("Can't record the export of folder {} by user {}", folder.getId(), user.getId(), e);
		}
	}
}
