// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.properties.BuiltIn;
import com.logicaldoc.healdan.admin.properties.Busy;
import com.logicaldoc.healdan.admin.properties.ChoiceEdit;
import com.logicaldoc.healdan.admin.properties.ChoiceRow;
import com.logicaldoc.healdan.admin.properties.ClassColumns;
import com.logicaldoc.healdan.admin.properties.ClassOptions;
import com.logicaldoc.healdan.admin.properties.ClassRow;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.admin.properties.CustomProperty;
import com.logicaldoc.healdan.admin.properties.InUse;
import com.logicaldoc.healdan.admin.properties.IsDefault;
import com.logicaldoc.healdan.admin.properties.NotFound;
import com.logicaldoc.healdan.admin.properties.SubclassRow;
import com.logicaldoc.healdan.admin.properties.WordUse;
import com.logicaldoc.healdan.api.ApiProblem;
import com.logicaldoc.healdan.api.Caller;
import com.logicaldoc.healdan.api.admin.PropertiesView.BuiltInView;
import com.logicaldoc.healdan.api.admin.PropertiesView.ChoiceChange;
import com.logicaldoc.healdan.api.admin.PropertiesView.ClassView;
import com.logicaldoc.healdan.api.admin.PropertiesView.ColumnsBody;
import com.logicaldoc.healdan.api.admin.PropertiesView.CustomView;
import com.logicaldoc.healdan.api.admin.PropertiesView.NameBody;
import com.logicaldoc.healdan.api.admin.PropertiesView.NamedSearchFolder;
import com.logicaldoc.healdan.api.admin.PropertiesView.NewPropertyBody;
import com.logicaldoc.healdan.api.admin.PropertiesView.OrderBody;
import com.logicaldoc.healdan.api.admin.PropertiesView.PropertiesPage;
import com.logicaldoc.healdan.api.admin.PropertiesView.PropertyChangeBody;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * {@code /v1/admin/properties}: Settings &gt; Properties (Admin app Stage 2 spec sections 7.7 and 8.1), its Class and
 * Subclass lists through {@link ClassOptions} and its custom properties through {@link CustomProperties}, which check
 * every change, make it under the lists' lock and record it. The routes record nothing and open no transaction. Every
 * route answers the page as it is now.
 * <p>
 * A Class, a Subclass and a custom property are named in the query ({@code class}, {@code subclass}, {@code name}),
 * never in the path: a Class's name is whatever an administrator types, and Tomcat refuses an encoded slash in a path
 * while CXF reads a semicolon there as a matrix parameter. A custom property's internal name would fit a path, but
 * {@code custom/order} would then also be the property named {@code order}.
 * <p>
 * The checks come in the contract's order: the body and the query ({@code 400}), the word or property
 * ({@code 404 not-found}), the fields ({@code 422 validation}, each by the body's member: a custom property's label is
 * {@code label}, and a name another word has is {@code name-taken}), then the rules ({@code 409}: {@code in-use} with
 * what holds it, {@code is-default}, {@code built-in}, {@code busy} and {@code refused}). A change that loses
 * Hibernate's version check of the profile's template to another store of it is {@code busy} too, as nothing changed
 * and the same change can be tried again.
 */
@Component
@Path("/v1/admin/properties")
@AdminRoute(AdminArea.SETTINGS)
@Produces(MediaType.APPLICATION_JSON)
public class AdminPropertiesResource {

	private static final String REQUIRED = FieldRefusal.REQUIRED;

	/** The code a name another word of the list has is answered with */
	static final String NAME_TAKEN = "name-taken";

	/** The service's field of a custom property's label, which the body names {@code label} */
	private static final String SERVICE_NAME = "name";

	private static final String LABEL = "label";

	private static final String KIND = "kind";

	private static final String EACH_CLASS = "Give each Class as text.";

	/**
	 * @return the page: the Classes with their Subclasses, the custom properties with their choices, and the built-in
	 *         properties
	 */
	@GET
	public PropertiesPage page() {
		return run("Can't read the properties", AdminPropertiesResource::pageNow);
	}

