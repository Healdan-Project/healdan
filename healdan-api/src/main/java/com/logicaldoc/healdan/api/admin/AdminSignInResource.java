// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.signin.LinkedRow;
import com.logicaldoc.healdan.admin.signin.ProviderDetail;
import com.logicaldoc.healdan.admin.signin.ProviderDraft;
import com.logicaldoc.healdan.admin.signin.RedirectBase;
import com.logicaldoc.healdan.admin.signin.SignInAdministration;
import com.logicaldoc.healdan.admin.signin.SignInAdministration.IdRefused;
import com.logicaldoc.healdan.admin.signin.SignInAdministration.NotLinked;
import com.logicaldoc.healdan.admin.signin.SignInAdministration.ProviderLinked;
import com.logicaldoc.healdan.admin.signin.SignInOptions;
import com.logicaldoc.healdan.api.ApiProblem;
import com.logicaldoc.healdan.api.Caller;
import com.logicaldoc.healdan.api.Paging;
import com.logicaldoc.healdan.api.admin.SignInView.CheckView;
import com.logicaldoc.healdan.api.admin.SignInView.EnabledBody;
import com.logicaldoc.healdan.api.admin.SignInView.LinkedView;
import com.logicaldoc.healdan.api.admin.SignInView.MapEntry;
import com.logicaldoc.healdan.api.admin.SignInView.NewProvider;
import com.logicaldoc.healdan.api.admin.SignInView.OptionsBody;
import com.logicaldoc.healdan.api.admin.SignInView.OptionsView;
import com.logicaldoc.healdan.api.admin.SignInView.OrderBody;
import com.logicaldoc.healdan.api.admin.SignInView.Overview;
import com.logicaldoc.healdan.api.admin.SignInView.ProviderBody;
import com.logicaldoc.healdan.api.admin.SignInView.ProviderRowView;
import com.logicaldoc.healdan.api.admin.SignInView.ProviderView;
import com.logicaldoc.healdan.api.admin.SignInView.UnlinkedEveryone;
import com.logicaldoc.healdan.api.admin.SignInView.UnlinkedPerson;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.healdan.signin.GroupMapping;
import com.logicaldoc.healdan.signin.OutgoingEmail;
import com.logicaldoc.healdan.signin.SignInProviders;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * {@code /v1/admin/sign-in}: the Sign-In screens (Admin app Stage 2 spec sections 7.1, 7.2 and 8.1), through
 * {@link SignInAdministration}, which makes every change as the Classic Interface's Sign-In tab does, with
 * {@code SignInProviders}' and {@code SignInAdmin}'s rules and messages, and records it: the screen, the options and
 * the buttons' order, Add Provider, a provider's page, its Save, Turn On and Turn Off, and Remove, Check, Linked People
 * and Unlink Everyone. A person's Unlink is {@link AdminUsersResource#unlink}, beside their other actions.
 * <p>
 * The checks come in the contract's order: the body ({@code 400}), the provider ({@code 404}), the fields
 * ({@code 422}, an id refused among them: {@code invalid}, {@code id-reserved} or {@code id-taken}), then the rules
 * ({@code 409}: {@code provider-linked}, {@code secret-key-missing} with {@code sealed}, or {@code refused}). A client
 * secret is in no answer, only whether one is stored, and a refusal never quotes it.
 */
@Component
@Path("/v1/admin/sign-in")
@AdminRoute(AdminArea.SIGN_IN)
@Produces(MediaType.APPLICATION_JSON)
public class AdminSignInResource {

	/** The kinds Add Provider offers, {@code Preset}'s keys */
	private static final Set<String> PRESETS = Set.of("entra", "authentik", "other");

	private static final String REQUIRED = "required";

	/**
	 * @return the providers in their buttons' order, the options, and whether outgoing email is set up
	 */
	@GET
	public Overview overview() {
		return run("Can't read the sign-in providers", AdminSignInResource::overviewNow);
	}

