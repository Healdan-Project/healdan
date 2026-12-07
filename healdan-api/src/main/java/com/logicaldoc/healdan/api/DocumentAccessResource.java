// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.List;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.AdminContext;
import com.logicaldoc.healdan.admin.access.AccessGrant;
import com.logicaldoc.healdan.admin.access.DocumentAccess;
import com.logicaldoc.healdan.admin.access.DocumentAccessService;
import com.logicaldoc.healdan.api.model.DocumentAccessView;
import com.logicaldoc.healdan.api.model.ExceptionsChange;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.healdan.security.AccessChecks;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;

/**
 * {@code /v1/documents/{docNumber}/access}: who can use a document, in the User app (User app gaps spec, section 9),
 * through {@link DocumentAccessService}: its folder's rows, and its own, which are exceptions to them.
 * <p>
 * The document is one the other document routes take ({@link DocumentResource#readable}): one the caller can read, in
 * a Store, and no legacy shortcut, whose doc # is {@code 404}, as anything else is. Anyone who reads it sees who can
 * use it; a change needs Security on it ({@code 403 forbidden}), then rows that are right ({@code 422}), then what
 * Healdan's rules allow ({@code 409 refused}, with the rule's words).
 */
@Component
@Path("/v1/documents/{docNumber: [0-9]+}/access")
@Produces(MediaType.APPLICATION_JSON)
public class DocumentAccessResource {

	static final String NO_SECURITY = "You need the security permission on this document to change who can use it.";

	/**
	 * @param docNumber the doc #
	 * @return who can use the document
	 */
	@GET
	public DocumentAccessView get(@PathParam("docNumber") long docNumber) {
		User user = Caller.current().user();
		try {
			Document document = DocumentResource.readable(docNumber, user);
			return DocumentAccessView.of(DocumentAccessService.get().read(document, user));
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read who can use document #" + docNumber, e);
		}
	}

	/**
	 * Gives the document exactly these exceptions; an empty list removes them all. The checks come in order: the body
	 * ({@code 400}), the document ({@code 404}), Security on it ({@code 403 forbidden}), the fields ({@code 422}),
	 * then a group or person gone since the list was read, and Healdan's rules ({@code 409 refused}). The change is
	 * recorded with the request's address, as the Admin app's are ({@link AdminContext}, which {@code ApiServlet}
	 * clears once the answer is written).
	 *
	 * @param docNumber the doc #
	 * @param body the exceptions
	 * @param request the request, for its address
	 * @return who can use the document now
	 */
	@PUT
	@Consumes(MediaType.APPLICATION_JSON)
	public DocumentAccessView change(@PathParam("docNumber") long docNumber, ExceptionsChange body,
			@Context HttpServletRequest request) {
		if (body == null)
			throw ApiProblem.badRequest("Send the document's exceptions as a JSON object.");
		AccessRequests.checkBody(body.exceptions());
		User user = Caller.current().user();
		try {
			Document document = DocumentResource.readable(docNumber, user);
			if (!AccessChecks.allowed(user, Permission.SECURITY, document))
				throw ApiProblem.forbidden(NO_SECURITY);
			DocumentAccessService service = DocumentAccessService.get();
			DocumentAccess current = service.read(document, user);

			if (body.exceptions() == null)
				throw ApiProblem.validation(List.of(new FieldError("exceptions", "required",
						"Give the document's exceptions, or none to remove them all.")));
			List<FieldError> fields = AccessRequests.fields("exceptions", body.exceptions(), current.exceptions());
			if (!fields.isEmpty())
				throw ApiProblem.validation(fields);

			List<AccessGrant> grants = AccessRequests.grants(body.exceptions(), current.exceptions(), true);
			AccessRequests.refuseGone(grants, current.exceptions(), user.getTenantId(), document.getId(), false);
			AdminContext.set(request.getRemoteAddr());
			return DocumentAccessView.of(service.save(document, grants, user));
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't change who can use document #" + docNumber, e);
		}
	}
}