	// Classes

	/**
	 * Add Class: at the end of the list.
	 *
	 * @param body its name
	 * @return the page
	 */
	@POST
	@Path("classes")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage addClass(NameBody body) {
		checkBody(body);
		User actor = caller();
		return change("Can't add a Class", () -> classes().addClass(body.name(), actor));
	}

	/**
	 * Renames a Class, and every holder of its name with it.
	 *
	 * @param docClass the Class, as its name is now
	 * @param body its new name
	 * @return the page
	 */
	@PUT
	@Path("classes")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage renameClass(@QueryParam("class") String docClass, NameBody body) {
		checkBody(body);
		named(docClass, "class", "Class");
		User actor = caller();
		return change("Can't rename a Class", () -> classes().renameClass(docClass, body.name(), actor));
	}

	/**
	 * Removes a Class nothing holds, with its Subclasses.
	 *
	 * @param docClass the Class
	 * @return the page
	 */
	@DELETE
	@Path("classes")
	public PropertiesPage removeClass(@QueryParam("class") String docClass) {
		named(docClass, "class", "Class");
		User actor = caller();
		return change("Can't remove a Class", () -> classes().removeClass(docClass, actor));
	}

	/**
	 * Puts the Classes in a new order.
	 *
	 * @param body every Class, once each, in the new order
	 * @return the page
	 */
	@PUT
	@Path("classes/order")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage orderClasses(OrderBody body) {
		List<String> names = order(body);
		User actor = caller();
		return change("Can't reorder the Classes", () -> classes().orderClasses(names, actor));
	}

	/**
	 * Gives a Class the list columns its folders show.
	 *
	 * @param docClass the Class
	 * @param body the column ids, in order
	 * @return the page
	 */
	@PUT
	@Path("classes/columns")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage setClassColumns(@QueryParam("class") String docClass, ColumnsBody body) {
		// The query's 400 before the body's, and the Class's 404 before the columns' 422
		named(docClass, "class", "Class");
		if (body == null)
			throw ApiProblem.badRequest("Send the columns as a JSON object.");
		noNulls(body.columns(), "Give each column as text.");
		User actor = caller();
		return change("Can't set a Class's columns", () -> columns().set(docClass, body.columns(), actor));
	}

	/**
	 * Takes a Class's own list columns away, so its folders show the firm's default.
	 *
	 * @param docClass the Class
	 * @return the page
	 */
	@DELETE
	@Path("classes/columns")
	public PropertiesPage clearClassColumns(@QueryParam("class") String docClass) {
		named(docClass, "class", "Class");
		User actor = caller();
		return change("Can't clear a Class's columns", () -> columns().clear(docClass, actor));
	}

	// Subclasses

	/**
	 * Add Subclass: at the end of a Class's list.
	 *
	 * @param docClass the Class
	 * @param body its name
	 * @return the page
	 */
	@POST
	@Path("subclasses")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage addSubclass(@QueryParam("class") String docClass, NameBody body) {
		checkBody(body);
		named(docClass, "class", "Class");
		User actor = caller();
		return change("Can't add a Subclass", () -> classes().addSubclass(docClass, body.name(), actor));
	}

	/**
	 * Renames a Class's Subclass, and every holder of the two with it.
	 *
	 * @param docClass the Class
	 * @param subclass the Subclass, as its name is now
	 * @param body its new name
	 * @return the page
	 */
	@PUT
	@Path("subclasses")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage renameSubclass(@QueryParam("class") String docClass,
			@QueryParam("subclass") String subclass, NameBody body) {
		checkBody(body);
		named(docClass, "class", "Class");
		named(subclass, "subclass", "Subclass");
		User actor = caller();
		return change("Can't rename a Subclass",
				() -> classes().renameSubclass(docClass, subclass, body.name(), actor));
	}