	/**
	 * Saves the options below the providers, all or none. Checks, in order: the body, a null recipient included
	 * ({@code 400}), the fields ({@code 422}), then {@code SignInProviders}' rules ({@code 409 refused}).
	 *
	 * @param body the options
	 * @return the screen, as saved
	 */
	@PUT
	@Path("options")
	@Consumes(MediaType.APPLICATION_JSON)
	public Overview saveOptions(OptionsBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the options as a JSON object.");
		if (body.recipients() != null && body.recipients().contains(null))
			throw ApiProblem.badRequest("Give each recipient as a username.");
		List<FieldError> fields = new ArrayList<>();
		if (StringUtils.isBlank(body.passwordLabel()))
			fields.add(new FieldError("passwordLabel", REQUIRED, "The password link's label can't be empty."));
		if (body.adminAlert() == null)
			fields.add(new FieldError("adminAlert", REQUIRED, "Say whether to email the alert."));
		if (body.recipients() == null)
			fields.add(new FieldError("recipients", REQUIRED, "Say who gets the alert, or give none."));
		refuse(fields);

		User actor = caller();
		SignInOptions options = new SignInOptions(body.passwordLabel(), body.adminAlert(), body.recipients());
		run("Can't save the sign-in options", () -> {
			service().saveOptions(options, actor);
			return null;
		});
		return overview();
	}

	/**
	 * Puts the providers' buttons in a new order. Checks, in order: the body, a null id included ({@code 400}),
	 * {@code ids} ({@code 422}), then {@code SignInProviders}' rules ({@code 409 refused}).
	 *
	 * @param body the providers' ids in the new order
	 * @return the screen, in the new order
	 */
	@PUT
	@Path("order")
	@Consumes(MediaType.APPLICATION_JSON)
	public Overview reorder(OrderBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the order as a JSON object.");
		if (body.ids() != null && body.ids().contains(null))
			throw ApiProblem.badRequest("Give each provider as its id.");
		if (body.ids() == null)
			refuse(List.of(new FieldError("ids", REQUIRED, "Give the providers' ids in their new order.")));

		User actor = caller();
		run("Can't reorder the sign-in providers", () -> {
			service().reorder(body.ids(), actor);
			return null;
		});
		return overview();
	}

	/**
	 * Add Provider's first step: a new provider's page, filled from its kind's preset and off. Nothing is stored or
	 * recorded until it's saved with {@code PUT /v1/admin/sign-in/providers/{id}}. Checks, in order: the body
	 * ({@code 400}), then the fields ({@code 422}), the id's own refusals included.
	 *
	 * @param body the kind and the id
	 * @param request the request, whose address the redirect address starts with when Healdan has no public one
	 * @return the new provider's page
	 */
	@POST
	@Path("providers")
	@Consumes(MediaType.APPLICATION_JSON)
	public ProviderView create(NewProvider body, @Context HttpServletRequest request) {
		if (body == null)
			throw ApiProblem.badRequest("Send the new provider as a JSON object.");
		List<FieldError> fields = new ArrayList<>();
		if (StringUtils.isBlank(body.id()))
			fields.add(new FieldError("id", REQUIRED, "Give the provider an id."));
		preset(fields, body.preset(), true);
		refuse(fields);

		User actor = caller();
		RedirectBase base = RedirectBase.of(request);
		return ProviderView.of(run("Can't add a sign-in provider",
				() -> service().create(body.id(), body.preset(), base, actor)));
	}

	/**
	 * @param id a provider's id
	 * @param request the request, whose address the redirect address starts with when Healdan has no public one
	 * @return its page, which says whether a client secret is stored, never the secret
	 */
	@GET
	@Path("providers/{id}")
	public ProviderView get(@PathParam("id") String id, @Context HttpServletRequest request) {
		return ProviderView.of(existing(id, RedirectBase.of(request)));
	}

