// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { aboutInfo, aboutRoutes, problem, type Routes } from '../test/fakeApi'
import { expectNoAxeViolations } from '../test/axe'
import { downloadFrames } from '../test/frames'
import { renderApp } from '../test/renderApp'
import { aboutSearch } from '../addresses'

// axe runs once for each state drawn. jsdom draws no colours: test/colours.test.ts checks the tokens, and the phase's
// browser spec runs axe in both themes.

const main = () => screen.getByRole('main')
const card = (name: string) => within(main()).getByRole('region', { name })
/** A card's facts, each term with what it says */
const facts = (name: string) =>
  within(card(name))
    .getAllByRole('term')
    .map((term) => [term.textContent, term.nextElementSibling?.textContent])

async function openAbout(path = '/settings/about', routes: Routes = {}) {
  const rendered = await renderApp(path, { ...aboutRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1, name: 'About' })
  await within(main()).findByRole('region', { name: 'Healdan' })
  return rendered
}

describe('Settings > About', () => {
  it('opens at /admin/settings/about: Healdan and this server, read-only, the build left out when none is recorded', async () => {
    const { view } = await openAbout()
    expect(facts('Healdan')).toEqual([
      ['Version', '9.3.2'],
      ['License', 'GNU Lesser General Public License v3.0'],
      ['Based On', 'LogicalDOC Community Edition'],
      ['Trademark', "LogicalDOC is a trademark of LOGICALDOC Srl, which doesn't endorse Healdan."],
      ['Docs', 'https://docs.healdan.com'],
    ])
    expect(within(card('Healdan')).getByRole('link', { name: 'GNU Lesser General Public License v3.0' }).getAttribute('href')).toBe(aboutInfo.licence.url)
    expect(within(card('Healdan')).getByRole('link', { name: 'https://docs.healdan.com' }).getAttribute('href')).toBe('https://docs.healdan.com')
    expect(facts('This Server')).toEqual([
      ['Public Address', 'https://dms.ashcombe-reeve.example'],
      ['Database', 'PostgreSQL 18.1'],
      ['Java', '25.0.1+8-LTS, Eclipse Adoptium'],
      ['Memory', '2 GB in use of 3 GB, at most 4 GB'],
      ['System', 'Linux 6.8.0 (amd64), 4 processors'],
      ['Time Zone', 'Europe/London'],
    ])
    // Nothing to change: no field, no Save
    expect(within(main()).queryAllByRole('textbox')).toEqual([])
    expect(within(main()).queryByRole('button', { name: 'Save' })).toBeNull()
    await expectNoAxeViolations(view.container)
  })

  it('shows the build where the server records one, and says what it lacks', async () => {
    await openAbout('/settings/about', {
      'GET /v1/admin/about': { ...aboutInfo, build: 'f7092cf', version: null, publicAddress: null, java: { ...aboutInfo.java, vendor: null } },
    })
    expect(facts('Healdan').slice(0, 2)).toEqual([
      ['Version', 'Not known'],
      ['Build', 'f7092cf'],
    ])
    expect(facts('This Server').slice(0, 3)).toEqual([
      ['Public Address', 'Not set'],
      ['Database', 'PostgreSQL 18.1'],
      ['Java', '25.0.1+8-LTS'],
    ])

  })

  it("says the system's architecture and processors alone when its name and version aren't known", async () => {
    await openAbout('/settings/about', {
      'GET /v1/admin/about': { ...aboutInfo, system: { ...aboutInfo.system, name: null, version: null } },
    })
    expect(facts('This Server').find(([term]) => term === 'System')).toEqual(['System', 'amd64, 4 processors'])
  })

  it('lists the parts on its first tab, counted in its name, the tab in the address', async () => {
    const { router } = await openAbout()
    const tabs = within(main()).getAllByRole('tab')
    expect(tabs.map((tab) => tab.textContent)).toEqual(['Parts (4)', 'Environment', 'Open-Source Notices'])
    expect(tabs[0]!.getAttribute('aria-selected')).toBe('true')
    const parts = within(main()).getByRole('table', { name: 'Parts' })
    expect(within(parts).getAllByRole('row').map((row) => [...row.children].map((cell) => cell.textContent))).toEqual([
      ['Part', 'Version'],
      ['healdan-api', '9.3.2'],
      ['healdan-core', '9.3.2'],
      ['healdan-storage', '9.3.2'],
      ['logicaldoc-core', '9.3.2'],
    ])
    await userEvent.click(within(main()).getByRole('tab', { name: 'Environment' }))
    expect(router.state.location.search).toEqual({ tab: 'environment' })
  })

  it('lists the environment as the server masks it, each kind in words', async () => {
    const { view } = await openAbout('/settings/about?tab=environment')
    const environment = within(main()).getByRole('table', { name: 'Environment' })
    expect(within(environment).getAllByRole('row').map((row) => [...row.children].map((cell) => cell.textContent))).toEqual([
      ['Kind', 'Name', 'Value'],
      ['Environment Variable', 'DB_PASSWORD', '********'],
      ['Environment Variable', 'TZ', 'Europe/London'],
      ['Java Property', 'java.vendor', 'Eclipse Adoptium'],
      ['Java Property', 'user.home', ''],
      ['Database', 'db.product.name', 'PostgreSQL'],
    ])
    expect(within(main()).getByText('A value that looks secret shows as ********, and so can a harmless one that looks like a secret.')).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })

  it("shows the apps' notices on its third tab", async () => {
    const fetched = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('Licence of react\n\nMIT License', { status: 200 }))
    try {
      const { view } = await openAbout('/settings/about?tab=notices')
      const text = await within(main()).findByRole('region', { name: 'Open-Source Notices' })
      await waitFor(() => expect(text.textContent).toBe('Licence of react\n\nMIT License'))
      expect(fetched.mock.calls.map(([input]) => String(input))).toEqual(['/app/notices.txt'])
      expect(within(main()).getByRole('link', { name: 'Open in a New Tab' }).getAttribute('href')).toBe('/app/notices.txt')
      await expectNoAxeViolations(view.container)
    } finally {
      fetched.mockRestore()
    }
  })

  it("says when the notices can't be read", async () => {
    const fetched = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('', { status: 503 }))
    try {
      await openAbout('/settings/about?tab=notices')
      expect(await within(main()).findByText("Couldn't read the notices.")).toBeTruthy()
    } finally {
      fetched.mockRestore()
    }
  })

  it('Download as a Report asks for the page first, then downloads the report through a frame', async () => {
    const { api } = await openAbout()
    const before = api.callsTo('GET /v1/admin/about').length
    await userEvent.click(within(main()).getByRole('button', { name: 'Download as a Report' }))
    await waitFor(() => expect(downloadFrames()).toHaveLength(1))
    expect(api.callsTo('GET /v1/admin/about').length).toBe(before + 1)
    expect(downloadFrames()[0]!.getAttribute('src')).toBe('/api/v1/admin/about/report')
  })

  it('says a refused report beside its button, and downloads nothing', async () => {
    // The page is read, then the check before the report fails
    let asked = 0
    await openAbout('/settings/about', { 'GET /v1/admin/about': () => (++asked === 1 ? aboutInfo : problem(500, 'server-error')) })
    await userEvent.click(within(main()).getByRole('button', { name: 'Download as a Report' }))
    expect(await within(main()).findByRole('alert')).toBeTruthy()
    expect(downloadFrames()).toEqual([])
  })

  it('reads its tab from the address, leaving out anything else', () => {
    expect(aboutSearch({ tab: 'environment' })).toEqual({ tab: 'environment' })
    expect(aboutSearch({ tab: 'notices' })).toEqual({ tab: 'notices' })
    expect(aboutSearch({ tab: 'parts' })).toEqual({})
    expect(aboutSearch({ tab: 'x', other: 1 })).toEqual({})
  })
})
