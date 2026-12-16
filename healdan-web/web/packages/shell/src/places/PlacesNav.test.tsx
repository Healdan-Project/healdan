// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { describe, expect, it, vi } from 'vitest'
import type { components } from '@healdan/api'
import { fakeApiOf, type Routes } from '../../../api/src/test/fakeApi'
import { expectNoAxeViolations } from '../../../ui/src/test/axe'
import { ServicesProvider } from '../services'
import { createSignedOut } from '../signedOut'
import { PlacesNav, type PlacesNavProps } from './PlacesNav'

type S = components['schemas']

// Two matters of Smoke Client, the first with the folders Documents and Email; My Favorites holds a folder and a document.
const client = { id: 1, name: 'Smoke Client', number: 1 } as S['ClientRef']
const store = { id: 2, name: 'Smoke' }

function matter(id: number, display: string, folderId: number): S['MatterView'] {
  return { type: 'matter', id, number: id, display, name: display, description: null, client, store, folderId, lastChange: null }
}

const smoke = matter(1, '1.1 – Smoke Matter', 110)
const appeal = matter(2, '1.2 – Smoke Appeal', 120)

function folder(id: number, name: string, over: Partial<S['FolderView']> = {}): S['FolderView'] {
  return {
    type: 'folder',
    id,
    name,
    kind: 'folder',
    matter: { id: 1, display: smoke.display, client },
    store,
    path: [
      { id: 2, name: 'Smoke', kind: 'store' },
      { id: 110, name: smoke.display, kind: 'matter' },
      { id, name, kind: 'folder' },
    ],
    canFile: true,
    canRename: true,
    canMove: true,
    canDelete: true,
    canExport: true,
    ...over,
  }
}

const documents = folder(111, 'Documents')
const email = folder(112, 'Email')
const letters = folder(130, 'Smoke Letters')
const memo = {
  type: 'document',
  docNumber: 10500,
  name: 'Smoke Memo.odt',
  folder: { id: 111, name: 'Documents', kind: 'folder' },
  matter: { id: 1, display: smoke.display, client },
} as S['DocumentView']

const page = <T,>(items: T[]) => ({ items, offset: 0, limit: items.length, total: items.length })

const routes: Routes = {
  'GET /v1/matters/recent': page([smoke]),
  'GET /v1/matters/mine': page([smoke, appeal]),
  'GET /v1/folders/110/children': page([documents, email]),
  'GET /v1/folders/120/children': page([]),
  'GET /v1/folders/112': email,
  'GET /v1/me/checkouts': page([memo, { type: 'document', docNumber: 10501, name: 'Smoke Brief.odt' } as S['DocumentView']]),
  'GET /v1/documents/recent': page([memo]),
  'GET /v1/me/favorites': page([
    { id: 901, type: 'folder', name: 'Smoke Letters', item: letters },
    { id: 902, type: 'document', name: 'Smoke Memo.odt', item: memo },
  ]),
}

function renderNav(props: Partial<PlacesNavProps> = {}) {
  const api = fakeApiOf(routes)
  const onOpen = vi.fn()
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <ServicesProvider api={api} signedOut={createSignedOut()}>
        <PlacesNav mode="pick" onOpen={onOpen} {...props} />
      </ServicesProvider>
    </QueryClientProvider>,
  )
  return { api, onOpen }
}

const pane = () => screen.getByRole('navigation', { name: 'Navigation' })
const section = (name: string) => within(pane()).getByRole('region', { name })