	/**
	 * Saves a provider's page, with its group map, all or none: a new provider's first save, with {@code adding}
	 * true, adds it, and any other save changes a provider that exists. Checks, in order: the body, a row of the map
	 * that isn't one included ({@code 400}); the provider, for a save that doesn't add one ({@code 404}); the fields
	 * ({@code 422}: each member missing or blank, the secret when the save adds the provider, a kind that isn't one,
	 * and the id's own refusals when it does, {@code id-taken} for an id a provider has); then the rules ({@code 409}:
	 * {@code provider-linked} for the identity claim or the issuer while people are linked,
	 * {@code secret-key-missing} with {@code sealed}, and {@code SignInProviders}' other refusals, {@code refused},
	 * among them a provider removed while the save waited).
	 *
	 * @param id the provider's id, which a new provider takes
	 * @param body the page
	 * @param request the request, whose address the redirect address starts with when Healdan has no public one
	 * @return the provider's page, as saved
	 */
	@PUT
	@Path("providers/{id}")
	@Consumes(MediaType.APPLICATION_JSON)
	public ProviderView save(@PathParam("id") String id, ProviderBody body, @Context HttpServletRequest request) {
		if (body == null)
			throw ApiProblem.badRequest("Send the provider as a JSON object.");
		List<GroupMapping> groups = groups(body.groups());

		// The page's intent, never the id's state, so a stale page can't change a provider added meanwhile under its
		// id, or add again one removed meanwhile
		boolean adding = Boolean.TRUE.equals(body.adding());
		if (!adding)
			checkProvider(id);
		List<FieldError> fields = new ArrayList<>();
		required(fields, "label", body.label(), "The label can't be empty.");
		if (body.enabled() == null)
			fields.add(new FieldError("enabled", REQUIRED, "Say whether people can sign in through the provider."));
		required(fields, "issuer", body.issuer(), "The issuer address can't be empty.");
		required(fields, "clientId", body.clientId(), "The client id can't be empty.");
		if (adding && StringUtils.isBlank(body.secret()))
			fields.add(new FieldError("secret", REQUIRED, "The client secret can't be empty."));
		required(fields, "identityClaim", body.identityClaim(), "The identity claim can't be empty.");
		required(fields, "usernameClaim", body.usernameClaim(), "The username claim can't be empty.");
		required(fields, "emailClaim", body.emailClaim(), "The email claim can't be empty.");
		required(fields, "groupsClaim", body.groupsClaim(), "The groups claim can't be empty.");
		if (body.linkByEmail() == null)
			fields.add(new FieldError("linkByEmail", REQUIRED,
					"Say whether a first sign-in is matched to an account by email."));
		if (groups == null)
			fields.add(new FieldError("groups", REQUIRED, "Give the group map, or no rows."));
		preset(fields, body.preset(), false);
		refuse(fields);

		ProviderDraft draft = new ProviderDraft(body.label(), body.enabled(), body.issuer(), body.clientId(),
				body.secret(), body.identityClaim(), body.usernameClaim(), body.emailClaim(), body.groupsClaim(),
				body.linkByEmail(), groups, body.preset());
		boolean newKey = Boolean.TRUE.equals(body.newKey());
		User actor = caller();
		RedirectBase base = RedirectBase.of(request);
		return ProviderView.of(run("Can't save the sign-in provider " + id,
				() -> service().save(id, draft, adding, newKey, base, actor)));
	}

	/**
	 * Removes a provider nobody is linked to, with its settings and group map; {@code 409 provider-linked} while
	 * anyone is.
	 *
	 * @param id a provider's id
	 * @return {@code 204}
	 */
	@DELETE
	@Path("providers/{id}")
	public Response remove(@PathParam("id") String id) {
		checkProvider(id);
		User actor = caller();
		run("Can't remove the sign-in provider " + id, () -> {
			service().remove(id, actor);
			return null;
		});
		return Response.noContent().build();
	}