	/**
	 * Removes a Class's Subclass nothing holds with it.
	 *
	 * @param docClass the Class
	 * @param subclass the Subclass
	 * @return the page
	 */
	@DELETE
	@Path("subclasses")
	public PropertiesPage removeSubclass(@QueryParam("class") String docClass,
			@QueryParam("subclass") String subclass) {
		named(docClass, "class", "Class");
		named(subclass, "subclass", "Subclass");
		User actor = caller();
		return change("Can't remove a Subclass", () -> classes().removeSubclass(docClass, subclass, actor));
	}

	/**
	 * Puts a Class's Subclasses in a new order.
	 *
	 * @param docClass the Class
	 * @param body every Subclass of it, once each, in the new order
	 * @return the page
	 */
	@PUT
	@Path("subclasses/order")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage orderSubclasses(@QueryParam("class") String docClass, OrderBody body) {
		// The query's 400 before the order's 422
		named(docClass, "class", "Class");
		List<String> names = order(body);
		User actor = caller();
		return change("Can't reorder the Subclasses", () -> classes().orderSubclasses(docClass, names, actor));
	}

	// Custom properties

	/**
	 * Add Property: after the others.
	 *
	 * @param body its label, kind, a List's choices and the Classes it applies to
	 * @return the page
	 */
	@POST
	@Path("custom")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage addProperty(NewPropertyBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the property as a JSON object.");
		noNulls(body.choices(), "Give each choice as text.");
		noNulls(body.classes(), EACH_CLASS);
		PropertyKind kind = kind(body.kind());
		boolean unknownKind = body.kind() != null && kind == null;
		User actor = caller();
		return change("Can't add a property", () -> {
			try {
				custom().add(body.label(), kind, body.choices(), body.classes(), actor);
			} catch (FieldRefusal e) {
				// A kind that isn't one went to the service as none, which it refuses as required
				throw unknownKind ? withKindInvalid(e) : e;
			}
		}, AdminPropertiesResource::labelField);
	}

	/**
	 * A custom property's Edit: its label, a List's choices and the Classes it applies to. The kind never changes.
	 *
	 * @param name its internal name
	 * @param body its label, for a List its choices as the edit leaves them, and the Classes it applies to, which stay as
	 *        they are when left out
	 * @return the page
	 */
	@PUT
	@Path("custom")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage editProperty(@QueryParam("name") String name, PropertyChangeBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the property as a JSON object.");
		if (body.choices() != null && body.choices().contains(null))
			throw ApiProblem.badRequest("Give each choice as an object.");
		Optional<List<String>> classes = classes(body.classes());
		named(name, "name", "custom property");
		List<ChoiceEdit> edits = body.choices() == null ? null
				: body.choices().stream().map((ChoiceChange c) -> new ChoiceEdit(c.from(), c.to())).toList();
		User actor = caller();
		return change("Can't change a property", () -> custom().edit(name, body.label(), edits, classes, actor),
				AdminPropertiesResource::labelField);
	}

	/**
	 * Removes a custom property nothing holds a value of.
	 *
	 * @param name its internal name
	 * @return the page
	 */
	@DELETE
	@Path("custom")
	public PropertiesPage removeProperty(@QueryParam("name") String name) {
		named(name, "name", "custom property");
		User actor = caller();
		return change("Can't remove a property", () -> custom().remove(name, actor));
	}

	/**
	 * Clear Hidden Values: takes a custom property's own values off every document and folder whose Class it doesn't
	 * apply to, the Trash's included, but a folder's that still shows below it. It can't be undone.
	 *
	 * @param name its internal name
	 * @param choice for a List, one choice, to clear only the values that are it; null for every value
	 * @return the page
	 */
	@DELETE
	@Path("custom/hidden")
	public PropertiesPage clearHidden(@QueryParam("name") String name, @QueryParam("choice") String choice) {
		named(name, "name", "custom property");
		User actor = caller();
		return change("Can't clear a property's hidden values", () -> custom().clearHidden(name, choice, actor));
	}

