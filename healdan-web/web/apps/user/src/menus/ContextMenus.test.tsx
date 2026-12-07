// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { launch } from '../actions/launch'
import { letter } from '../filing/testing'
import { closeMenu, drafts, lease, matterTop, plan, routes, row, select, toolbar } from '../organising/testing'
import { documentAccess, folderAccess } from '../access/testing'
import { expectNoAxeViolations } from '../test/axe'
import { children, document as doc, folder, matter, me, page, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { setViewport } from '../test/viewport'

// The right-click menus (changed after M6: the owner's dogfooding punch list, 2026-11-14): a right-click, Shift+F10 or the
// menu key opens one in place of the browser's, offering what the toolbar, More, the stars and the left pane's controls offer.

const menu = () => screen.findByRole('menu')
const items = async () => within(await menu()).getAllByRole('menuitem')
const names = async () => (await items()).map((item) => item.textContent)
const enabled = async () => (await items()).filter((item) => item.getAttribute('aria-disabled') !== 'true').map((item) => item.textContent)
const item = async (name: string | RegExp) => within(await menu()).findByRole('menuitem', { name })
// Read from the page itself: while a menu is open, the rest of the page is hidden from the accessibility tree
const selectedRows = () => Array.from(document.querySelectorAll('[data-row-key][aria-selected="true"]'), (one) => one.getAttribute('data-row-key'))
const pane = () => screen.getByRole('navigation', { name: 'Navigation' })
const main = () => screen.getByRole('main')

beforeEach(() => vi.mocked(launch).mockClear())

describe("a document row's menu", () => {
  it('offers the toolbar’s and More’s actions and Favorites, with Open in New Tab ending the open group', async () => {
    await renderApp('/folders/7', routes().all)
    const target = await row(/Lease/)
    expect(fireEvent.contextMenu(target)).toBe(false)

    expect(await screen.findByRole('menu', { name: 'Actions for Lease.docx' })).toBeTruthy()
    expect(await names()).toEqual(['Open', 'Preview', 'Open in New Tab', 'Download', 'Check Out', 'Rename', 'Move To…', 'Copy To…', 'Delete', 'Permissions…', 'Copy Link', 'Add to Favorites'])
    for (const entry of await items()) expect(entry.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true')
    expect(within(await menu()).getAllByRole('separator')).toHaveLength(3)
    const newTab = await item('Open in New Tab')
    expect(newTab.getAttribute('href')).toBe('/app/doc/10432')
    expect(newTab.getAttribute('target')).toBe('_blank')
    await expectNoAxeViolations(document.body)
  })

  it('selects a row that isn’t selected first, in place of the selection, as Finder does', async () => {
    const { router } = await renderApp('/folders/7', routes().all)
    await select(/Letter/)
    fireEvent.contextMenu(await row(/Plan/))
    await menu()
    await waitFor(() => expect(router.state.location.search).toMatchObject({ sel: '10433' }))
    expect(selectedRows()).toEqual(['d10433'])
  })

  it('keeps a selection it’s inside, and then enables only what takes several: Download as ZIP, Move To…, Copy To… and Delete', async () => {
    await renderApp('/folders/7', routes().all)
    await select(/Lease/, /Plan/)
    fireEvent.contextMenu(await row(/Plan/))
    expect(await screen.findByRole('menu', { name: 'Actions for 2 documents' })).toBeTruthy()
    expect(selectedRows()).toEqual(['d10432', 'd10433'])
    expect(await enabled()).toEqual(['Download as ZIP', 'Move To…', 'Copy To…', 'Delete'])
    // As the toolbar decides: its Open is disabled too
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    expect(within(await toolbar()).getByRole('button', { name: 'Open' }).hasAttribute('disabled')).toBe(true)
    expect(selectedRows()).toEqual(['d10432', 'd10433'])
  })

  it('moves the whole selection with Move To…', async () => {
    await renderApp('/folders/7', routes().all)
    await select(/Lease/, /Plan/)
    fireEvent.contextMenu(await row(/Lease/))
    await userEvent.click(await item('Move To…'))
    expect(await screen.findByRole('dialog', { name: 'Move 2 Documents' })).toBeTruthy()
  })

  it('renames in place from Rename, and the field keeps the browser’s own menu', async () => {
    const { written } = routes()
    await renderApp('/folders/7', routes().all)
    fireEvent.contextMenu(await row(/Letter/))
    await userEvent.click(await item('Rename'))
    const field = await screen.findByRole('textbox', { name: /New Name of Letter/ })
    await waitFor(() => expect(document.activeElement).toBe(field))
    expect(fireEvent.contextMenu(field)).toBe(true)
    expect(screen.queryByRole('menu')).toBeNull()
    expect(written.renamed).toEqual([])
  })

  it('renames a folder row in place from Rename', async () => {
    const { all, written } = routes()
    await renderApp('/folders/7', all)
    fireEvent.contextMenu(await row(/Drafts/))
    await userEvent.click(await item('Rename'))
    const field = await screen.findByRole('textbox', { name: 'New Name of Drafts' })
    await waitFor(() => expect(document.activeElement).toBe(field))
    await userEvent.keyboard('Final Drafts{Enter}')
    await waitFor(() => expect(written.renamedFolders).toEqual([{ id: 8, name: 'Final Drafts' }]))
  })

  it("greys Rename out in a folder row's menu where the server says it can't be renamed", async () => {
    const { all } = routes({ 'GET /v1/folders/7/children': () => children([{ ...drafts, canRename: false }]) })
    await renderApp('/folders/7', all)
    fireEvent.contextMenu(await row(/Drafts/))
    expect((await item('Rename')).getAttribute('aria-disabled')).toBe('true')
  })

  it('opens on Shift+F10 and on the menu key at the focused row, its first item focused, and Esc gives the row the focus back', async () => {
    await renderApp('/folders/7', routes().all)
    await select(/Plan/)
    const target = await row(/Plan/)
    target.focus()
    await userEvent.keyboard('{Shift>}{F10}{/Shift}')
    await waitFor(async () => expect(document.activeElement).toBe(await item('Open')))
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    await waitFor(() => expect(document.activeElement).toBe(target))

    fireEvent.keyDown(target, { key: 'ContextMenu' })
    expect(await screen.findByRole('menu', { name: 'Actions for Plan.pdf' })).toBeTruthy()
  })

  it('opens the document in its app from Open, as the toolbar does', async () => {
    await renderApp('/folders/7', routes().all)
    fireEvent.contextMenu(await row(/Letter/))
    await userEvent.click(await item('Open'))
    expect(launch).toHaveBeenCalledExactlyOnceWith(`healdan://open/${letter.docNumber}?server=${window.location.host}`)
  })

  it('offers Check In and Release… for the person’s own web check-out, in place of Check Out', async () => {
    const mine = doc({ ...plan, hold: { kind: 'checkout', by: { id: 5, name: 'Priya Nair' }, since: '2026-11-03T10:00:00Z', device: null, heldOn: null } })
    const { all } = routes({ 'GET /v1/folders/7/children': children([letter, lease, mine]) })
    const { api } = await renderApp('/folders/7', { ...all, 'DELETE /v1/documents/10433/checkout': () => doc({ ...plan, hold: null }) })
    fireEvent.contextMenu(await row(/Plan/))
    expect(await names()).toEqual(['Open', 'Preview', 'Open in New Tab', 'Download', 'Check In', 'Release…', 'Rename', 'Move To…', 'Copy To…', 'Delete', 'Permissions…', 'Copy Link', 'Add to Favorites'])
    await userEvent.click(await item('Release…'))
    // Every release warns first (Release.test.tsx)
    await userEvent.click(within(await screen.findByRole('alertdialog', { name: 'Release Plan.pdf?' })).getByRole('button', { name: 'Release Document' }))
    await waitFor(() => expect(api.callsTo('DELETE /v1/documents/10433/checkout')).toHaveLength(1))
  })

  it('checks in a file it asks for, of the document’s kind', async () => {
    const mine = doc({ ...plan, hold: { kind: 'checkout', by: { id: 5, name: 'Priya Nair' }, since: '2026-11-03T10:00:00Z', device: null, heldOn: null } })
    const { all } = routes({ 'GET /v1/folders/7/children': children([letter, lease, mine]) })
    const { api } = await renderApp('/folders/7', { ...all, 'POST /v1/documents/10433/versions': () => doc({ ...plan, hold: null }) })
    fireEvent.contextMenu(await row(/Plan/))
    await userEvent.click(await item('Check In'))
    const picker = await waitFor(() => {
      const found = document.querySelector<HTMLInputElement>('input[type="file"][aria-label="File to Check In"]')
      expect(found).toBeTruthy()
      return found!
    })
    expect(picker.accept).toBe('.pdf')
    await userEvent.upload(picker, new File(['x'], 'Plan.pdf', { type: 'application/pdf' }))
    await waitFor(() => expect(api.callsTo('POST /v1/documents/10433/versions')).toHaveLength(1))
    expect(document.querySelector('input[type="file"][aria-label="File to Check In"]')).toBeNull()
  })

  // The toolbar's button is pending, not disabled, so it keeps the focus (Release.test.tsx); a menu item has no pending state
  it('has Check Out disabled while the toolbar’s check-out of the document runs, which is pending there', async () => {
    let finish: (value: unknown) => void = () => {}
    const { all } = routes({ 'POST /v1/documents/10432/checkout': () => new Promise((resolve) => (finish = resolve)) })
    await renderApp('/folders/7?sel=10432', all)
    await row(/Lease/)
    await userEvent.click(within(await toolbar()).getByRole('button', { name: 'Check Out' }))
    // Pending, an icon button's name says it's working: "Check Out Working…"
    await waitFor(async () => expect(within(await toolbar()).getByRole('button', { name: /^Check Out/ }).getAttribute('aria-disabled')).toBe('true'))
    fireEvent.contextMenu(await row(/Lease/))
    expect((await item('Check Out')).getAttribute('aria-disabled')).toBe('true')
    finish(doc({ ...lease, hold: { kind: 'checkout', by: { id: 5, name: 'Priya Nair' }, since: '2026-11-03T10:00:00Z', device: null, heldOn: null } }))
  })

  it('adds the document to Favorites', async () => {
    const { all } = routes({ 'POST /v1/me/favorites': undefined })
    const { api } = await renderApp('/folders/7', all)
    fireEvent.contextMenu(await row(/Lease/))
    await userEvent.click(await item('Add to Favorites'))
    await waitFor(() => expect(api.callsTo('POST /v1/me/favorites')).toHaveLength(1))
  })
})

// Copy To… (user app gaps spec 7.4): after Move To… wherever Move To… is, opening the picker in its copy mode
describe('Copy To…', () => {
  it("follows Move To… in a document's menu and More, and copies the selection", async () => {
    await renderApp('/folders/7', routes().all)
    await select(/Lease/, /Plan/)
    fireEvent.contextMenu(await row(/Plan/))
    expect(await enabled()).toEqual(['Download as ZIP', 'Move To…', 'Copy To…', 'Delete'])
    await userEvent.click(await item('Copy To…'))
    expect(await screen.findByRole('dialog', { name: 'Copy 2 Documents to…' })).toBeTruthy()
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())

    await userEvent.click(within(await toolbar()).getByRole('button', { name: 'More' }))
    const more = (await items()).map((one) => one.textContent)
    expect(more.indexOf('Copy To…')).toBe(more.indexOf('Move To…') + 1)
    await userEvent.click(await item('Copy To…'))
    expect(await screen.findByRole('dialog', { name: 'Copy 2 Documents to…' })).toBeTruthy()
  })

  it("follows Move To… in a folder's menu and a selection's, and is greyed out for a search folder, which can't be copied", async () => {
    const recentHere = folder({ id: 9, name: 'Recent Here', kind: 'searchFolder' })
    const { all } = routes({ 'GET /v1/folders/7/children': children([drafts, recentHere, lease]) })
    await renderApp('/folders/7', all)
    fireEvent.contextMenu(await row(/Drafts/))
    expect((await item('Copy To…')).getAttribute('aria-disabled')).toBeNull()
    await userEvent.click(await item('Copy To…'))
    expect(await screen.findByRole('dialog', { name: 'Copy "Drafts" to…' })).toBeTruthy()
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())

    fireEvent.contextMenu(await row(/Recent Here/))
    expect((await item('Copy To…')).getAttribute('aria-disabled')).toBe('true')
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())

    await select(/Lease/)
    const user = userEvent.setup()
    await user.keyboard('{Control>}')
    await user.click(within(await row(/Drafts/)).getByRole('rowheader'))
    await user.keyboard('{/Control}')
    fireEvent.contextMenu(await row(/Lease/))
    expect(await names()).toEqual(['Move To…', 'Copy To…', 'Download as ZIP', 'Delete'])
    await userEvent.click(await item('Copy To…'))
    expect(await screen.findByRole('dialog', { name: 'Copy 2 Items to…' })).toBeTruthy()
  })
})