	/**
	 * Turn On and Turn Off: changes whether people can sign in through the provider, and nothing else, from the
	 * provider as stored, so a page read before another administrator's save can't undo it. The secret and the last
	 * Check stay. Checks, in order: the body ({@code 400}), the provider ({@code 404}), {@code enabled}
	 * ({@code 422 required}), then {@code SignInProviders}' rules, which a stored value that no longer passes them
	 * refuses as the page's Save would ({@code 409 refused}).
	 *
	 * @param id a provider's id
	 * @param body whether people can sign in through it
	 * @param request the request, whose address the redirect address starts with when Healdan has no public one
	 * @return the provider's page, as saved
	 */
	@POST
	@Path("providers/{id}/enabled")
	@Consumes(MediaType.APPLICATION_JSON)
	public ProviderView setEnabled(@PathParam("id") String id, EnabledBody body, @Context HttpServletRequest request) {
		if (body == null)
			throw ApiProblem.badRequest("Send whether the provider is on as a JSON object.");
		checkProvider(id);
		if (body.enabled() == null)
			refuse(List.of(new FieldError("enabled", REQUIRED,
					"Say whether people can sign in through the provider.")));

		User actor = caller();
		RedirectBase base = RedirectBase.of(request);
		return ProviderView.of(run("Can't turn the sign-in provider " + id + (body.enabled() ? " on" : " off"),
				() -> service().setEnabled(id, body.enabled(), base, actor)));
	}

	/**
	 * Check: asks the provider, with the saved values, whether a sign-in through it would work, and keeps when it ran
	 * and what it found, for the list.
	 *
	 * @param id a provider's id
	 * @param request the request, whose address the redirect address starts with when Healdan has no public one
	 * @return what it found
	 */
	@POST
	@Path("providers/{id}/check")
	public CheckView check(@PathParam("id") String id, @Context HttpServletRequest request) {
		checkProvider(id);
		User actor = caller();
		RedirectBase base = RedirectBase.of(request);
		return CheckView.of(run("Can't check the sign-in provider " + id, () -> service().check(id, base, actor)));
	}

	/**
	 * The Linked People tab: the people linked to the provider, by username.
	 *
	 * @param id a provider's id
	 * @param q only the people whose username or name holds it, in any case, the whitespace at either end left out
	 * @param offset how many people to skip
	 * @param limit the most to return
	 * @return a page of them
	 */
	@GET
	@Path("providers/{id}/linked")
	public com.logicaldoc.healdan.api.model.Page<LinkedView> linked(@PathParam("id") String id,
			@QueryParam("q") String q, @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
		Paging paging = Paging.of(offset, limit);
		checkProvider(id);
		Page<LinkedRow> page = run("Can't list the people linked to the sign-in provider " + id,
				() -> service().linked(id, q, paging.offset(), paging.limit()));
		return new com.logicaldoc.healdan.api.model.Page<>(page.items().stream().map(LinkedView::of).toList(),
				paging.offset(), paging.limit(), page.total());
	}

	/**
	 * Unlink Everyone: each person linked to the provider signs in with a temporary password from now on, emailed
	 * when outgoing email is set up.
	 *
	 * @param id a provider's id
	 * @return each person unlinked, with their temporary password when it wasn't emailed
	 */
	@POST
	@Path("providers/{id}/unlink-all")
	public UnlinkedEveryone unlinkEveryone(@PathParam("id") String id) {
		checkProvider(id);
		User actor = caller();
		return new UnlinkedEveryone(run("Can't unlink everyone from the sign-in provider " + id,
				() -> service().unlinkEveryone(id, actor)).stream().map(UnlinkedPerson::of).toList());
	}