	/**
	 * Puts the custom properties in a new order, after the built-in ones.
	 *
	 * @param body every custom property's internal name, once each, in the new order
	 * @return the page
	 */
	@PUT
	@Path("custom/order")
	@Consumes(MediaType.APPLICATION_JSON)
	public PropertiesPage orderProperties(OrderBody body) {
		List<String> names = order(body);
		User actor = caller();
		return change("Can't reorder the properties", () -> custom().order(names, actor));
	}

	/** A change through a service, which returns nothing this route answers */
	@FunctionalInterface
	interface Change {
		void run() throws PersistenceException;
	}

	private static PropertiesPage change(String failure, Change call) {
		return change(failure, call, UnaryOperator.identity());
	}

	/**
	 * Makes the change, then answers the page as it is now
	 *
	 * @param fields renames the service's fields to the body's members
	 */
	private static PropertiesPage change(String failure, Change call, UnaryOperator<String> fields) {
		run(failure, () -> {
			call.run();
			return null;
		}, fields);
		return run("Can't read the properties", AdminPropertiesResource::pageNow);
	}

	static <T> T run(String failure, PeopleRequests.Call<T> call) {
		return run(failure, call, UnaryOperator.identity());
	}

	/**
	 * A call to {@link ClassOptions} or {@link CustomProperties}, its typed refusals answered with their codes: a
	 * field refusal {@code 422 validation} (a taken name {@code name-taken}), {@link NotFound} {@code 404},
	 * {@link InUse} {@code 409 in-use} with its holders and the first search folders in the way, {@link IsDefault}
	 * {@code 409 is-default}, {@link BuiltIn} {@code 409 built-in}, and {@link Busy}, or a version check of the
	 * template lost to another store of it, {@code 409 busy}, its {@code detail} saying what held the change. Its other
	 * refusals go to the {@code ProblemMapper}, as {@code 409 refused}.
	 */
	private static <T> T run(String failure, PeopleRequests.Call<T> call, UnaryOperator<String> fields) {
		try {
			return call.run();
		} catch (FieldRefusal e) {
			throw ApiProblem.validation(e.fields().stream()
					.map(field -> new FieldError(fields.apply(field.name()),
							FieldRefusal.TAKEN.equals(field.code()) ? NAME_TAKEN : field.code(), field.message()))
					.toList());
		} catch (NotFound e) {
			throw ApiProblem.notFound(e.getMessage());
		} catch (InUse e) {
			WordUse use = e.use();
			throw ApiProblem.conflict("in-use", e.getMessage()).with("documents", use.documents())
					.with("folders", use.folders()).with("searchFolders", use.searchFolders())
					.with("inTrash", use.inTrash())
					.with("searchFolderNames", e.rules().first().stream().map(NamedSearchFolder::of).toList());
		} catch (IsDefault e) {
			throw ApiProblem.conflict("is-default", e.getMessage());
		} catch (BuiltIn e) {
			throw ApiProblem.conflict("built-in", e.getMessage());
		} catch (Busy e) {
			throw ApiProblem.conflict("busy", e.getMessage());
		} catch (PersistenceException e) {
			if (stale(e))
				throw busy();
			// A rule's refusal is a veto, which the ProblemMapper answers 409 refused, wrapped or not
			throw new IllegalStateException(failure, e);
		} catch (RuntimeException e) {
			if (stale(e))
				throw busy();
			throw e;
		}
	}

	/** A version check lost to another store of the same row */
	private static ApiProblem busy() {
		return ApiProblem.conflict("busy", Busy.CHANGED);
	}

	/**
	 * @return true if a store lost Hibernate's version check: another store of the same row committed first, and
	 *         nothing of this change was kept
	 */
	static boolean stale(Throwable thrown) {
		for (Throwable t = thrown; t != null; t = t.getCause() == t ? null : t.getCause())
			if (t instanceof OptimisticLockingFailureException || t instanceof org.hibernate.StaleStateException
					|| t instanceof jakarta.persistence.OptimisticLockException)
				return true;
		return false;
	}