describe('Permissions…', () => {
  const access: Routes = {
    'GET /v1/documents/*/access': documentAccess(),
    'GET /v1/folders/*/access': folderAccess(),
  }
  const opens = async (title: string) => {
    expect(await screen.findByRole('dialog', { name: title })).toBeTruthy()
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  }

  it("is in More for one document, after a separator, and in the document's menu, and greyed out for several", async () => {
    await renderApp('/folders/7', { ...routes().all, ...access })
    await select(/Lease/)
    await userEvent.click(within(await toolbar()).getByRole('button', { name: 'More' }))
    const more = await names()
    expect(more.slice(more.indexOf('Delete'))).toEqual(['Delete', 'Permissions…', 'Copy Link'])
    expect((await item('Permissions…')).querySelector('.tabler-icon-shield-lock')).toBeTruthy()
    await userEvent.click(await item('Permissions…'))
    await opens('Who Can Use Lease.docx')

    fireEvent.contextMenu(await row(/Lease/))
    await userEvent.click(await item('Permissions…'))
    await opens('Who Can Use Lease.docx')

    await select(/Lease/, /Plan/)
    fireEvent.contextMenu(await row(/Plan/))
    expect((await item('Permissions…')).getAttribute('aria-disabled')).toBe('true')
  })

  it("is in a folder's row menu, the tree's ⋯ and the heading's ⋯, and a matter's, but not a search folder's", async () => {
    const recentHere = folder({ id: 9, name: 'Recent Here', kind: 'searchFolder' })
    await renderApp('/folders/7', { ...routes({ 'GET /v1/folders/7/children': children([drafts, recentHere, lease]) }).all, ...access })
    fireEvent.contextMenu(await row(/Drafts/))
    await userEvent.click(await item('Permissions…'))
    await opens('Who Can Use Drafts')

    fireEvent.contextMenu(await row(/Recent Here/))
    expect(await names()).not.toContain('Permissions…')
    await closeMenu()

    fireEvent.click(await within(main()).findByRole('button', { name: 'More for Correspondence' }))
    await userEvent.click(await item('Permissions…'))
    await opens('Who Can Use Correspondence')

    const tree = await screen.findByRole('treegrid', { name: 'My Matters' })
    fireEvent.click(within(tree).getByRole('button', { name: 'More for 1001.1 – Charter Dispute' }))
    await userEvent.click(await item('Permissions…'))
    await opens('Who Can Use 1001.1 – Charter Dispute')
    fireEvent.click(within(tree).getByRole('button', { name: /expand/i }))
    await within(tree).findByRole('row', { name: /Correspondence/ })
    fireEvent.click(within(tree).getByRole('button', { name: 'More for Correspondence' }))
    expect(await names()).toEqual(['Rename', 'Move To…', 'Copy To…', 'Download as ZIP', 'Delete', 'Permissions…'])
    await userEvent.click(await item('Permissions…'))
    await opens('Who Can Use Correspondence')

    fireEvent.contextMenu(await within(pane()).findByRole('link', { name: /1002\.1/ }))
    await userEvent.click(await item('Permissions…'))
    await opens('Who Can Use 1002.1 – Commercial Lease')
  })
})

