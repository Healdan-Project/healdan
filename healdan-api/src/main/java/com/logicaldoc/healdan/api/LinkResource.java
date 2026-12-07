// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentLink;
import com.logicaldoc.core.document.DocumentLinkDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.api.model.LinkView;
import com.logicaldoc.healdan.api.model.LinksPage;
import com.logicaldoc.healdan.api.model.Page;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.util.LinkRemovals;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * A document's links to other documents, {@code GET} and {@code DELETE}
 * {@code /v1/documents/{docNumber}/links} (spec section 6.2). A link whose
 * other document is deleted, outside the Stores or unreadable to the caller
 * isn't the caller's to see: it isn't listed or counted, and removing it is
 * {@code 404}.
 */
@Component
@Path("/v1/documents/{docNumber: [0-9]+}/links")
@Produces(MediaType.APPLICATION_JSON)
public class LinkResource {

	private static final Logger log = LoggerFactory.getLogger(LinkResource.class);

	/**
	 * For tests only: told of each removed link's history entry just before
	 * it is stored, so a test can see it or make the record fail; null
	 * otherwise
	 */
	static volatile Consumer<DocumentHistory> beforeRecorded;

	/** A link the caller sees, and its other document */
	private record Shown(DocumentLink link, Document other) {
	}

	/**
	 * @param docNumber the doc #
	 * @param offset how many links to skip
	 * @param limit the most links to return
	 * @return the links the caller sees, oldest first, and whether the caller
	 *         may remove them
	 */
	@GET
	public LinksPage list(@PathParam("docNumber") long docNumber, @QueryParam("offset") Integer offset,
			@QueryParam("limit") Integer limit) {
		Paging paging = Paging.of(offset, limit);
		User user = Caller.current().user();
		try {
			Document document = DocumentResource.readable(docNumber, user);
			List<Shown> all = new ArrayList<>();
			for (DocumentLink link : DocumentLinkDAO.get().findByDocId(document.getId()))
				other(link, document, user).ifPresent(other -> all.add(new Shown(link, other)));
			all.sort(Comparator.comparingLong(shown -> shown.link().getId()));

			Page<Shown> page = paging.slice(all);
			ApiViews.RowReads rows = ApiViews.rows(page.items().stream().map(Shown::other).toList());
			List<LinkView> items = new ArrayList<>();
			for (Shown shown : page.items())
				items.add(new LinkView(shown.link().getId(), kind(shown.link(), document),
						ApiViews.document(shown.other(), user, rows)));
			return new LinksPage(List.copyOf(items), page.offset(), page.limit(), page.total(),
					AccessChecks.allowed(user, Permission.WRITE, document));
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read the links of document #" + docNumber, e);
		}
	}

	/**
	 * Removes one of the document's links for good ({@link DocumentLinks#remove}).
	 * The checks run in this order: {@code 404} for a document the caller
	 * can't read, or a link it doesn't have or whose other document the
	 * caller doesn't see; {@code 403} without Write on the document. A
	 * removal this call made is then recorded in both documents' history
	 * ({@link #recordRemoval}); one another caller made first isn't.
	 *
	 * @param docNumber the doc #
	 * @param id the link's id
	 * @return {@code 204}
	 */
	@DELETE
	@Path("{id: [0-9]+}")
	public Response remove(@PathParam("docNumber") long docNumber, @PathParam("id") long id) {
		Caller caller = Caller.current();
		User user = caller.user();
		try {
			Document document = DocumentResource.readable(docNumber, user);
			DocumentLink link = DocumentLinkDAO.get().findByDocId(document.getId()).stream()
					.filter(candidate -> candidate.getId() == id).findFirst().orElse(null);
			Document other = link != null ? other(link, document, user).orElse(null) : null;
			if (other == null)
				throw ApiProblem.notFound("Document #%d has no link %d.".formatted(docNumber, id));
			if (!AccessChecks.allowed(user, Permission.WRITE, document))
				throw ApiProblem.forbidden("You may not remove the links of document #%d.".formatted(docNumber));
			if (DocumentLinks.remove(id)) {
				recordRemoval(document, other, caller);
				// A link of a document to itself is one entry
				if (other.getId() != document.getId())
					recordRemoval(other, document, caller);
				log.debug("Removed link {} of document {}", id, document.getId());
			} else {
				log.debug("Link {} of document {} was already gone", id, document.getId());
			}
			return Response.noContent().build();
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't remove link %d of document #%d".formatted(id, docNumber), e);
		}
	}

	/**
	 * Records a removed link in the document's history, after the removal's
	 * commit: CE's {@code event.changed}, as CE's {@code DocumentEvent} has no
	 * link event, by the caller, from the caller's session's address and
	 * client, with a comment that names the other document by doc # and name
	 * ({@link HealdanConstants#LINK_REMOVED}), marked as a removed link
	 * ({@link LinkRemovals}), which the Audit Trail reads. It
	 * isn't activity: CE's event collector, and so its subscriptions and the
	 * Classic Interface's pushed events, aren't told of it, and the change
	 * feeds leave it out ({@link HealdanConstants#NOT_LINK_REMOVED}). As for a
	 * download's ({@link DocumentResource#recordDownload}), a failure to
	 * record it is logged and leaves the removal as it is.
	 */
	private static void recordRemoval(Document document, Document other, Caller caller) {
		try {
			DocumentHistory history = new DocumentHistory();
			history.setDocument(document);
			history.setUser(caller.user());
			history.setSession(caller.session());
			history.setEvent(DocumentEvent.CHANGED);
			history.setComment(HealdanConstants.LINK_REMOVED + named(other));
			history.setNotifyEvent(false);
			Consumer<DocumentHistory> hook = beforeRecorded;
			if (hook != null)
				hook.accept(history);
			LinkRemovals.record(history);
		} catch (RuntimeException e) {
			log.warn("The removal of the link of document {} to document {} wasn't recorded in its history: {}",
					document.getId(), other.getId(), e.getMessage(), e);
		}
	}

	/** @return the document as a removed link's history names it: {@code # 13, Contract.pdf} */
	private static String named(Document document) {
		return document.getCustomId() != null ? "# " + document.getCustomId() + ", " + document.getFileName()
				: document.getFileName();
	}

	/**
	 * @return the link's other document, read afresh, if the caller sees it:
	 *         not deleted, readable, and shown by the API
	 *         ({@link ApiViews#shows}); empty otherwise
	 */
	private static Optional<Document> other(DocumentLink link, Document document, User user)
			throws PersistenceException {
		if (link.getDocument1() == null || link.getDocument2() == null)
			return Optional.empty();
		long otherId = link.getDocument1().getId() == document.getId() ? link.getDocument2().getId()
				: link.getDocument1().getId();
		Optional<Document> other = AccessChecks.readableDocument(DocumentDAO.get().findById(otherId), user);
		return other.isPresent() && ApiViews.shows(other.get()) ? other : Optional.empty();
	}

	/**
	 * @return what the link's other document is to this one (spec section 6.1)
	 */
	private static String kind(DocumentLink link, Document document) {
		boolean first = link.getDocument1().getId() == document.getId();
		if (DocumentLinks.ATTACHMENT.equals(link.getType()))
			return first ? "attachment" : "attached-to";
		if (DocumentLinks.COPY.equals(link.getType()))
			return first ? "copied-from" : "copy";
		return "linked";
	}
}