	private static PropertiesPage pageNow() throws PersistenceException {
		Map<String, List<SubclassRow>> subclasses = classes().subclassesByClass();
		List<ClassRow> rows = classes().classes();
		// After the Classes: a rename that commits between the two leaves the old name on the page, whose next change is a
		// 404, never the new name without the columns the rename carried to it
		Map<String, List<String>> layouts = columns().all();
		Map<String, List<PropertyColumn>> properties = PropertyScope.get()
				.columnsForEach(rows.stream().map(ClassRow::name).toList());
		List<ClassView> classList = new ArrayList<>();
		for (ClassRow row : rows)
			classList.add(ClassView.of(row, subclasses.getOrDefault(row.name(), List.of()), layouts.get(row.name()),
					properties.get(row.name())));
		List<CustomView> customList = new ArrayList<>();
		for (CustomProperty property : custom().list()) {
			List<ChoiceRow> choices;
			try {
				choices = property.kind() == PropertyKind.LIST ? custom().choices(property) : List.of();
			} catch (NotFound gone) {
				// Removed by another administrator since the list was read: the page as it is now hasn't it
				continue;
			}
			customList.add(CustomView.of(property, choices));
		}
		return new PropertiesPage(classList, customList, custom().builtIn().stream().map(BuiltInView::of).toList());
	}

	/** The service names a custom property's label {@code name}; the body {@code label} */
	private static String labelField(String field) {
		return SERVICE_NAME.equals(field) ? LABEL : field;
	}

	/** @return the refusal with its {@code kind} said as a kind that isn't one */
	private static FieldRefusal withKindInvalid(FieldRefusal refusal) {
		return new FieldRefusal(refusal.fields().stream()
				.map(field -> KIND.equals(field.name()) ? new FieldRefusal.Field(KIND, FieldRefusal.INVALID,
						"The kind is " + String.join(", ", Arrays.stream(PropertyKind.values()).map(Enum::name)
								.toList()) + ".")
						: field)
				.toList());
	}

	/** @return the kind it names, or null for none or one that isn't one */
	private static PropertyKind kind(String kind) {
		if (kind == null)
			return null;
		return Arrays.stream(PropertyKind.values()).filter(k -> k.name().equals(kind)).findFirst().orElse(null);
	}

	/**
	 * @return an edit's Classes as {@link CustomProperties#edit} takes them: null when they weren't sent, and empty for a
	 *         JSON null, every Class
	 * @throws ApiProblem {@code 400} for what isn't a list of text
	 */
	private static Optional<List<String>> classes(JsonNode sent) {
		if (sent == null)
			return null;
		if (sent.isNull())
			return Optional.empty();
		if (!sent.isArray())
			throw ApiProblem.badRequest("Give the Classes as a list, or null for every Class.");
		List<String> classes = new ArrayList<>();
		for (JsonNode word : sent) {
			if (!word.isTextual())
				throw ApiProblem.badRequest(EACH_CLASS);
			classes.add(word.textValue());
		}
		return Optional.of(classes);
	}

	/**
	 * @return the order's names
	 * @throws ApiProblem {@code 400} for no body or a null name; {@code 422 required} for no names
	 */
	private static List<String> order(OrderBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the order as a JSON object.");
		noNulls(body.names(), "Give each name as text.");
		if (body.names() == null)
			throw ApiProblem.validation(List.of(new FieldError("names", REQUIRED, "Give the names in their new order.")));
		return body.names();
	}

	private static void checkBody(NameBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the name as a JSON object.");
	}

	/**
	 * @throws ApiProblem {@code 400 bad-request} when the query doesn't name what the route acts on
	 */
	private static void named(String value, String parameter, String what) {
		if (value == null)
			throw ApiProblem.badRequest("Name the %s in the query's %s.".formatted(what, parameter));
	}

	private static void noNulls(List<?> values, String detail) {
		if (values != null && values.contains(null))
			throw ApiProblem.badRequest(detail);
	}

	private static ClassOptions classes() {
		return ClassOptions.get();
	}

	private static ClassColumns columns() {
		return ClassColumns.get();
	}

	private static CustomProperties custom() {
		return CustomProperties.get();
	}

	private static User caller() {
		return Caller.current().user();
	}
}