describe("a column heading's menu", () => {
  it('is the column’s own, never a row’s', async () => {
    await renderApp('/folders/7', routes().all)
    await row(/Lease/)
    expect(fireEvent.contextMenu(screen.getByRole('columnheader', { name: /Title/ }))).toBe(false)
    const menu = await screen.findByRole('menu', { name: 'Title Column' })
    expect(within(menu).getAllByRole('menuitemradio').map((one) => one.textContent)).toEqual(['Sort Ascending', 'Sort Descending'])
    expect(within(menu).queryByRole('menuitem', { name: 'Open' })).toBeNull()
  })
})

describe('where the browser keeps its own menu', () => {
  it('in the search box and on the folder’s heading', async () => {
    await renderApp('/folders/7', routes().all)
    await row(/Lease/)
    expect(fireEvent.contextMenu(screen.getByRole('combobox', { name: /Search/ }))).toBe(true)
    expect(fireEvent.contextMenu(screen.getByRole('heading', { name: 'Correspondence' }))).toBe(true)
    expect(screen.queryByRole('menu')).toBeNull()
  })
})

describe("a folder row's menu", () => {
  it('offers Open, Open in New Tab, New Folder, Rename, Move To…, Delete and Favorites, and selects the folder first, as a document is', async () => {
    const { router } = await renderApp('/folders/7', routes().all)
    await select(/Lease/)
    fireEvent.contextMenu(await row(/Drafts/))
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'New Folder', 'Rename', 'Move To…', 'Copy To…', 'Download as ZIP', 'Delete', 'Permissions…', 'Add to Favorites'])
    expect((await item('Open in New Tab')).getAttribute('href')).toBe('/app/folders/8')
    expect(selectedRows()).toEqual(['f8'])
    // A folder is never in the address
    await waitFor(() => expect(router.state.location.search).not.toHaveProperty('sel'))
    await userEvent.click(await item('New Folder'))
    expect(await screen.findByRole('dialog', { name: 'New Folder' })).toBeTruthy()
  })

  it('has no New Folder for a search folder, as its toolbar has none', async () => {
    const recentHere = folder({ id: 9, name: 'Recent Here', kind: 'searchFolder' })
    const { all } = routes({ 'GET /v1/folders/7/children': children([recentHere, letter]) })
    await renderApp('/folders/7', all)
    fireEvent.contextMenu(await row(/Recent Here/))
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Move To…', 'Copy To…', 'Download as ZIP', 'Delete', 'Add to Favorites'])
  })

  it('keeps a selection of folders and documents it’s inside, and then offers Move To… and Delete, for all of it', async () => {
    await renderApp('/folders/7', routes().all)
    await select(/Lease/)
    const user = userEvent.setup()
    await user.keyboard('{Control>}')
    await user.click(within(await row(/Drafts/)).getByRole('rowheader'))
    await user.keyboard('{/Control}')
    fireEvent.contextMenu(await row(/Lease/))
    expect(await screen.findByRole('menu', { name: 'Actions for 2 items' })).toBeTruthy()
    expect(await names()).toEqual(['Move To…', 'Copy To…', 'Download as ZIP', 'Delete'])
    expect(selectedRows()).toEqual(['f8', 'd10432'])
    await userEvent.click(await item('Delete'))
    const question = await screen.findByRole('dialog', { name: 'Move 2 items to the Trash?' })
    expect(within(question).getAllByRole('listitem').map((one) => one.textContent)).toEqual(['Drafts', 'Lease.docx'])
  })

  it('opens the folder', async () => {
    const { router } = await renderApp('/folders/7', routes().all)
    fireEvent.contextMenu(await row(/Drafts/))
    await userEvent.click(await item('Open'))
    await waitFor(() => expect(router.state.location.pathname).toBe('/folders/8'))
  })
})

