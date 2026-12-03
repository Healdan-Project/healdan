// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { setLabels } from '@healdan/ui'
import { expectNoAxeViolations } from '../test/axe'
import { backendOf, backendOverview, clientOf, matterList, matterRows, peopleRoutes, saltmarsh, stores, workspaceRoutes, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

/** A client's page, with its matters */
const CLIENT: Routes = { 'GET /v1/admin/clients/1': clientOf(saltmarsh), 'GET /v1/admin/matters': matterList(matterRows) }

const main = () => screen.getByRole('main')
const grid = (name: string) => within(main()).findByRole('grid', { name })
// Behind the Columns panel too, which hides the page from a screen reader while it's open
const headings = (table: HTMLElement) => within(table).getAllByRole('columnheader', { hidden: true }).map((one) => one.textContent)
const heading = (table: HTMLElement, name: string) => within(table).getByRole('columnheader', { name })
/** The first cell of each row, the header's left out */
const firsts = (table: HTMLElement) => within(table).getAllByRole('row').slice(1).map((row) => row.querySelector('[role="rowheader"]')?.textContent)
const kept = (kind: string) => window.localStorage.getItem(`healdan.admin.columns.${kind}`)

/** The names of a heading's menu's items */
async function menuOf(on: HTMLElement) {
  expect(fireEvent.contextMenu(on)).toBe(false)
  const menu = await screen.findByRole('menu')
  return [...menu.querySelectorAll('[role^="menuitem"]')].map((item) => item.textContent)
}

async function choose(on: HTMLElement, item: string) {
  await menuOf(on)
  await userEvent.click(screen.getByRole('menuitem', { name: item }))
}

/** Resizes a heading's column by its menu and the keys, 10 pixels wider for each Right */
async function widen(on: HTMLElement) {
  await choose(on, 'Resize Column')
  const slider = on.querySelector<HTMLInputElement>('input[type="range"]')!
  await waitFor(() => expect(document.activeElement).toBe(slider))
  for (const key of ['ArrowRight', 'Enter']) {
    fireEvent.keyDown(slider, { key })
    fireEvent.keyUp(slider, { key })
  }
}

describe('choosing columns', () => {
  it("shows Email on the Users list, which starts without it, and keeps it under the Admin app's own name", async () => {
    const { view } = await renderApp('/users', peopleRoutes())
    let table = await grid('Users')
    const before = ['Name', 'Username', 'Groups', 'Signs In With', 'Status', 'Last Sign-In', 'Devices']
    expect(headings(table)).toEqual(before)
    await userEvent.click(within(main()).getByRole('button', { name: 'Columns' }))
    const panel = await screen.findByRole('dialog', { name: 'Columns' })
    expect(within(panel).getByText('For Users')).toBeTruthy()
    await expectNoAxeViolations(panel)
    const more = within(panel).getByRole('group', { name: 'More Columns' })
    expect(within(more).getAllByRole('checkbox').map((box) => box.closest('label')?.textContent)).toEqual(['First Name', 'Last Name', 'Email'])
    await userEvent.click(within(more).getByRole('checkbox', { name: /Email/ }))
    await waitFor(() => expect(headings(table)).toEqual([...before, 'Email']))
    expect(JSON.parse(kept('users')!).shown).toEqual(['name', 'username', 'groups', 'signsInWith', 'status', 'lastSignIn', 'devices', 'email'])
    // Not the User app's
    expect(window.localStorage.getItem('healdan.columns.users')).toBeNull()

    view.unmount()
    await renderApp('/users', peopleRoutes())
    table = await grid('Users')
    expect(headings(table)).toEqual([...before, 'Email'])
  })

  it('moves and hides Name on the Matters list, though it names its row too, and never Matter, the first', async () => {
    await renderApp('/matters')
    const table = await grid('Matters')
    expect(await menuOf(heading(table, 'Matter'))).toEqual(['Sort Ascending', 'Sort Descending', 'Resize Column', 'Choose Columns…', 'Reset Columns'])
    await userEvent.keyboard('{Escape}')
    // Nothing goes before Matter, so Name has no Move Left
    expect(await menuOf(heading(table, 'Name'))).toEqual(['Sort Ascending', 'Sort Descending', 'Resize Column', 'Move Right', 'Hide Name', 'Choose Columns…', 'Reset Columns'])
    await userEvent.click(screen.getByRole('menuitem', { name: 'Move Right' }))
    await waitFor(() => expect(headings(table).slice(0, 3)).toEqual(['Matter', 'Client', 'Name']))
    await choose(heading(table, 'Name'), 'Hide Name')
    await waitFor(() => expect(headings(table)).not.toContain('Name'))
    await choose(heading(table, 'Client'), 'Reset Columns')
    await waitFor(() => expect(headings(table).slice(0, 3)).toEqual(['Matter', 'Name', 'Client']))
    expect(kept('matters')).toBeNull()
  })

  it("offers it on Clients, and only resizing on a client's matters and on the short lists", async () => {
    const { view } = await renderApp('/clients')
    await grid('Clients')
    expect(within(main()).getByRole('button', { name: 'Columns' })).toBeTruthy()
    view.unmount()
    for (const [path, name, column, routes] of [
      ['/clients/1', 'Matters', 'Name', CLIENT],
      ['/groups', 'Groups', 'Description', peopleRoutes()],
      ['/templates', 'Workspace Templates', 'Folders', workspaceRoutes()],
    ] as const) {
      const shown = await renderApp(path, routes)
      const table = await grid(name)
      expect(within(main()).queryByRole('button', { name: 'Columns' }), path).toBeNull()
      const items = await menuOf(heading(table, column))
      expect(items, path).toContain('Resize Column')
      expect(items, path).toContain('Reset Columns')
      expect(items, path).not.toContain('Choose Columns…')
      shown.view.unmount()
    }
  })
})

describe('the sorted column', () => {
  it('puts the list back in its own order while it is hidden', async () => {
    const { api } = await renderApp('/matters?sort=bytes&order=desc')
    const table = await grid('Matters')
    await choose(heading(table, 'Size'), 'Hide Size')
    await waitFor(() => expect(headings(table)).not.toContain('Size'))
    await waitFor(() => expect(api.callsTo('GET /v1/admin/matters').at(-1)?.query).toEqual({ offset: 0, limit: 100 }))
    await waitFor(() => expect(heading(table, 'Matter').getAttribute('aria-sort')).toBe('ascending'))
  })
})

describe("the firm's own word", () => {
  it('reaches the headings and the Columns panel when it comes after the list first draws', async () => {
    await renderApp('/matters')
    const table = await grid('Matters')
    setLabels({ matter: 'Project', matters: 'Projects' })
    await userEvent.click(heading(table, 'Name'))
    await waitFor(() => expect(headings(table)[0]).toBe('Project'))
    await userEvent.click(within(main()).getByRole('button', { name: 'Columns' }))
    const panel = await screen.findByRole('dialog', { name: 'Columns' })
    expect(within(panel).getByRole('checkbox', { name: 'Project' })).toBeTruthy()
  })

  it("reaches the Clients list's headings and Columns panel too", async () => {
    await renderApp('/clients')
    const table = await grid('Clients')
    setLabels({ matter: 'Project', matters: 'Projects' })
    await userEvent.click(heading(table, 'Name'))
    await waitFor(() => expect(headings(table)[2]).toBe('Projects'))
    await userEvent.click(within(main()).getByRole('button', { name: 'Columns' }))
    const panel = await screen.findByRole('dialog', { name: 'Columns' })
    expect(within(panel).getByRole('checkbox', { name: 'Projects' })).toBeTruthy()
  })
})

describe('resizing', () => {
  it("keeps a width, each list's its own, and Reset Columns forgets it", async () => {
    await renderApp('/templates', workspaceRoutes())
    const table = await grid('Workspace Templates')
    await widen(heading(table, 'Folders'))
    await waitFor(() => expect(JSON.parse(kept('templates') ?? '{}').widths?.folders).toBeGreaterThan(120))
    expect(kept('matters')).toBeNull()
    await choose(heading(table, 'Folders'), 'Reset Columns')
    expect(kept('templates')).toBeNull()
  })

  it("keeps a client's matters' widths apart from the Matters list's", async () => {
    await renderApp('/clients/1', CLIENT)
    const table = await grid('Matters')
    await widen(heading(table, 'Documents'))
    await waitFor(() => expect(kept('clientMatters')).not.toBeNull())
    expect(kept('matters')).toBeNull()
  })
})

describe('sorting a list the server sends whole', () => {
  it('sorts Workspace Templates by a figure, as a number, the order in the address, and back to its own order', async () => {
    const { router } = await renderApp('/templates', workspaceRoutes())
    const table = await grid('Workspace Templates')
    await within(table).findByRole('row', { name: /Litigation/ })
    expect(heading(table, 'Name').getAttribute('aria-sort')).toBe('ascending')
    await userEvent.click(heading(table, 'Folders'))
    await userEvent.click(heading(table, 'Folders'))
    await waitFor(() => expect(firsts(table)).toEqual(['Transactional', 'Litigation', 'Firm']))
    expect(router.state.location.search).toEqual({ sort: 'folders', order: 'desc' })
    await userEvent.click(heading(table, 'Name'))
    await waitFor(() => expect(firsts(table)).toEqual(['Firm', 'Litigation', 'Transactional']))
    expect(router.state.location.search).toEqual({})
  })

  it('sorts Stores by the files stuck, and puts a figure not worked out yet last either way', async () => {
    const { view } = await renderApp('/stores?sort=files&order=asc')
    let table = await grid('Stores')
    await within(table).findByRole('row', { name: /Client Work/ })
    expect(firsts(table)).toEqual(['Firm', 'Client Work'])
    view.unmount()
    for (const order of ['asc', 'desc']) {
      const shown = await renderApp(`/stores?sort=size&order=${order}`, { 'GET /v1/admin/stores': [{ ...stores[0]!, bytes: null }, stores[1]!] })
      table = await grid('Stores')
      await within(table).findByRole('row', { name: /Client Work/ })
      expect(firsts(table), order).toEqual(['Firm', 'Client Work'])
      shown.view.unmount()
    }
  })

  it('starts Backends with Original first, sorted by no column, then sorts by name', async () => {
    await renderApp('/backends')
    const table = await grid('Backends')
    await within(table).findByRole('row', { name: /Original/ })
    expect(firsts(table)).toEqual(['Original', 'Wasabi EU', 'Archive', 'Office NAS'])
    expect(within(table).getAllByRole('columnheader').filter((one) => ['ascending', 'descending'].includes(one.getAttribute('aria-sort') ?? ''))).toEqual([])
    await userEvent.click(heading(table, 'Name'))
    await waitFor(() => expect(firsts(table)).toEqual(['Archive', 'Office NAS', 'Original', 'Wasabi EU']))
    // A date starts newest first, and the backends with none stay last
    await userEvent.click(heading(table, 'Key Last Shown'))
    await waitFor(() => expect(firsts(table)[0]).toBe('Wasabi EU'))
    expect(heading(table, 'Key Last Shown').getAttribute('aria-sort')).toBe('descending')
  })

  it('sorts Status by when the trouble started, and Key Last Shown with Never before no key', async () => {
    const failing = (id: number, name: string, since: string) => backendOf({ id, name, status: 'failing', since })
    const backends = [
      backendOf({ id: 10, name: 'Plain A' }),
      failing(11, 'December', '2026-12-03T12:00:00Z'),
      backendOf({ id: 12, name: 'Never Shown', encrypted: true }),
      failing(13, 'November', '2026-11-12T12:00:00Z'),
      backendOf({ id: 14, name: 'Shown', encrypted: true, keyLastShown: '2026-10-02T09:15:00Z', keyLastShownBy: 'sam' }),
    ]
    const { view } = await renderApp('/backends?sort=status&order=asc', { 'GET /v1/admin/backends': backendOverview({ backends }) })
    let table = await grid('Backends')
    expect(firsts(table).slice(0, 2)).toEqual(['November', 'December'])
    view.unmount()
    for (const order of ['asc', 'desc']) {
      const shown = await renderApp(`/backends?sort=keyShown&order=${order}`, { 'GET /v1/admin/backends': backendOverview({ backends }) })
      table = await grid('Backends')
      expect(firsts(table), order).toEqual(['Shown', 'Never Shown', 'Plain A', 'December', 'November'])
      shown.view.unmount()
    }
  })

  it('leaves out an order the list has no column for', async () => {
    const { router } = await renderApp('/templates?sort=nonsense&order=desc', workspaceRoutes())
    const table = await grid('Workspace Templates')
    await within(table).findByRole('row', { name: /Litigation/ })
    expect(firsts(table)).toEqual(['Firm', 'Litigation', 'Transactional'])
    expect(router.state.matches.at(-1)?.search).not.toHaveProperty('sort', 'nonsense')
  })
})