describe('PlacesNav', () => {
  it('in pick mode shows the four sections, Recent with Folders and Clients alone, and only folder favorites', async () => {
    renderNav()
    await within(section('My Favorites')).findByRole('button', { name: 'Smoke Letters' })
    expect(within(pane()).getAllByRole('heading').map((heading) => heading.textContent)).toEqual(['Recent', 'Recent Matters', 'My Matters', 'My Favorites'])
    expect(within(section('Recent')).getAllByRole('button').map((entry) => entry.textContent)).toEqual(['Folders', 'Clients'])
    for (const name of ['Documents', 'Emails', 'Checked Out to Me', 'Trash']) expect(within(pane()).queryByText(name)).toBeNull()
    expect(within(pane()).queryByText('Smoke Memo.odt')).toBeNull()
  })

  it('in pick mode has no menus, no More buttons and no +', async () => {
    renderNav()
    const tree = await within(pane()).findByRole('treegrid', { name: 'My Matters' })
    await within(section('Recent Matters')).findByRole('button', { name: /1\.1 – Smoke Matter/ })
    expect(within(pane()).queryAllByRole('button', { name: /^More/ })).toEqual([])
    expect(within(pane()).queryAllByRole('button', { name: /Add|\+/ })).toEqual([])
    // A right-click on an entry or a row opens nothing of the pane's own
    fireEvent.contextMenu(within(section('Recent Matters')).getByRole('button', { name: /1\.1 – Smoke Matter/ }))
    fireEvent.contextMenu(within(tree).getByRole('row', { name: /1\.1 – Smoke Matter/ }))
    expect(screen.queryByRole('menu')).toBeNull()
  })

  it('in pick mode draws the action given beside My Matters\' heading, as the helper\'s Save page gives its +', async () => {
    renderNav({ myMattersAction: <button type="button">Add This Matter</button> })
    const mine = await within(pane()).findByRole('treegrid', { name: 'My Matters' })
    expect(within(section('My Matters')).getByRole('button', { name: 'Add This Matter' })).toBeTruthy()
    expect(within(mine).queryByRole('button', { name: 'Add This Matter' })).toBeNull()
  })

  it('in pick mode ignores a browse given to it, whole', async () => {
    const asked: string[] = []
    renderNav({
      current: { kind: 'folder', id: 112, name: 'Email' },
      browse: {
        before: <p>Before the sections</p>,
        foot: <p>At the foot</p>,
        sectionMenu: (section, children) => (
          <div data-section-menu={section}>
            {children}
            <p>Menu for {section}</p>
          </div>
        ),
        matterNode: (one) => ({ menu: <button type="button">More for {one.display}</button> }),
        folderNode: (one) => ({ label: <span>Renamed {one.name}</span>, menu: <button type="button">More for {one.name}</button> }),
        tree: () => ({
          contextMenu: { label: () => 'Tree menu', items: () => <span role="menuitem">Tree item</span> },
          onRename: (id) => asked.push(`rename ${id}`),
          drag: { type: 'text/plain', can: () => true, data: (id) => id },
        }),
        favorite: (one) => <span>Own entry {one.name}</span>,
      },
    })
    const tree = await within(pane()).findByRole('treegrid', { name: 'My Matters' })
    const row = await within(tree).findByRole('row', { name: /Email/ })
    await within(section('My Favorites')).findByRole('button', { name: 'Smoke Letters' })

    for (const text of [/Before the sections/, /At the foot/, /Menu for/, /^More for/, /Renamed/, /Own entry/]) expect(within(pane()).queryByText(text)).toBeNull()
    expect(pane().querySelector('[data-section-menu]')).toBeNull()
    fireEvent.contextMenu(row)
    expect(screen.queryByRole('menu')).toBeNull()
    row.focus()
    fireEvent.keyDown(row, { key: 'F2' })
    expect(asked).toEqual([])
    expect(row.draggable).toBe(false)
  })

  it('opens a recent matter, and a folder of a matter opened in My Matters', async () => {
    const { onOpen } = renderNav()
    fireEvent.click(await within(section('Recent Matters')).findByRole('button', { name: /1\.1 – Smoke Matter/ }))
    expect(onOpen).toHaveBeenLastCalledWith({ kind: 'matter', id: 110, name: '1.1 – Smoke Matter' })

    const tree = await within(pane()).findByRole('treegrid', { name: 'My Matters' })
    const row = within(tree).getByRole('row', { name: /1\.1 – Smoke Matter/ })
    fireEvent.click(within(row).getByRole('button', { name: /expand/i }))
    expect(await within(tree).findByRole('row', { name: /Email/ })).toBeTruthy()
    fireEvent.click(within(tree).getByRole('row', { name: /Documents/ }))
    expect(onOpen).toHaveBeenLastCalledWith({ kind: 'folder', id: 111, name: 'Documents' })
  })

  it('opens My Matters to the current folder, inside a closed matter, and marks it', async () => {
    const { api } = renderNav({ current: { kind: 'folder', id: 112, name: 'Email' } })
    const tree = await within(pane()).findByRole('treegrid', { name: 'My Matters' })
    const row = await within(tree).findByRole('row', { name: /Email/ })
    expect(row.getAttribute('aria-current')).toBe('page')
    expect(within(tree).getByRole('row', { name: /1\.1 – Smoke Matter/ }).getAttribute('aria-expanded')).toBe('true')
    expect(api.callsTo('GET /v1/folders/120/children')).toHaveLength(0)
  })

  it('marks the current place of a pick as its location, not a page', async () => {
    renderNav({ current: { kind: 'recent', of: 'folders' } })
    expect(within(section('Recent')).getByRole('button', { name: 'Folders' }).getAttribute('aria-current')).toBe('location')
    expect(within(section('Recent')).getByRole('button', { name: 'Clients' }).getAttribute('aria-current')).toBeNull()
    await within(pane()).findByRole('treegrid', { name: 'My Matters' })
  })

  it('pick mode with documents shows Checked Out to Me with its count, Recent Documents and favourite documents', async () => {
    renderNav({ documents: true })
    const checked = await within(pane()).findByRole('button', { name: 'Checked Out to Me, 2 documents' })
    // Above the sections: the first thing in the pane
    expect(checked.compareDocumentPosition(section('Recent')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(within(pane()).getAllByRole('heading').map((heading) => heading.textContent)).toEqual(['Recent', 'Recent Matters', 'My Matters', 'My Favorites'])
    expect(within(section('Recent')).getAllByRole('button').map((entry) => entry.textContent)).toEqual(['Documents', 'Folders', 'Clients'])
    expect(within(pane()).queryByText('Emails')).toBeNull()
    expect(within(pane()).queryByText('Trash')).toBeNull()
    expect(await within(section('My Favorites')).findByRole('button', { name: 'Smoke Memo.odt' })).toBeTruthy()
    expect(within(section('My Favorites')).getByRole('button', { name: 'Smoke Letters' })).toBeTruthy()
  })

  it('opens a favourite document at the folder it is in, naming the document to select there', async () => {
    const { onOpen } = renderNav({ documents: true })
    fireEvent.click(await within(section('My Favorites')).findByRole('button', { name: 'Smoke Memo.odt' }))
    expect(onOpen).toHaveBeenLastCalledWith({ kind: 'folder', id: 111, name: 'Documents', select: 10500 })
  })

  it('pick mode without documents is as before', async () => {
    renderNav()
    await within(section('My Favorites')).findByRole('button', { name: 'Smoke Letters' })
    expect(within(pane()).queryByText(/Checked Out to Me/)).toBeNull()
    expect(within(section('Recent')).getAllByRole('button').map((entry) => entry.textContent)).toEqual(['Folders', 'Clients'])
    expect(within(pane()).queryByText('Smoke Memo.odt')).toBeNull()
  })

  it('choosing Checked Out to Me opens { kind: "checkedOut" } and marks it as the current place', async () => {
    const { onOpen } = renderNav({ documents: true, current: { kind: 'checkedOut' } })
    const entry = await within(pane()).findByRole('button', { name: 'Checked Out to Me, 2 documents' })
    expect(entry.getAttribute('aria-current')).toBe('location')
    fireEvent.click(entry)
    expect(onOpen).toHaveBeenLastCalledWith({ kind: 'checkedOut' })
    await within(pane()).findByRole('treegrid', { name: 'My Matters' })
  })

  it('in browse mode ignores documents', async () => {
    renderNav({ mode: 'browse', documents: true })
    await within(pane()).findByRole('treegrid', { name: 'My Matters' })
    expect(within(pane()).queryByText(/Checked Out to Me/)).toBeNull()
  })

  it('in browse mode draws what comes before the sections and the foot, and Recent has all four entries', async () => {
    renderNav({ mode: 'browse', browse: { before: <p>Before the sections</p>, foot: <p>At the foot</p> } })
    expect(within(pane()).getByText('Before the sections')).toBeTruthy()
    expect(within(pane()).getByText('At the foot')).toBeTruthy()
    expect(within(section('Recent')).getAllByRole('button').map((entry) => entry.textContent)).toEqual(['Documents', 'Emails', 'Folders', 'Clients'])
    await within(pane()).findByRole('treegrid', { name: 'My Matters' })
  })

  it('draws its entries through link when given one', async () => {
    renderNav({ link: (place, props) => <a href={place.kind === 'recent' ? `/recent/${place.of}` : place.kind === 'checkedOut' ? '/checked-out' : `/folders/${place.id}`} {...props} /> })
    expect(within(section('Recent')).getByRole('link', { name: 'Folders' }).getAttribute('href')).toBe('/recent/folders')
    expect((await within(section('Recent Matters')).findByRole('link', { name: /1\.1 – Smoke Matter/ })).getAttribute('href')).toBe('/folders/110')
  })

  it('passes axe in pick mode, with a matter open', async () => {
    renderNav({ current: { kind: 'folder', id: 112, name: 'Email' } })
    await within(pane()).findByRole('row', { name: /Email/ })
    await within(section('My Favorites')).findByRole('button', { name: 'Smoke Letters' })
    await waitFor(() => expect(within(pane()).queryByText('Loading…')).toBeNull())
    await expectNoAxeViolations(pane())
  })
})