describe("the left pane's menus", () => {
  it('My Favorites: Open, Open in New Tab, Rename Favorite and Remove from Favorites', async () => {
    const { api, router } = await renderApp('/folders/7', { ...routes().all, 'DELETE /v1/me/favorites/*': undefined })
    const link = await within(pane()).findByRole('link', { name: 'Cap Table.xlsx' })
    expect(fireEvent.contextMenu(link)).toBe(false)
    expect(await screen.findByRole('menu', { name: 'Actions for Cap Table.xlsx' })).toBeTruthy()
    // Use Original Name only once it has a name of its own (FavoriteNames.test.tsx)
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename Favorite', 'Remove from Favorites'])
    expect((await item('Open in New Tab')).getAttribute('href')).toBe('/app/doc/10500')
    await userEvent.click(await item('Remove from Favorites'))
    await waitFor(() => expect(api.callsTo('DELETE /v1/me/favorites/901')).toHaveLength(1))

    fireEvent.contextMenu(within(pane()).getByRole('link', { name: 'Due Diligence' }))
    await userEvent.click(await item('Open'))
    await waitFor(() => expect(router.state.location.pathname).toBe('/folders/130'))
  })

  it('Recent Matters: Open, Open in New Tab, Rename greyed out, and Add to My Matters for one that isn’t in it', async () => {
    const { api } = await renderApp('/folders/7', { ...routes().all, 'PUT /v1/me/matters/*': undefined })
    fireEvent.contextMenu(await within(pane()).findByRole('link', { name: /1002\.1/ }))
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Permissions…', 'Add to My Matters'])
    expect((await item('Rename')).getAttribute('aria-disabled')).toBe('true')
    expect((await item('Open in New Tab')).getAttribute('href')).toBe('/app/folders/120')
    await userEvent.click(await item('Add to My Matters'))
    await waitFor(() => expect(api.callsTo('PUT /v1/me/matters/120')).toHaveLength(1))
  })

  it('Recent Matters: Remove from My Matters for one that is', async () => {
    await renderApp('/folders/7', { ...routes().all, 'GET /v1/matters/recent': page([matter()]) })
    fireEvent.contextMenu(await within(pane()).findByRole('link', { name: /1001\.1/ }))
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Permissions…', 'Remove from My Matters'])
  })

  it('the tree: a matter’s menu, and its folders’, opened by keys too', async () => {
    const { api } = await renderApp('/folders/7', { ...routes().all, 'DELETE /v1/me/matters/*': undefined })
    const tree = await screen.findByRole('treegrid', { name: 'My Matters' })
    const matterRow = within(tree).getByRole('row', { name: /1001\.1/ })
    fireEvent.contextMenu(matterRow)
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Permissions…', 'Remove from My Matters'])
    await userEvent.click(await item('Remove from My Matters'))
    await waitFor(() => expect(api.callsTo('DELETE /v1/me/matters/110')).toHaveLength(1))

    fireEvent.click(within(tree).getByRole('button', { name: /expand/i }))
    const correspondence = await within(tree).findByRole('row', { name: /Correspondence/ })
    correspondence.focus()
    await userEvent.keyboard('{Shift>}{F10}{/Shift}')
    expect(await screen.findByRole('menu', { name: 'Actions for Correspondence' })).toBeTruthy()
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'New Folder', 'Rename', 'Move To…', 'Copy To…', 'Download as ZIP', 'Delete', 'Permissions…', 'Add to Favorites'])
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(document.activeElement).toBe(correspondence))

    fireEvent.contextMenu(within(tree).getByRole('row', { name: /My Recent Docs Here/ }))
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Move To…', 'Copy To…', 'Download as ZIP', 'Delete', 'Add to Favorites'])
  })

  it('keeps the browser menu on Recent’s links, which open a list of the app', async () => {
    await renderApp('/folders/7', routes().all)
    expect(fireEvent.contextMenu(within(pane()).getByRole('link', { name: /Emails/ }))).toBe(true)
  })

  it('works in the narrow layout, where Esc closes the menu and leaves the pane open', async () => {
    setViewport(768)
    await renderApp('/folders/7', routes().all)
    await userEvent.click(await screen.findByRole('button', { name: 'Navigation' }))
    const tree = await within(await screen.findByRole('navigation', { name: 'Navigation' })).findByRole('treegrid', { name: 'My Matters' })
    const matterRow = within(tree).getByRole('row', { name: /1001\.1/ })
    matterRow.focus()
    await userEvent.keyboard('{Shift>}{F10}{/Shift}')
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Permissions…', 'Remove from My Matters'])
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    expect(screen.getByRole('navigation', { name: 'Navigation' })).toBeTruthy()
    await waitFor(() => expect(document.activeElement).toBe(matterRow))
  })
})