	/**
	 * A call to {@link SignInAdministration}, its typed refusals answered with their codes: an id refused
	 * {@code 422 validation} on {@code id} ({@code invalid}, {@code id-reserved} or {@code id-taken}),
	 * {@code 409 provider-linked}, {@code 409 not-linked} and {@code 409 secret-key-missing} with {@code sealed}. Its
	 * other refusals go to the {@code ProblemMapper}, as {@code 409 refused}.
	 *
	 * @param failure what couldn't be done, for the log, when the call fails at the data layer
	 * @param call the call
	 * @return what it returned
	 */
	static <T> T run(String failure, PeopleRequests.Call<T> call) {
		try {
			return call.run();
		} catch (IdRefused e) {
			String code = switch (e.reason()) {
			case INVALID -> "invalid";
			case RESERVED -> "id-reserved";
			case TAKEN -> "id-taken";
			};
			throw ApiProblem.validation(List.of(new FieldError("id", code, e.getMessage())));
		} catch (ProviderLinked e) {
			throw ApiProblem.conflict("provider-linked", e.getMessage());
		} catch (NotLinked e) {
			throw ApiProblem.conflict("not-linked", e.getMessage());
		} catch (SignInProviders.SecretKeyMissing e) {
			throw ApiProblem.conflict("secret-key-missing", e.getMessage()).with("sealed", e.sealed());
		} catch (PersistenceException e) {
			// A rule's refusal is a veto, which the ProblemMapper answers 409 refused, wrapped or not
			throw new IllegalStateException(failure, e);
		}
	}

	private static Overview overviewNow() throws PersistenceException {
		return new Overview(service().providers().stream().map(ProviderRowView::of).toList(),
				OptionsView.of(service().options()), OutgoingEmail.isSetUp());
	}

	/**
	 * @return the group map, null when it wasn't sent
	 * @throws ApiProblem {@code 400 bad-request} for a row that's null or names no group
	 */
	private static List<GroupMapping> groups(List<MapEntry> rows) {
		if (rows == null)
			return null;
		List<GroupMapping> groups = new ArrayList<>();
		for (MapEntry row : rows) {
			if (row == null || row.groupId() == null)
				throw ApiProblem.badRequest("Give each row of the group map as a provider group and a group's id.");
			groups.add(new GroupMapping(row.value(), row.groupId()));
		}
		return groups;
	}

	/**
	 * Adds a field error for a kind that isn't one Add Provider offers, or for none when one is needed
	 */
	private static void preset(List<FieldError> fields, String preset, boolean needed) {
		if (preset == null) {
			if (needed)
				fields.add(new FieldError("preset", REQUIRED, "Choose the kind of provider."));
		} else if (!PRESETS.contains(preset))
			fields.add(new FieldError("preset", "invalid", "The kind is entra, authentik or other."));
	}

	private static void required(List<FieldError> fields, String field, String value, String detail) {
		if (StringUtils.isBlank(value))
			fields.add(new FieldError(field, REQUIRED, detail));
	}

	/**
	 * @throws ApiProblem {@code 422 validation} for the fields, if there are any
	 */
	private static void refuse(List<FieldError> fields) {
		if (!fields.isEmpty())
			throw ApiProblem.validation(fields);
	}

	/**
	 * @return the provider's page
	 * @throws ApiProblem {@code 404 not-found} unless a provider has the id
	 */
	private static ProviderDetail existing(String id, RedirectBase base) {
		ProviderDetail provider = run("Can't read the sign-in provider", () -> service().provider(id, base));
		if (provider == null)
			throw notFound();
		return provider;
	}

	/**
	 * @throws ApiProblem {@code 404 not-found} unless a provider has the id
	 */
	private static void checkProvider(String id) {
		if (SignInProviders.get().find(id).isEmpty())
			throw notFound();
	}

	private static ApiProblem notFound() {
		// The id isn't echoed: it's what the request typed
		return ApiProblem.notFound("There's no such sign-in provider.");
	}

	private static SignInAdministration service() {
		return SignInAdministration.get();
	}

	private static User caller() {
		return Caller.current().user();
	}
}
