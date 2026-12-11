// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createMemoryHistory } from '@tanstack/react-router'
import { describe, expect, it } from 'vitest'
import { ADMIN_BASE, appAddressOf, clientHref, groupHref, groupIdFrom, pathOf, providerHref, propertiesSearch, providerIdFrom, reindexHref, routes, searchId, searchIndexSearch } from './addresses'
import { createAdminRouter } from './router'

// CE's UrlRewriteFilter isn't anchored at the start of the path, and login.jsp drops some return paths, so no address
// uses one of these segments, or one starting `info`, and none ends in a slash but /admin/ itself (spec 6.3).
const FORBIDDEN = ['login', 'setup', 'frontend', 'license', 'sessions', 'mobile', 'view', 'webform', 'sc', 'ace']

// The extensions AdminAppServlet's TYPES holds: a last segment with one is a file there, not an address of the app
const BUILD_EXTENSIONS = ['html', 'js', 'mjs', 'css', 'svg', 'png', 'woff2', 'json', 'txt', 'map']

function problemsOf(address: string): string[] {
  const problems: string[] = []
  for (const segment of address.split('/')) {
    if (FORBIDDEN.includes(segment.toLowerCase())) problems.push(`${address} has the segment ${segment}`)
    const extension = /\.([^./]+)$/.exec(segment)?.[1]?.toLowerCase()
    if (extension !== undefined && BUILD_EXTENSIONS.includes(extension)) problems.push(`${address} has a segment ending in a build extension: ${segment}`)
    if (segment.toLowerCase().startsWith('info')) problems.push(`${address} has a segment starting info: ${segment}`)
  }
  if (address.endsWith('/') && address !== `${ADMIN_BASE}/`) problems.push(`${address} ends in a slash`)
  return problems
}

describe('The Admin app\'s addresses', () => {
  it('no address uses a forbidden segment', () => {
    const router = createAdminRouter(createMemoryHistory({ initialEntries: ['/admin/'] }))
    const routed = Object.keys(router.routesByPath).map((path) => ADMIN_BASE + path)
    const named = Object.values(routes).map((path) => ADMIN_BASE + path)
    expect(routed.length).toBeGreaterThan(0)
    expect([...routed, ...named].flatMap(problemsOf)).toEqual([])
  })

  it('the check itself finds each kind of address the spec forbids', () => {
    expect(problemsOf('/admin/sessions')).toHaveLength(1)
    expect(problemsOf('/admin/users/$id/login')).toHaveLength(1)
    expect(problemsOf('/admin/information')).toHaveLength(1)
    expect(problemsOf('/admin/users/')).toHaveLength(1)
    expect(problemsOf('/admin/users.json')).toHaveLength(1)
    expect(problemsOf('/admin/server-log.JS')).toHaveLength(1)
    expect(problemsOf('/admin/')).toEqual([])
  })

  it('names every address of spec 6.3, the Dashboard at /admin/', () => {
    expect(Object.values(routes).map((path) => ADMIN_BASE + path).sort()).toEqual(
      [
        '/admin/',
        '/admin/clients',
        '/admin/clients/$id',
        '/admin/matters',
        '/admin/matters/$id',
        '/admin/templates',
        '/admin/templates/$id',
        '/admin/stores',
        '/admin/stores/$id',
        '/admin/backends',
        '/admin/backends/$id',
        '/admin/users',
        '/admin/users/$id',
        '/admin/groups',
        '/admin/groups/$id',
        '/admin/errors',
        '/admin/server-log',
        '/admin/audit',
        '/admin/jobs',
        '/admin/checked-out',
        '/admin/signed-in',
        '/admin/search-index',
        '/admin/sign-in',
        '/admin/sign-in/provider',
        '/admin/settings/firm',
        '/admin/settings/access',
        '/admin/settings/email',
        '/admin/settings/email/messages',
        '/admin/settings/email/messages/$key',
        '/admin/settings/documents',
        '/admin/settings/properties',
        '/admin/settings/indexing',
        '/admin/settings/about',
      ].sort(),
    )
    expect(routes.dashboard).toBe('/')
  })

  it("routes Monitoring's six screens, Signed In at signed-in, as sessions is a segment no address may use", () => {
    const router = createAdminRouter(createMemoryHistory({ initialEntries: ['/admin/'] }))
    expect(Object.keys(router.routesByPath)).toEqual(expect.arrayContaining(['/errors', '/server-log', '/audit', '/jobs', '/checked-out', '/signed-in']))
  })
})

describe('An id in a search parameter', () => {
  it('is read as the address gives it, as text, or as the router validated it before, as a number', () => {
    expect(searchId('10388')).toBe(10388)
    expect(searchId(10388)).toBe(10388)
    expect(searchId('0')).toBe(0)
  })

  it("isn't read from anything else: no digits, a sign, a fraction, words, a list, or more than a safe integer", () => {
    for (const value of [undefined, null, '', '-5', '+5', '1.5', ' 7', '7x', '99999999999999999', 1.5, -5, Number.NaN, ['7'], true]) {
      expect(searchId(value)).toBeUndefined()
    }
  })
})