describe('the other lists', () => {
  it('Recent Documents', async () => {
    await renderApp('/recent/documents', routes().all)
    const grid = await within(screen.getByRole('main')).findByRole('grid')
    fireEvent.contextMenu(await within(grid).findByRole('row', { name: /Letter from Dunmere/ }))
    expect(await names()).toEqual(['Open', 'Preview', 'Open in New Tab', 'Download', 'Check Out', 'Rename', 'Move To…', 'Copy To…', 'Delete', 'Permissions…', 'Copy Link', 'Add to Favorites'])
  })

  it('the # result', async () => {
    const shown = doc({ docNumber: 10388, name: 'Letter from Dunmere Pryce.pdf' })
    await renderApp('/doc/10388', { ...routes().all, 'GET /v1/lookup': { docNumber: 10388, version: '1.0' }, 'GET /v1/documents/10388': shown })
    const grid = await within(screen.getByRole('main')).findByRole('grid')
    fireEvent.contextMenu(await within(grid).findByRole('row', { name: /Letter from Dunmere/ }))
    expect(await screen.findByRole('menu', { name: 'Actions for Letter from Dunmere Pryce.pdf' })).toBeTruthy()
    expect(await enabled()).toContain('Rename')
  })

  it("a search's matters, which have a matter's menu", async () => {
    await renderApp('/search?scope=matters&q=lease', { ...routes().all, 'GET /v1/search': page([matter({ id: 12, folderId: 120, display: '1002.1 – Commercial Lease' })]) })
    const grid = await within(screen.getByRole('main')).findByRole('grid')
    fireEvent.contextMenu(await within(grid).findByRole('row', { name: /1002\.1/ }))
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Permissions…', 'Add to My Matters'])
    // A matter's own folder takes the matter's name: Rename is greyed out
    expect((await item('Rename')).getAttribute('aria-disabled')).toBe('true')
  })
})

