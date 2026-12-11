// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { createRootRoute, createRoute, createRouter, type ErrorComponentProps, type RouterHistory } from '@tanstack/react-router'
import { ErrorPanel, parseSearch, stringifySearch } from '@healdan/shell'
import { aboutSearch, ADMIN_BASE, propertiesSearch, routes, searchIndexSearch } from './addresses'
import { Frame } from './frame/Frame'
import { AuditView, auditSearch } from './views/AuditView'
import { BackendsView, backendsSearch } from './views/BackendsView'
import { BackendView } from './views/BackendView'
import { CheckedOutView, checkedOutSearch } from './views/CheckedOutView'
import { ClientView, clientSearch } from './views/ClientView'
import { ClientsView, clientsSearch } from './views/ClientsView'
import { AboutView } from './views/AboutView'
import { AccessSettingsView } from './views/AccessSettingsView'
import { DashboardView } from './views/DashboardView'
import { DocumentSettingsView } from './views/DocumentSettingsView'
import { EmailMessagesView } from './views/EmailMessagesView'
import { EmailSettingsView } from './views/EmailSettingsView'
import { ErrorsView, errorsSearch } from './views/ErrorsView'
import { FirmSettingsView } from './views/FirmSettingsView'
import { GroupsView, groupsSearch } from './views/GroupsView'
import { GroupView } from './views/GroupView'
import { IndexingSettingsView } from './views/IndexingSettingsView'
import { JobsView } from './views/JobsView'
import { MattersView, mattersSearch } from './views/MattersView'
import { MatterView, matterSearch } from './views/MatterView'
import { SearchIndexView } from './views/SearchIndexView'
import { PropertiesView } from './views/PropertiesView'
import { ProviderView, providerSearch } from './views/ProviderView'
import { ServerLogView, serverLogSearch } from './views/ServerLogView'
import { SignedInView, signedInSearch } from './views/SignedInView'
import { SignInView } from './views/SignInView'
import { StoresView, storesSearch } from './views/StoresView'
import { StoreView, storeSearch } from './views/StoreView'
import { TemplatesView, templatesSearch } from './views/TemplatesView'
import { TemplateView } from './views/TemplateView'
import { UsersView, usersSearch } from './views/UsersView'
import { UserView, userSearch } from './views/UserView'
import { NotFoundView } from './views/NotFoundView'

// The frame holds every page, and an address no page has is said in the frame, in the app's own words. A page reads only
// the parameters its route's validateSearch takes, so whatever else an address carries is ignored.
const rootRoute = createRootRoute({ component: Frame, notFoundComponent: NotFoundView })

const dashboardRoute = createRoute({ getParentRoute: () => rootRoute, path: routes.dashboard, component: DashboardView })

// /clients: every client, its words and order in the address (ClientsView); /clients/$id, a client's page, the order of
// its matters in the address (ClientView), which says itself when the id names no client.
const clientsRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.clients,
  validateSearch: clientsSearch,
  component: function ClientsRoute() {
    return <ClientsView search={clientsRoute.useSearch()} />
  },
})

const clientRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.client,
  validateSearch: clientSearch,
  component: function ClientRoute() {
    return <ClientView id={clientRoute.useParams().id} search={clientRoute.useSearch()} />
  },
})

// /matters: every matter, its order and filters in the address (MattersView).
const mattersRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.matters,
  validateSearch: mattersSearch,
  component: function MattersRoute() {
    return <MattersView search={mattersRoute.useSearch()} />
  },
})

// /matters/$id: a matter's page, its tab in the address (MatterView); /templates, every workspace template, its order and
// tab (Deleted, Stage 2 spec 7.12) in the address, and /templates/$id, a template's page, each saying itself when the id
// names nothing
const matterRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.matter,
  validateSearch: matterSearch,
  component: function MatterRoute() {
    return <MatterView id={matterRoute.useParams().id} search={matterRoute.useSearch()} />
  },
})

const templatesRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.templates,
  validateSearch: templatesSearch,
  component: function TemplatesRoute() {
    return <TemplatesView search={templatesRoute.useSearch()} />
  },
})

const templateRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.template,
  component: function TemplateRoute() {
    return <TemplateView id={templateRoute.useParams().id} />
  },
})

