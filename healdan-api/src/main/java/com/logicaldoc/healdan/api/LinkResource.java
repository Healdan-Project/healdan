// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentLink;
import com.logicaldoc.core.document.DocumentLinkDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.api.model.LinkView;
import com.logicaldoc.healdan.api.model.LinksPage;
import com.logicaldoc.healdan.api.model.Page;
import com.logicaldoc.healdan.security.AccessChecks;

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
	 * caller doesn't see; {@code 403} without Write on the document.
	 *
	 * @param docNumber the doc #
	 * @param id the link's id
	 * @return {@code 204}
	 */
	@DELETE
	@Path("{id: [0-9]+}")
	public Response remove(@PathParam("docNumber") long docNumber, @PathParam("id") long id) {
		User user = Caller.current().user();
		try {
			Document document = DocumentResource.readable(docNumber, user);
			DocumentLink link = DocumentLinkDAO.get().findByDocId(document.getId()).stream()
					.filter(candidate -> candidate.getId() == id).findFirst().orElse(null);
			if (link == null || other(link, document, user).isEmpty())
				throw ApiProblem.notFound("Document #%d has no link %d.".formatted(docNumber, id));
			if (!AccessChecks.allowed(user, Permission.WRITE, document))
				throw ApiProblem.forbidden("You may not remove the links of document #%d.".formatted(docNumber));
			DocumentLinks.remove(id);
			log.debug("Removed link {} of document {}", id, document.getId());
			return Response.noContent().build();
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't remove link %d of document #%d".formatted(id, docNumber), e);
		}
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