describe('Manage in Admin, on a matter’s menu', () => {
  const admin = { ...routes().all, 'GET /v1/me': { ...me, admin: true } }

  it('is an administrator’s last item, after Reindex, and opens the matter’s Admin page in a new tab', async () => {
    await renderApp('/folders/7', admin)
    fireEvent.contextMenu(await within(pane()).findByRole('link', { name: /1002\.1/ }))
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Permissions…', 'Add to My Matters', 'Reindex', 'Manage in Admin'])
    const manage = await item('Manage in Admin')
    expect(manage.getAttribute('href')).toBe('/admin/matters/12')
    expect(manage.getAttribute('target')).toBe('_blank')
    expect(manage.getAttribute('rel')).toContain('noopener')
  })

  it('uses the matter’s id, not its folder’s, in the tree', async () => {
    await renderApp('/folders/7', admin)
    const tree = await screen.findByRole('treegrid', { name: 'My Matters' })
    fireEvent.contextMenu(within(tree).getByRole('row', { name: /1001\.1/ }))
    expect((await item('Manage in Admin')).getAttribute('href')).toBe('/admin/matters/11')
  })

  it('is not offered to a person who isn’t an administrator', async () => {
    await renderApp('/folders/7', routes().all)
    fireEvent.contextMenu(await within(pane()).findByRole('link', { name: /1002\.1/ }))
    expect(await names()).not.toContain('Manage in Admin')
  })

  it('uses the matter’s id from a list that shows a matter’s own folder as a folder (Recent › Folders)', async () => {
    await renderApp('/recent/folders', { ...admin, 'GET /v1/folders/recent': page([matterTop]) })
    fireEvent.contextMenu(await within(await within(main()).findByRole('grid')).findByRole('row', { name: /Charter Dispute/ }))
    // 1001.1 is in My Matters
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Permissions…', 'Remove from My Matters', 'Reindex', 'Manage in Admin'])
    expect((await item('Manage in Admin')).getAttribute('href')).toBe('/admin/matters/11')
  })

  it('keeps a matter’s own folder on the matter’s menu without it or Reindex when the server names no matter, so Rename stays greyed out', async () => {
    await renderApp('/recent/folders', { ...admin, 'GET /v1/folders/recent': page([{ ...matterTop, matter: null }]) })
    fireEvent.contextMenu(await within(await within(main()).findByRole('grid')).findByRole('row', { name: /Charter Dispute/ }))
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'Rename', 'Permissions…', 'Remove from My Matters'])
    expect((await item('Rename')).getAttribute('aria-disabled')).toBe('true')
  })

  it('is not on a plain folder’s or a document’s menu', async () => {
    await renderApp('/folders/7', admin)
    fireEvent.contextMenu(await row(/Lease/))
    expect(await names()).not.toContain('Manage in Admin')
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    const tree = await screen.findByRole('treegrid', { name: 'My Matters' })
    fireEvent.click(within(tree).getByRole('button', { name: /expand/i }))
    fireEvent.contextMenu(await within(tree).findByRole('row', { name: /Correspondence/ }))
    expect(await names()).not.toContain('Manage in Admin')
  })
})

