// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.AdminContext;
import com.logicaldoc.healdan.admin.access.AccessActor;
import com.logicaldoc.healdan.admin.access.AccessGrant;
import com.logicaldoc.healdan.admin.access.FolderAccess;
import com.logicaldoc.healdan.admin.access.FolderAccessService;
import com.logicaldoc.healdan.api.model.AccessChange;
import com.logicaldoc.healdan.api.model.AccessRowView;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.healdan.api.model.FolderAccessView;
import com.logicaldoc.healdan.api.model.FolderAccessView.NamedFolder;
import com.logicaldoc.healdan.matter.FolderPosition;
import com.logicaldoc.healdan.matter.FolderPosition.Kind;
import com.logicaldoc.healdan.matter.MatterLocator;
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
 * {@code /v1/folders/{id}/access}: who can use a matter's folder, in the User app (User app gaps spec, section 9),
 * through {@link FolderAccessService} as a holder of Security ({@link AccessActor#HOLDER}), an administrator too.
 * <p>
 * It takes a matter's own folder and the folders inside it, nothing else: a Store, a template's folder, a search
 * folder, an alias, and a folder the caller can't read are {@code 404}, as an unknown id is. Anyone who reads the
 * folder sees who can use it; a change needs Security on it ({@code 403 forbidden}), then rows that are right
 * ({@code 422}), then what Healdan's rules allow ({@code 409 refused}, with the rule's words).
 * <p>
 * Its own root, as {@code FormResource}'s, so that JAX-RS finds it beside {@code FolderResource}'s.
 */
@Component
@Path("/v1/folders/{id: [0-9]+}/access")
@Produces(MediaType.APPLICATION_JSON)
public class FolderAccessResource {

	static final String NO_SECURITY = "You need the security permission on this folder to change who can use it.";

	/**
	 * @param id a matter's folder
	 * @return who can use it
	 */
	@GET
	public FolderAccessView get(@PathParam("id") long id) {
		User user = Caller.current().user();
		try {
			Folder folder = folder(id, user);
			return view(FolderAccessService.get().read(id, user, AccessActor.HOLDER), folder, user);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read who can use folder #" + id, e);
		}
	}

	/**
	 * Gives the folder its own rows, exactly these, or makes it follow its parent. The checks come in order: the body
	 * ({@code 400}), the folder ({@code 404}), Security on it ({@code 403 forbidden}), the fields ({@code 422}), then
	 * a group or person gone since the list was read, and Healdan's rules ({@code 409 refused}). The change is recorded
	 * with the request's address, as the Admin app's are ({@link AdminContext}, which {@code ApiServlet} clears once
	 * the answer is written).
	 *
	 * @param id a matter's folder
	 * @param body its rows, or {@code followParent}
	 * @param request the request, for its address
	 * @return who can use it now
	 */
	@PUT
	@Consumes(MediaType.APPLICATION_JSON)
	public FolderAccessView change(@PathParam("id") long id, AccessChange body, @Context HttpServletRequest request) {
		if (body == null)
			throw ApiProblem.badRequest("Send the folder's permissions as a JSON object.");
		AccessRequests.checkBody(body.rows());
		User user = Caller.current().user();
		try {
			Folder folder = folder(id, user);
			if (!AccessChecks.allowed(user, Permission.SECURITY, folder))
				throw ApiProblem.forbidden(NO_SECURITY);
			FolderAccessService service = FolderAccessService.get();
			FolderAccess current = service.read(id, user, AccessActor.HOLDER);

			boolean follow = Boolean.TRUE.equals(body.followParent());
			List<FieldError> fields = new ArrayList<>();
			if (body.rows() == null || follow) {
				FieldError which = AccessRowChecks.rowsOrFollowParent(body.rows() != null, follow);
				if (which != null)
					fields.add(which);
			} else {
				fields.addAll(AccessRequests.fields("rows", body.rows(), current.rows()));
			}
			if (!fields.isEmpty())
				throw ApiProblem.validation(fields);

			FolderAccess changed;
			if (follow) {
				AdminContext.set(request.getRemoteAddr());
				changed = service.followParent(id, user, AccessActor.HOLDER);
			} else {
				List<AccessGrant> grants = AccessRequests.grants(body.rows(), current.rows(), false);
				AccessRequests.refuseGone(grants, current.rows(), user.getTenantId(), null,
						MatterLocator.get().locate(folder).kind() == Kind.MATTER_WORKSPACE);
				AdminContext.set(request.getRemoteAddr());
				changed = service.save(id, grants, user, AccessActor.HOLDER);
			}
			return view(changed, folder, user);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't change who can use folder #" + id, e);
		}
	}

	/**
	 * @return the folder, if the caller may read it and it's a matter's own folder or a folder inside one, but a
	 *         search folder
	 * @throws ApiProblem {@code 404} otherwise, as for an unknown id
	 */
	static Folder folder(long id, User user) throws PersistenceException {
		Optional<Folder> found = AccessChecks.readableFolder(id, user);
		if (found.isEmpty() || found.get().getType() == Folder.TYPE_ALIAS)
			throw ApiProblem.notFound("No folder #" + id);
		FolderPosition position = MatterLocator.get().locate(found.get());
		if (!position.isInsideMatter() || position.searchFolder()
				|| FolderAccessService.get().workspaceFolder(id) == null)
			throw ApiProblem.notFound("No folder #" + id);
		return found.get();
	}

	/**
	 * @return who can use the folder as the contract gives it, with the folder it follows by name, what its parent
	 *         grants, and whether the caller may change it, read afresh. The folder it follows is named whether the
	 *         caller can read it or not, as it's a folder above, which the path names anyway; one that's gone, or in
	 *         the Trash, is {@code Folder <id>}, so a deleted folder's name never shows.
	 */
	private static FolderAccessView view(FolderAccess access, Folder folder, User user) throws PersistenceException {
		NamedFolder follows = null;
		if (access.followsFolderId() != null) {
			Folder followed = FolderDAO.get().findById(access.followsFolderId());
			follows = new NamedFolder(access.followsFolderId(),
					followed != null && followed.getDeleted() == 0 ? followed.getName()
							: "Folder " + access.followsFolderId());
		}
		return new FolderAccessView(access.folderId(), follows, AccessRowView.of(access.rows()),
				AccessRowView.of(FolderAccessService.get().parentRows(access.folderId())),
				AccessChecks.allowed(user, Permission.SECURITY, folder));
	}
}