describe('A link the server gives', () => {
  it('is an address of this app when its path is /admin or under it, on this origin, with its query and hash', () => {
    expect(appAddressOf('/admin/')).toBe('/admin/')
    expect(appAddressOf('/admin')).toBe('/admin')
    expect(appAddressOf('/admin/matters?sort=name#top')).toBe('/admin/matters?sort=name#top')
    expect(appAddressOf(`${window.location.origin}/admin/clients/7`)).toBe('/admin/clients/7')
  })

  it("isn't one when it's the Classic Interface, another of the server's pages, another origin's or no address at all", () => {
    expect(appAddressOf('/frontend.jsp')).toBeUndefined()
    expect(appAddressOf('/administrator')).toBeUndefined()
    expect(appAddressOf('/app/folders/7')).toBeUndefined()
    // The path as the browser reads it, not as written
    expect(appAddressOf('/admin/../frontend.jsp')).toBeUndefined()
    expect(appAddressOf('https://elsewhere.example/admin/matters')).toBeUndefined()
    expect(appAddressOf('//elsewhere.example/admin/matters')).toBeUndefined()
    expect(appAddressOf('javascript:alert(1)')).toBeUndefined()
  })

  it('has a path on this origin, without its query or hash, and none on another', () => {
    expect(pathOf('/frontend.jsp?x=1#y')).toBe('/frontend.jsp')
    expect(pathOf('/admin/matters?sort=name')).toBe('/admin/matters')
    expect(pathOf('https://elsewhere.example/frontend.jsp')).toBeUndefined()
  })
})

describe("A client's page", () => {
  it("is the client's id as one segment under the Clients screen", () => {
    expect(clientHref(7)).toBe('/admin/clients/7')
  })
})

describe("A group's id", () => {
  it('is read from an address or a search parameter, a negative one too, as LogicalDOC gives its own groups', () => {
    expect(groupIdFrom('7')).toBe(7)
    expect(groupIdFrom('-10000')).toBe(-10000)
    expect(groupIdFrom(-10000)).toBe(-10000)
    expect(groupIdFrom(42)).toBe(42)
    expect(groupIdFrom('0')).toBe(0)
    expect(Object.is(groupIdFrom('-0'), 0)).toBe(true)
  })

  it("isn't read from anything else: no digits, more than a minus, a fraction, words, or more than a safe integer", () => {
    for (const text of [undefined, '', '-', '--1', '+5', '1.5', '1e3', ' 7', '7 ', 'x7', '7x', '0x10', '99999999999999999', '-99999999999999999']) {
      expect(groupIdFrom(text)).toBeUndefined()
    }
    expect(groupIdFrom(1.5)).toBeUndefined()
    expect(groupIdFrom(Number.NaN)).toBeUndefined()
  })

  it("names a group's page, a negative id as one segment", () => {
    expect(groupHref(-10000)).toBe('/admin/groups/-10000')
  })
})

describe("The Search Index's address", () => {
  it('reads the tab, the Reindex dialog\'s choice and its ids, and leaves out anything else', () => {
    expect(searchIndexSearch({ tab: 'waiting', reindex: 'folder', id: '115', matter: 11 })).toEqual({ tab: 'waiting', reindex: 'folder', id: 115, matter: 11 })
    expect(searchIndexSearch({ tab: 'failed', reindex: 'sideways', id: 'x', matter: '-1', other: 'y' })).toEqual({ tab: undefined, reindex: undefined, id: undefined, matter: undefined })
    expect(searchIndexSearch({ tab: 'history' }).tab).toBe('history')
  })

  it("links to the Reindex dialog open on a choice, as a matter's page and the Workspace Editor do", () => {
    expect(reindexHref('matter', 12)).toBe('/admin/search-index?reindex=matter&id=12')
    expect(reindexHref('folder', 115, 11)).toBe('/admin/search-index?reindex=folder&id=115&matter=11')
    expect(reindexHref('everything')).toBe('/admin/search-index?reindex=everything')
  })
})

describe("Settings > Properties' address", () => {
  it("reads its tab, Class and Subclass by default, and leaves out anything else, a Class's name among it", () => {
    expect(propertiesSearch({ tab: 'custom' })).toEqual({ tab: 'custom' })
    expect(propertiesSearch({ tab: 'built-in' })).toEqual({ tab: 'built-in' })
    expect(propertiesSearch({ tab: 'classes', class: 'Letters' })).toEqual({})
    expect(propertiesSearch({ tab: 'sideways' })).toEqual({})
  })
})

describe("A sign-in provider's page", () => {
  it('carries the id in the query, never as a segment, so an id such as login or info-x makes no forbidden one', () => {
    for (const id of ['entra', 'login', 'info-x', 'view', 'sc']) {
      const href = providerHref(id)
      const url = new URL(href, 'https://healdan.example')
      expect(url.pathname).toBe('/admin/sign-in/provider')
      expect(url.searchParams.get('id')).toBe(id)
      expect(problemsOf(url.pathname)).toEqual([])
    }
  })

  it('reads only an id the server could have given', () => {
    expect(providerIdFrom('login')).toBe('login')
    expect(providerIdFrom('info-x')).toBe('info-x')
    for (const text of [undefined, '', 'Entra', 'a/b', 'x'.repeat(33), 5, ['entra']]) expect(providerIdFrom(text)).toBeUndefined()
  })
})
