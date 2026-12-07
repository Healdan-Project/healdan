// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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
	 * The archive, streamed. Every check is made, and the first document's
	 * file opened, before the answer starts, so storage that can't be reached
	 * is a {@code 503}, never a {@code 200} that stops short; a file that
	 * fails after that cuts the archive short. Each document is recorded as
	 * downloaded once its file is in the archive, and each folder named as
	 * exported before the first byte. {@code HEAD} answers the headers alone,
	 * opening and recording nothing.
	 *
	 * @param docNumbers the doc #s to put at the archive's top
	 * @param folderIds the folders to put in, each under its own name
	 * @param request the request, to tell a {@code HEAD}
	 * @return the archive, as an attachment
	 */
	@GET
	@Produces(MediaType.WILDCARD)
	public Response download(@QueryParam("doc") List<String> docNumbers, @QueryParam("folder") List<String> folderIds,
			@Context Request request) {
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

		// Opened before the answer starts. The body closes it
		ZipPlan.Entry first = plan.entries().stream().filter(e -> !e.folder()).findFirst().orElse(null);
		InputStream firstStream = first == null ? null : DocumentResource.openStream(resource(first.document()));

		for (Folder folder : plan.folders())
			recordExport(folder, user, session);

		StreamingOutput body = out -> write(plan, first, firstStream, out, user, session);
		return Response.ok(body, ZIP).header(HttpHeaders.CONTENT_DISPOSITION, disposition).build();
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
	 * once it's in. The first document's file comes already open.
	 */
	private static void write(ZipPlan plan, ZipPlan.Entry first, InputStream firstStream, OutputStream out, User user,
			Session session) throws IOException {
		InputStream waiting = firstStream;
		try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
			for (ZipPlan.Entry entry : plan.entries()) {
				if (entry.folder()) {
					zip.putNextEntry(new ZipEntry(entry.path() + "/"));
					zip.closeEntry();
					continue;
				}
				Document document = entry.document();
				InputStream in;
				if (entry == first) {
					in = waiting;
					waiting = null;
				} else {
					in = open(document);
				}
				try (in) {
					ZipEntry file = new ZipEntry(entry.path());
					if (document.getLastModified() != null)
						file.setTime(document.getLastModified().getTime());
					zip.putNextEntry(file);
					in.transferTo(zip);
					zip.closeEntry();
				}
				DocumentResource.recordDownload(document, user, session);
			}
		} finally {
			if (waiting != null)
				waiting.close();
		}
	}

	/**
	 * @return the document's current file
	 * @throws IOException if it can't be opened, which cuts the archive short
	 */
	private static InputStream open(Document document) throws IOException {
		try {
			return DocumentResource.openStream(resource(document));
		} catch (IllegalStateException e) {
			log.warn("A ZIP was cut short: the file of document {} can't be read", document.getId());
			throw new IOException(e.getMessage(), e.getCause());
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
