// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link, useRouterState, type RegisteredRouter, type RouteIds } from '@tanstack/react-router'
import { Icon, NavEntry, NavList, NavPane, NavSection, type IconName } from '@healdan/ui'
import { ADMIN_BASE, routes } from '../addresses'
import { useDashboardCounts, type AttentionCode } from '../queries'
import { plural, t } from '../strings'
import type { AdminStringKey } from '../strings/en-US'

/**
 * A screen's address, as the router knows it, so only a shipped screen has one. Every page is a child of the root, so
 * its route's id is its path.
 */
export type NavRoute = Exclude<RouteIds<RegisteredRouter['routeTree']>, '__root__'>

export interface NavItem {
  label: AdminStringKey
  route: NavRoute
  icon: IconName
  /** The attention codes whose counts the entry shows, added up, where something needs attention there */
  count?: readonly AttentionCode[]
}

export interface NavGroup {
  /** The group's heading; null for what stands above the groups, as the Dashboard does */
  group: AdminStringKey | null
  items: readonly NavItem[]
}

/**
 * The left pane's screens, in groups, in the order spec 7.1 lists them. A screen joins only once its phase has shipped,
 * and a group with none isn't drawn.
 */
export const NAV: readonly NavGroup[] = [
  { group: null, items: [{ label: 'admin.dashboard.title', route: routes.dashboard, icon: 'dashboard' }] },
  {
    group: 'admin.nav.firm',
    items: [
      { label: 'admin.nav.clients', route: routes.clients, icon: 'building' },
      { label: 'admin.nav.matters', route: routes.matters, icon: 'briefcase' },
      { label: 'admin.nav.templates', route: routes.templates, icon: 'template' },
    ],
  },
  // Users and Groups, in Phase 4; Sign-In, in Stage 2's Phase 1
  {
    group: 'admin.nav.people',
    items: [
      { label: 'admin.nav.users', route: routes.users, icon: 'user' },
      { label: 'admin.nav.groups', route: routes.groups, icon: 'usersGroup' },
      { label: 'admin.nav.signIn', route: routes.signIn, icon: 'login' },
    ],
  },
  // Stores and Backends, in Phase 3: a backend that can't be reached, or is failing, needs attention
  {
    group: 'admin.nav.storage',
    items: [
      { label: 'admin.nav.stores', route: routes.stores, icon: 'archive' },
      { label: 'admin.nav.backends', route: routes.backends, icon: 'database', count: ['backend-unreachable'] },
    ],
  },
  // Search Index, in Phase 6: documents that couldn't be indexed need attention
  { group: 'admin.nav.search', items: [{ label: 'admin.nav.searchIndex', route: routes.searchIndex, icon: 'search', count: ['index-failed'] }] },
  // Errors, Server Log, Audit Trail and Background Jobs, in Phase 5: errors nobody has resolved, and jobs that failed or
  // are overdue, need attention (P5-R20). Checked Out and Signed In, in Stage 2's Phase 5
  {
    group: 'admin.nav.monitoring',
    items: [
      { label: 'admin.nav.errors', route: routes.errors, icon: 'alertTriangle', count: ['errors'] },
      { label: 'admin.nav.serverLog', route: routes.serverLog, icon: 'document' },
      { label: 'admin.nav.audit', route: routes.audit, icon: 'history' },
      { label: 'admin.nav.jobs', route: routes.jobs, icon: 'clockPlay', count: ['job-failed', 'job-overdue'] },
      { label: 'admin.nav.checkedOut', route: routes.checkedOut, icon: 'pencil' },
      { label: 'admin.nav.signedIn', route: routes.signedIn, icon: 'userCheck' },
    ],
  },
  // Firm, Passwords and Sessions, Email and Documents, in Stage 2's Phase 2 (Stage 2 spec 6.1), Properties, in its Phase 3,
  // and Indexing and About, in its Phase 4, each named as its page's heading is
  {
    group: 'admin.nav.settings',
    items: [
      { label: 'admin.settings.firm.title', route: routes.settingsFirm, icon: 'buildingEstate' },
      { label: 'admin.settings.access.title', route: routes.settingsAccess, icon: 'key' },
      { label: 'admin.settings.email.title', route: routes.settingsEmail, icon: 'email', count: ['sent-email-not-kept'] },
      { label: 'admin.settings.documents.title', route: routes.settingsDocuments, icon: 'files' },
      { label: 'admin.settings.properties.title', route: routes.settingsProperties, icon: 'adjustments' },
      { label: 'admin.settings.indexing.title', route: routes.settingsIndexing, icon: 'listSearch' },
      { label: 'admin.about.title', route: routes.settingsAbout, icon: 'infoCircle' },
    ],
  },
]

/** The label of the screen at a path of the app (with ADMIN_BASE, no query), or undefined when no shipped screen is there */
export function screenAt(href: string, nav: readonly NavGroup[] = NAV): string | undefined {
  if (href !== ADMIN_BASE && !href.startsWith(`${ADMIN_BASE}/`)) return undefined
  const path = href.slice(ADMIN_BASE.length) || '/'
  const item = nav.flatMap((group) => group.items).find((one) => one.route === path)
  return item && t(item.label)
}

/** How many need attention at a screen: its codes' counts in the Dashboard's list, added up */
export function countOf(item: NavItem, attention: readonly { code: AttentionCode; count: number }[]): number {
  return attention.filter((one) => item.count?.includes(one.code)).reduce((sum, one) => sum + one.count, 0)
}

// The open screen: its own address, and a page under a list's (a client's under Clients); the Dashboard only at its own
function isOpen(route: string, pathname: string): boolean {
  return route === '/' ? pathname === '/' : pathname === route || pathname.startsWith(`${route}/`)
}

function Entry({ item, pathname, count }: { item: NavItem; pathname: string; count: number }) {
  const label = t(item.label)
  return (
    <NavEntry
      link={(props) => <Link to={item.route} {...props} />}
      icon={<Icon name={item.icon} />}
      current={isOpen(item.route, pathname)}
      count={count}
      // With a count the name is one string, "Errors, 14 need attention", read in place of the words and number
      countLabel={plural('admin.nav.count', count, { label })}
      tone="attention"
    >
      {label}
    </NavEntry>
  )
}

/** The left pane (spec 7.1): each shipped screen one click away, with a count where something needs attention. */
export function LeftPane({ nav = NAV }: { nav?: readonly NavGroup[] }) {
  const pathname = useRouterState({ select: (s) => s.location.pathname })
  const shown = nav.filter((group) => group.items.length > 0)
  // The counts come from the Dashboard's list, asked for only when a screen shown has one, and on no timer of the pane's
  const counted = shown.some((group) => group.items.some((item) => item.count && item.count.length > 0))
  const attention = useDashboardCounts(counted).data?.attention ?? []
  const list = (items: readonly NavItem[]) => (
    <NavList>
      {items.map((item) => (
        <li key={item.route + item.label}>
          <Entry item={item} pathname={pathname} count={countOf(item, attention)} />
        </li>
      ))}
    </NavList>
  )
  return (
    <NavPane label={t('pane.label')}>
      {shown.map((group, index) =>
        group.group === null ? (
          <div key={index}>{list(group.items)}</div>
        ) : (
          <NavSection key={group.group} title={t(group.group)}>
            {list(group.items)}
          </NavSection>
        ),
      )}
    </NavPane>
  )
}