// /stores: every Store, and the Stores in the Trash (StoresView); /stores/$id, a Store's page, its tab and the order of its
// matters in the address (StoreView), which says itself when the id names no live Store
const storesRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.stores,
  validateSearch: storesSearch,
  component: function StoresRoute() {
    return <StoresView search={storesRoute.useSearch()} />
  },
})

const storeRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.store,
  validateSearch: storeSearch,
  component: function StoreRoute() {
    return <StoreView id={storeRoute.useParams().id} search={storeRoute.useSearch()} />
  },
})

// /backends: every storage backend, the files with no Store and the storage settings (BackendsView); /backends/$id, a
// backend's page (BackendView), which says itself when the id names no backend
const backendsRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.backends,
  validateSearch: backendsSearch,
  component: function BackendsRoute() {
    return <BackendsView search={backendsRoute.useSearch()} />
  },
})

const backendRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.backend,
  component: function BackendRoute() {
    return <BackendView id={backendRoute.useParams().id} />
  },
})

// /users: every person, their filters and order in the address (UsersView); /users/$id, a person's page, its tab in the
// address (UserView), which says itself when the id names nobody
const usersRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.users,
  validateSearch: usersSearch,
  component: function UsersRoute() {
    return <UsersView search={usersRoute.useSearch()} />
  },
})

const userRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.user,
  validateSearch: userSearch,
  component: function UserRoute() {
    return <UserView id={userRoute.useParams().id} search={userRoute.useSearch()} />
  },
})

// /groups: every group but the people's own, its words in the address (GroupsView); /groups/$id, a group's page with its
// members (GroupView), which says itself when the id names no group
const groupsRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.groups,
  validateSearch: groupsSearch,
  component: function GroupsRoute() {
    return <GroupsView search={groupsRoute.useSearch()} />
  },
})

const groupRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.group,
  component: function GroupRoute() {
    return <GroupView id={groupRoute.useParams().id} />
  },
})

// /errors: each kind of fault the server logged, how far back, its filters and the open fault in the address (ErrorsView);
// /server-log, a log's lines, the log, level and words in the address (ServerLogView); /audit, what was done, its filters
// in the address (AuditView); /jobs, every background job (JobsView)
const errorsRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.errors,
  validateSearch: errorsSearch,
  component: function ErrorsRoute() {
    return <ErrorsView search={errorsRoute.useSearch()} />
  },
})

const serverLogRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.serverLog,
  validateSearch: serverLogSearch,
  component: function ServerLogRoute() {
    return <ServerLogView search={serverLogRoute.useSearch()} />
  },
})

const auditRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.audit,
  validateSearch: auditSearch,
  component: function AuditRoute() {
    return <AuditView search={auditRoute.useSearch()} />
  },
})

const jobsRoute = createRoute({ getParentRoute: () => rootRoute, path: routes.jobs, component: JobsView })

// /checked-out: everyone's check-outs, their filters and order in the address (CheckedOutView); /signed-in, the sessions
// open now, theirs too (SignedInView). Stage 2 spec 7.10 and 7.11
const checkedOutRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.checkedOut,
  validateSearch: checkedOutSearch,
  component: function CheckedOutRoute() {
    return <CheckedOutView search={checkedOutRoute.useSearch()} />
  },
})

const signedInRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.signedIn,
  validateSearch: signedInSearch,
  component: function SignedInRoute() {
    return <SignedInView search={signedInRoute.useSearch()} />
  },
})

// /search-index: the index's counts, the reindexes running and its tabs, the tab in the address, and the Reindex dialog's
// choice and what it's chosen on (SearchIndexView, P6-R18)
const searchIndexRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.searchIndex,
  validateSearch: searchIndexSearch,
  component: function SearchIndexRoute() {
    return <SearchIndexView search={searchIndexRoute.useSearch()} />
  },
})

// /sign-in: the sign-in providers, in their buttons' order, and the options below them (SignInView); /sign-in/provider, a
// provider's page, its id, its tab and a new one's kind, until its first save, in the query, never the path, as the id is
// the administrator's choice (ProviderView), which says itself when the id names no provider
const signInRoute = createRoute({ getParentRoute: () => rootRoute, path: routes.signIn, component: SignInView })

const providerRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.provider,
  validateSearch: providerSearch,
  component: function ProviderRoute() {
    return <ProviderView search={providerRoute.useSearch()} />
  },
})

// The Settings pages (Stage 2 spec 6.2), each its own address, with nothing in its query
const settingsFirmRoute = createRoute({ getParentRoute: () => rootRoute, path: routes.settingsFirm, component: FirmSettingsView })
const settingsAccessRoute = createRoute({ getParentRoute: () => rootRoute, path: routes.settingsAccess, component: AccessSettingsView })
const settingsEmailRoute = createRoute({ getParentRoute: () => rootRoute, path: routes.settingsEmail, component: EmailSettingsView })
// Settings > Email > Messages (issue #373): the list with its first message, or the message the address names by its key
const settingsEmailMessagesRoute = createRoute({ getParentRoute: () => rootRoute, path: routes.settingsEmailMessages, component: EmailMessagesView })
const settingsEmailMessageRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.settingsEmailMessage,
  component: function EmailMessageRoute() {
    return <EmailMessagesView messageKey={settingsEmailMessageRoute.useParams().key} />
  },
})
const settingsDocumentsRoute = createRoute({ getParentRoute: () => rootRoute, path: routes.settingsDocuments, component: DocumentSettingsView })

// Settings > Properties (spec 7.7): its tab in the query, each change made at once through a dialog, so no page Save
const settingsPropertiesRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.settingsProperties,
  validateSearch: propertiesSearch,
  component: function PropertiesRoute() {
    return <PropertiesView search={settingsPropertiesRoute.useSearch()} />
  },
})

// Settings > Indexing (spec 7.8), a Settings page with nothing in its query; Settings > About (spec 7.9), read-only, its
// tab in the query
const settingsIndexingRoute = createRoute({ getParentRoute: () => rootRoute, path: routes.settingsIndexing, component: IndexingSettingsView })

const settingsAboutRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: routes.settingsAbout,
  validateSearch: aboutSearch,
  component: function AboutRoute() {
    return <AboutView search={settingsAboutRoute.useSearch()} />
  },
})

const routeTree = rootRoute.addChildren([
  dashboardRoute,
  clientsRoute,
  clientRoute,
  mattersRoute,
  matterRoute,
  templatesRoute,
  templateRoute,
  usersRoute,
  userRoute,
  groupsRoute,
  groupRoute,
  storesRoute,
  storeRoute,
  backendsRoute,
  backendRoute,
  errorsRoute,
  serverLogRoute,
  auditRoute,
  jobsRoute,
  checkedOutRoute,
  signedInRoute,
  searchIndexRoute,
  signInRoute,
  providerRoute,
  settingsFirmRoute,
  settingsAccessRoute,
  settingsEmailRoute,
  settingsEmailMessagesRoute,
  settingsEmailMessageRoute,
  settingsDocumentsRoute,
  settingsPropertiesRoute,
  settingsIndexingRoute,
  settingsAboutRoute,
])

/**
 * A view that failed as it drew: the catalogue's short message and Try Again, which asks the server again for what the
 * views show and draws the view anew. Never the error's own text.
 */
export function RouteError({ error, reset }: ErrorComponentProps) {
  const queryClient = useQueryClient()
  return (
    <ErrorPanel
      error={error}
      onRetry={() => {
        void queryClient.invalidateQueries()
        reset()
      }}
    />
  )
}

// The parameters that can repeat, so they come as lists: the Audit Trail's kinds (?kind=document&kind=folder)
const REPEATED = ['kind']

// The app lives under /admin (ADMIN_BASE), served by AdminAppServlet. Addresses carry plain strings, as the User app's do
// (@healdan/shell's parseSearch), and those in REPEATED come as lists.
export function createAdminRouter(history?: RouterHistory) {
  return createRouter({
    routeTree,
    basepath: ADMIN_BASE,
    history,
    parseSearch: (search) => parseSearch(search, REPEATED),
    stringifySearch,
    defaultErrorComponent: RouteError,
  })
}

// Links, navigate() and the search hooks are typed from the routes above.
declare module '@tanstack/react-router' {
  interface Register {
    router: ReturnType<typeof createAdminRouter>
  }
}