// Reindex (admin spec 13): only an administrator's menus offer it, the documents', a folder's and a matter's, last, after a
// separator; what it asks and starts is useReindex.test.tsx's
describe('Reindex, for an administrator', () => {
  const admin = (over = {}) => ({ ...routes(over).all, 'GET /v1/me': { ...me, admin: true } })
  // A slow machine (the whole suite beside a Maven build) took over the default second to draw a menu here, so these wait
  // longer for it, and fire the right-click again while none has opened, as one that lands while the menu before it is
  // still closing can be lost. What each checks is unchanged.
  const WAIT = { timeout: 5000 }
  const openMenu = async (target: () => Promise<HTMLElement> | HTMLElement) => {
    await waitFor(async () => {
      if (!screen.queryByRole('menu')) fireEvent.contextMenu(await target())
      expect(screen.getByRole('menu')).toBeTruthy()
    }, WAIT)
    return screen.getByRole('menu')
  }
  const lastGroup = async () => {
    const all = Array.from((await screen.findByRole('menu', {}, WAIT)).querySelectorAll('[role="menuitem"], [role="separator"]'))
    const last = all.map((one) => one.getAttribute('role')).lastIndexOf('separator')
    return all.slice(last + 1).map((one) => one.textContent)
  }

  it('is a document’s last item, and a selection of documents’, enabled', async () => {
    await renderApp('/folders/7', admin())
    await openMenu(() => row(/Lease/))
    expect(await names()).toEqual(['Open', 'Preview', 'Open in New Tab', 'Download', 'Check Out', 'Rename', 'Move To…', 'Copy To…', 'Delete', 'Permissions…', 'Copy Link', 'Add to Favorites', 'Reindex'])
    expect(await lastGroup()).toEqual(['Reindex'])
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())

    await select(/Lease/, /Plan/)
    await openMenu(() => row(/Plan/))
    expect(await screen.findByRole('menu', { name: 'Actions for 2 documents' })).toBeTruthy()
    expect(await enabled()).toEqual(['Download as ZIP', 'Move To…', 'Copy To…', 'Delete', 'Reindex'])
  })

  it('is a folder row’s last item, and a folder’s in the tree, but not a search folder’s', async () => {
    const recentHere = folder({ id: 9, name: 'Recent Here', kind: 'searchFolder' })
    await renderApp('/folders/7', admin({ 'GET /v1/folders/7/children': () => children([drafts, recentHere, letter]) }))
    await openMenu(() => row(/Drafts/))
    expect(await names()).toEqual(['Open', 'Open in New Tab', 'New Folder', 'Rename', 'Move To…', 'Copy To…', 'Download as ZIP', 'Delete', 'Permissions…', 'Add to Favorites', 'Reindex'])
    expect(await lastGroup()).toEqual(['Reindex'])
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())

    await openMenu(() => row(/Recent Here/))
    expect(await names()).not.toContain('Reindex')
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())

    const tree = await screen.findByRole('treegrid', { name: 'My Matters' })
    fireEvent.click(within(tree).getByRole('button', { name: /expand/i }))
    await openMenu(() => within(tree).findByRole('row', { name: /Correspondence/ }))
    expect(await lastGroup()).toEqual(['Reindex'])
  })

  it('is on a matter’s menu, before Manage in Admin, in Recent Matters, the tree and a search’s list', async () => {
    await renderApp('/search?scope=matters&q=lease', { ...admin(), 'GET /v1/search': page([matter({ id: 12, folderId: 120, display: '1002.1 – Commercial Lease' })]) })
    await openMenu(async () => within(await within(main()).findByRole('grid')).findByRole('row', { name: /1002\.1/ }))
    expect(await lastGroup()).toEqual(['Reindex', 'Manage in Admin'])
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())

    await openMenu(() => within(pane()).findByRole('link', { name: /1002\.1/ }))
    expect(await lastGroup()).toEqual(['Reindex', 'Manage in Admin'])
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())

    const tree = await screen.findByRole('treegrid', { name: 'My Matters' })
    await openMenu(() => within(tree).findByRole('row', { name: /1001\.1/ }))
    expect(await lastGroup()).toEqual(['Reindex', 'Manage in Admin'])
    await expectNoAxeViolations(document.body)
  })

  it('is on no menu of a person who isn’t an administrator', async () => {
    await renderApp('/folders/7', routes().all)
    await openMenu(() => row(/Lease/))
    expect(await names()).not.toContain('Reindex')
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    await select(/Lease/, /Plan/)
    await openMenu(() => row(/Plan/))
    expect(await names()).not.toContain('Reindex')
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    await openMenu(() => row(/Drafts/))
    expect(await names()).not.toContain('Reindex')
    fireEvent.keyDown(await menu(), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    await openMenu(() => within(pane()).findByRole('link', { name: /1002\.1/ }))
    expect(await names()).not.toContain('Reindex')
  })

  it('isn’t offered for a Store, which has no menu', async () => {
    const shelf = folder({ id: 3, name: 'Archive Store', kind: 'store' })
    await renderApp('/folders/7', admin({ 'GET /v1/folders/7/children': () => children([shelf, letter]) }))
    const target = await row(/Archive Store/)
    // The browser keeps its own menu: there's none of the app's
    expect(fireEvent.contextMenu(target)).toBe(true)
    expect(screen.queryByRole('menu')).toBeNull()
  })
})
