// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { ApiError } from '@healdan/api'
import { keys } from '../queries'
import { expectNoAxeViolations } from '../test/axe'
import { children, document as doc, folder, matter, me, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { addRow, cacheMessage, correspondence, drafts, lease, row, pleadings, routes, select, store, toolbar, workspace } from './testing'

async function openPicker() {
  await userEvent.click(within(await toolbar()).getByRole('button', { name: 'More' }))
  await userEvent.click(await screen.findByRole('menuitem', { name: 'Move To…' }))
  return screen.findByRole('dialog', { name: /^Move \d+ Documents?$/ })
}

describe('The Move To… picker', () => {
  it('starts from Recent Matters and My Matters, and never browses Stores', async () => {
    const { all } = routes()
    const { api } = await renderApp('/folders/7', all)
    await select(/Lease/, /Plan/)
    const dialog = await openPicker()
    expect(dialog.getAttribute('aria-labelledby')).toBeTruthy()
    expect(within(dialog).getByRole('heading', { name: 'Move 2 Documents' })).toBeTruthy()

    const recent = await within(dialog).findByRole('region', { name: 'Recent Matters' })
    expect(within(recent).getByRole('button', { name: /1002\.1 – Commercial Lease/ })).toBeTruthy()
    const mine = within(dialog).getByRole('region', { name: 'My Matters' })
    expect(within(mine).getByRole('button', { name: /1001\.1 – Charter Dispute/ })).toBeTruthy()
    // Each matter with its briefcase in the matters' colour
    expect(within(mine).getByRole('button', { name: /1001\.1/ }).querySelector('svg')!.getAttribute('data-kind')).toBe('matter')
    expect(within(dialog).getByRole('textbox', { name: 'Find a Matter' })).toBeTruthy()
    await expectNoAxeViolations(dialog)
    // No Store is asked for: a Store's id is 2
    expect(api.callsTo('GET /v1/folders/2')).toHaveLength(0)
  })

  it("names each matter and its client apart, in the exact form the left pane's rows are named", async () => {
    const { all } = routes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    const dialog = await openPicker()
    const recent = await within(dialog).findByRole('region', { name: 'Recent Matters' })
    // The matter, a space, then its client: one name, which a screen reader reads as it is drawn
    expect(within(recent).getByRole('button', { name: '1002.1 – Commercial Lease Brightwell' })).toBeTruthy()
    expect(within(recent).getByRole('button', { name: '1002.1 – Commercial Lease Brightwell' }).querySelector('[data-client]')?.textContent).toBe('Brightwell')
  })

  it('leaves the focus on the list once the documents are moved, on the row that follows them, not on the page', async () => {
    const { all } = routes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    const dialog = await openPicker()
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    await userEvent.click(await within(dialog).findByRole('button', { name: /Correspondence/ }))
    const here = await within(dialog).findByRole('button', { name: 'Move Here' })
    await waitFor(() => expect(here.hasAttribute('disabled')).toBe(false))
    await userEvent.click(here)
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await waitFor(() => expect(globalThis.document.activeElement?.closest('[role="grid"]')).toBeTruthy())
  })

  it("leaves a filed email's message alone when it shows a moved document as an attachment's copy, as a moved copy is still its copy", async () => {
    const { all, written } = routes()
    const { queryClient } = await renderApp('/folders/7', all)
    const showsPlan = cacheMessage(queryClient, 10500, 10433)
    const showsOther = cacheMessage(queryClient, 10501, 10999)
    await select(/Plan/)
    const dialog = await openPicker()
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    await userEvent.click(await within(dialog).findByRole('button', { name: /Correspondence/ }))
    const here = await within(dialog).findByRole('button', { name: 'Move Here' })
    await waitFor(() => expect(here.hasAttribute('disabled')).toBe(false))
    await userEvent.click(here)

    await waitFor(() => expect(written.moved).toEqual([{ docNumber: 10433, folderId: 111 }]))
    // The toast comes once the lists have been asked again
    expect(await screen.findByText('Moved 1 document to Correspondence')).toBeTruthy()
    expect(queryClient.getQueryState(showsPlan)?.isInvalidated).toBe(false)
    expect(queryClient.getQueryState(showsOther)?.isInvalidated).toBe(false)
  })

  it('moves the selection into a folder of the chosen matter, each document with its own call', async () => {
    const { all, written } = routes()
    await renderApp('/folders/7', all)
    await select(/Lease/, /Plan/)
    const dialog = await openPicker()
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))

    // A matter's top level takes no documents; a search folder isn't offered
    expect((await within(dialog).findByRole('button', { name: /Correspondence/ })).querySelector('svg')!.getAttribute('data-kind')).toBe('folder')
    expect(within(dialog).queryByRole('button', { name: /My Recent Docs Here/ })).toBeNull()
    expect(within(dialog).getByRole('button', { name: 'Move Here' }).hasAttribute('disabled')).toBe(true)
    expect(within(dialog).getByText('Open a folder inside the matter to move the documents into it.')).toBeTruthy()
    await expectNoAxeViolations(dialog)

    await userEvent.click(within(dialog).getByRole('button', { name: /Correspondence/ }))
    const here = await within(dialog).findByRole('button', { name: 'Move Here' })
    await waitFor(() => expect(here.hasAttribute('disabled')).toBe(false))
    await userEvent.click(here)

    await waitFor(() =>
      expect(written.moved).toEqual([
        { docNumber: 10432, folderId: 111 },
        { docNumber: 10433, folderId: 111 },
      ]),
    )
    expect(await screen.findByText('Moved 2 documents to Correspondence')).toBeTruthy()
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    const grid = await within(screen.getByRole('main')).findByRole('grid')
    await waitFor(() => expect(within(grid).queryByRole('row', { name: /Lease/ })).toBeNull())
  })

  it('goes back up a level, and back to the matters', async () => {
    const { all } = routes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    const dialog = await openPicker()
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    await userEvent.click(await within(dialog).findByRole('button', { name: /Correspondence/ }))
    await userEvent.click(await within(dialog).findByRole('button', { name: 'Up One Level' }))
    expect(await within(dialog).findByRole('button', { name: /Correspondence/ })).toBeTruthy()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Back to Matters' }))
    expect(await within(dialog).findByRole('region', { name: 'Recent Matters' })).toBeTruthy()
  })

  describe('in a folder of many subfolders', () => {
    const names = ['Advice', 'Board Papers', 'Correspondence', 'Drafts', 'Evidence', 'Filings', 'Invoices', 'Pleadings']
    const many = names.map((name, i) => folder({ id: 200 + i, name }))
    const manyRoutes = {
      'GET /v1/folders/110/children': children(many),
      'GET /v1/folders/207': folder({ id: 207, name: 'Pleadings' }),
      'GET /v1/folders/207/children': children([]),
    }
    const shown = (dialog: HTMLElement) => within(within(dialog).getByRole('list', { name: /^Folders in / })).getAllByRole('button').map((one) => one.textContent?.trim())

    async function openMatter(over: Routes = {}) {
      const { all } = routes({ ...manyRoutes, ...over })
      const { queryClient } = await renderApp('/folders/7', all)
      await select(/Lease/)
      const dialog = await openPicker()
      await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
      return { dialog, queryClient, filter: await within(dialog).findByRole('textbox', { name: 'Filter Folders' }) }
    }

    it('narrows them to the ones whose names hold what is typed, whatever its case', async () => {
      const { dialog, filter } = await openMatter()
      expect(shown(dialog)).toEqual(names)
      await userEvent.type(filter, 'PLEAD')
      expect(shown(dialog)).toEqual(['Pleadings'])
      await expectNoAxeViolations(dialog)
    })

    it('says so when none matches, and keeps Move Here to the folder the person is in', async () => {
      const { dialog, filter } = await openMatter()
      // The live region is there, empty, before there is anything to say
      expect(within(dialog).getByRole('status').textContent).toBe('')
      await userEvent.type(filter, 'zzz')
      expect(within(dialog).getByRole('status').textContent).toBe('Nothing found.')
      expect(within(dialog).queryByText('No folders in here.')).toBeNull()
      expect(within(dialog).getByRole('button', { name: 'Move Here' })).toBeTruthy()
    })

    it('stops filtering when a refetch leaves too few folders for the field', async () => {
      let now = many
      const { dialog, filter, queryClient } = await openMatter({ 'GET /v1/folders/110/children': () => children(now) })
      await userEvent.type(filter, 'zzz')
      await within(dialog).findByText('Nothing found.')

      now = many.slice(1)
      await act(() => queryClient.invalidateQueries({ queryKey: keys.subfolders(110) }))

      await waitFor(() => expect(within(dialog).queryByRole('textbox', { name: 'Filter Folders' })).toBeNull())
      expect(shown(dialog)).toEqual(names.slice(1))
      expect(within(dialog).queryByText('Nothing found.')).toBeNull()
    })

    it('starts again in each folder, keeping the focus in the window', async () => {
      const { dialog, filter } = await openMatter()
      await userEvent.type(filter, 'plead')
      await userEvent.click(within(dialog).getByRole('button', { name: /Pleadings/ }))
      await within(dialog).findByText('No folders in here.')
      // A folder of few subfolders has no filter to tab through
      expect(within(dialog).queryByRole('textbox', { name: 'Filter Folders' })).toBeNull()
      const up = within(dialog).getByRole('button', { name: 'Up One Level' })
      await userEvent.click(up)
      const again = await within(dialog).findByRole('textbox', { name: 'Filter Folders' })
      expect((again as HTMLInputElement).value).toBe('')
      expect(shown(dialog)).toEqual(names)
      expect(dialog.contains(globalThis.document.activeElement)).toBe(true)
    })
  })

  it('searches matters with the search box\'s suggestions', async () => {
    const { all } = routes({
      'GET /v1/suggest': { matters: [{ id: 14, number: 3, name: 'Harbour Lease', client: { number: 1003, name: 'Quay Holdings' } }], documents: [] },
      'GET /v1/matters/14': matter({ id: 14, number: 3, display: '1003.3 – Harbour Lease', folderId: 140 }),
      'GET /v1/folders/140': folder({ id: 140, name: '1003.3 – Harbour Lease', kind: 'matter', canFile: false }),
      'GET /v1/folders/140/children': { items: [folder({ id: 141, name: 'Contracts' })], offset: 0, limit: 200, total: 1 },
    })
    await renderApp('/folders/7', all)
    await select(/Lease/)
    const dialog = await openPicker()
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Find a Matter' }), 'Harbour')
    const found = await within(dialog).findByRole('button', { name: /1003\.3 – Harbour Lease/ })
    expect(found.querySelector('svg')!.getAttribute('data-kind')).toBe('matter')
    await userEvent.click(found)
    expect(await within(dialog).findByRole('button', { name: /Contracts/ })).toBeTruthy()
  })

  it('says so when no matter is found', async () => {
    const { all } = routes({ 'GET /v1/suggest': { matters: [], documents: [] } })
    await renderApp('/folders/7', all)
    await select(/Lease/)
    const dialog = await openPicker()
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Find a Matter' }), 'Zzz')
    expect(await within(dialog).findByText('Nothing found.')).toBeTruthy()
  })

  it('names each refused document and why, and lets the others move', async () => {
    const copy = doc({ docNumber: 10600, name: 'Lease.docx' })
    const { all, written } = routes({
      'POST /v1/documents/10432/move': new ApiError(409, 'already-filed', 'A server sentence that must not be shown raw.', { code: 'already-filed', document: copy }),
    })
    await renderApp('/folders/7', all)
    await select(/Lease/, /Plan/)
    const picker = await openPicker()
    await userEvent.click(await within(picker).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    await userEvent.click(await within(picker).findByRole('button', { name: /Correspondence/ }))
    const here = await within(picker).findByRole('button', { name: 'Move Here' })
    await waitFor(() => expect(here.hasAttribute('disabled')).toBe(false))
    await userEvent.click(here)

    const dialog = await screen.findByRole('dialog', { name: "Some Documents Weren't Moved" })
    expect(within(dialog).getByRole('listitem').textContent).toBe('Lease.docx: Already in this matter as # 10600')
    expect(written.moved).toEqual([{ docNumber: 10433, folderId: 111 }])
    expect(await screen.findByText('Moved 1 document to Correspondence')).toBeTruthy()
  })
})

// Moving a folder with the picker (folders and Trash spec 7.5): the places it can't go are greyed out, with the reason
describe('The Move To… picker, for a folder', () => {
  const admin = { 'GET /v1/me': { ...me, admin: true } }
  /** Matter 1001.1 holds Correspondence (7), where Drafts is, Pleadings and a search folder */
  const pickerRoutes = (over = {}) =>
    routes({
      'GET /v1/folders/110/children': children([correspondence, pleadings, folder({ id: 114, name: 'My Recent Docs Here', kind: 'searchFolder' })]),
      'GET /v1/folders/113': pleadings,
      'GET /v1/folders/113/children': children([]),
      ...over,
    })

  async function pickFor(name: RegExp, title: string) {
    fireEvent.contextMenu(await row(name))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Move To…' }))
    return screen.findByRole('dialog', { name: title })
  }
  const here = (dialog: HTMLElement) => within(dialog).findByRole('button', { name: 'Move Here' })
  /** What says why Move Here is greyed out */
  const why = (button: HTMLElement) => globalThis.document.getElementById(button.getAttribute('aria-describedby') ?? '')?.textContent

  it("greys out the folder itself, which doesn't open, and Move Here where it already is", async () => {
    const { all } = pickerRoutes()
    const { api } = await renderApp('/folders/7', all)
    const dialog = await pickFor(/Drafts/, 'Move "Drafts"')
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    await userEvent.click(await within(dialog).findByRole('button', { name: /Correspondence/ }))

    const itself = await within(dialog).findByRole('button', { name: 'Drafts The folder itself' })
    expect(itself.hasAttribute('disabled')).toBe(true)
    fireEvent.click(itself)
    expect(api.callsTo('GET /v1/folders/8/children')).toHaveLength(0)
    const button = await here(dialog)
    await waitFor(() => expect(why(button)).toBe('Already there'))
    expect(button.hasAttribute('disabled')).toBe(true)
    await expectNoAxeViolations(dialog)
  })

  it("greys Move Here out at a matter's top level for anyone but an administrator, and lists no search folder", async () => {
    const { all } = pickerRoutes()
    await renderApp('/folders/7', all)
    const dialog = await pickFor(/Drafts/, 'Move "Drafts"')
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    expect(await within(dialog).findByRole('button', { name: /Pleadings/ })).toBeTruthy()
    expect(within(dialog).queryByRole('button', { name: /My Recent Docs Here/ })).toBeNull()
    const button = await here(dialog)
    await waitFor(() => expect(why(button)).toBe('Administrators only'))
    expect(button.hasAttribute('disabled')).toBe(true)
  })

  it("lets an administrator move a folder to a matter's top level", async () => {
    const { all, written } = pickerRoutes(admin)
    await renderApp('/folders/7', all)
    const dialog = await pickFor(/Drafts/, 'Move "Drafts"')
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    const button = await here(dialog)
    await waitFor(() => expect(button.hasAttribute('disabled')).toBe(false))
    expect(button.getAttribute('aria-describedby')).toBeNull()
    await userEvent.click(button)
    await waitFor(() => expect(written.movedFolders).toEqual([{ id: 8, folderId: 110 }]))
    expect(await screen.findByText('Moved "Drafts" to 1001.1 – Charter Dispute')).toBeTruthy()
  })

  it("with documents in the selection, greys a matter's top level out when nothing selected can go there", async () => {
    const { all } = pickerRoutes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    await addRow(/Drafts/)
    const dialog = await pickFor(/Lease/, 'Move 2 Items')
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    expect(await within(dialog).findByText('Open a folder inside the matter to move the documents into it.')).toBeTruthy()
    expect((await here(dialog)).hasAttribute('disabled')).toBe(true)
  })

  it("greys a matter's top level out for an administrator when the folders selected are there already and the documents can't go", async () => {
    // Pleadings is a top-level folder of 1001.1, shown here among Correspondence's so that it can be selected with Lease
    const { all, written } = pickerRoutes({ ...admin, 'GET /v1/folders/7/children': children([drafts, pleadings, lease]) })
    await renderApp('/folders/7', all)
    await select(/Lease/)
    await addRow(/Pleadings/)
    const dialog = await pickFor(/Lease/, 'Move 2 Items')
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    expect(await within(dialog).findByText('Open a folder inside the matter to move the documents into it.')).toBeTruthy()
    expect((await here(dialog)).hasAttribute('disabled')).toBe(true)
    expect(written.movedFolders).toEqual([])
  })

  it("moves an administrator's folders to a matter's top level with documents selected too, and says the documents stayed, as a drop does", async () => {
    const { all, written } = pickerRoutes(admin)
    const { api } = await renderApp('/folders/7', all)
    await select(/Lease/)
    await addRow(/Drafts/)
    const dialog = await pickFor(/Lease/, 'Move 2 Items')
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    const button = await here(dialog)
    await waitFor(() => expect(button.hasAttribute('disabled')).toBe(false))
    await userEvent.click(button)

    await waitFor(() => expect(written.movedFolders).toEqual([{ id: 8, folderId: 110 }]))
    expect(api.callsTo('POST /v1/documents/*/move')).toHaveLength(0)
    const refusals = await screen.findByRole('dialog', { name: "Some Items Weren't Moved" })
    expect(within(refusals).getAllByRole('listitem').map((one) => one.textContent)).toEqual([expect.stringMatching(/^Lease\.docx: /)])
  })

  it("moves each item with its own call, the documents first, and says where they went", async () => {
    const { all, written } = pickerRoutes()
    const { api } = await renderApp('/folders/7', all)
    await select(/Lease/, /Plan/)
    await addRow(/Drafts/)
    const dialog = await pickFor(/Lease/, 'Move 3 Items')
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    await userEvent.click(await within(dialog).findByRole('button', { name: /Pleadings/ }))
    const button = await here(dialog)
    await waitFor(() => expect(button.hasAttribute('disabled')).toBe(false))
    await userEvent.click(button)

    await waitFor(() => expect(written.movedFolders).toEqual([{ id: 8, folderId: 113 }]))
    expect(written.moved).toEqual([
      { docNumber: 10432, folderId: 113 },
      { docNumber: 10433, folderId: 113 },
    ])
    expect(api.calls.filter((call) => call.method === 'POST').map((call) => call.path)).toEqual(['/v1/documents/10432/move', '/v1/documents/10433/move', '/v1/folders/8/move'])
    expect(await screen.findByText('Moved 3 items to Pleadings')).toBeTruthy()
  })
})

// The picker's copy mode (user app gaps spec 7.4): its own title, button and box, and its own reasons for a greyed-out place
describe('The Copy To… picker', () => {
  /** Matter 1001.1 holds Correspondence (7), where Lease is, and Sealed, which the person can't add to */
  const sealed = folder({ id: 115, name: 'Sealed', canFile: false, path: [store, workspace, { id: 115, name: 'Sealed', kind: 'folder' }] })
  const copyRoutes = (over: Routes = {}) =>
    routes({
      'GET /v1/folders/110/children': children([correspondence, sealed]),
      'GET /v1/folders/115': sealed,
      'GET /v1/folders/115/children': children([]),
      ...over,
    })
  const why = (button: HTMLElement) => globalThis.document.getElementById(button.getAttribute('aria-describedby') ?? '')?.textContent

  async function openCopy(title: string) {
    await userEvent.click(within(await toolbar()).getByRole('button', { name: 'More' }))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Copy To…' }))
    return screen.findByRole('dialog', { name: title })
  }

  it("has the copy's title, Copy Here and the box, unticked, and copies into the folder the document is in already", async () => {
    const { all } = copyRoutes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    const dialog = await openCopy('Copy "Lease.docx" to…')
    expect(within(dialog).getByRole('heading', { name: 'Copy "Lease.docx" to…' })).toBeTruthy()
    const box = within(dialog).getByRole('checkbox', { name: 'Link the Copy to the Original' }) as HTMLInputElement
    expect(box.checked).toBe(false)
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    await userEvent.click(await within(dialog).findByRole('button', { name: /^Correspondence/ }))
    await within(dialog).findByRole('heading', { name: 'Folders in Correspondence' })
    const here = within(dialog).getByRole('button', { name: 'Copy Here' })
    // Where it is already is no reason not to copy it there
    await waitFor(() => expect(here.hasAttribute('disabled')).toBe(false))
    expect(within(dialog).queryByRole('button', { name: 'Move Here' })).toBeNull()
    expect(within(dialog).queryByText('Already there')).toBeNull()
    await expectNoAxeViolations(dialog)
  })

  it("greys out a folder the person can't add to, saying so", async () => {
    const { all, written } = copyRoutes()
    const { api } = await renderApp('/folders/7', all)
    await select(/Lease/)
    const dialog = await openCopy('Copy "Lease.docx" to…')
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    const shut = await within(dialog).findByRole('button', { name: "Sealed You can't add here" })
    expect(shut.hasAttribute('disabled')).toBe(true)
    fireEvent.click(shut)
    expect(api.callsTo('GET /v1/folders/115/children')).toHaveLength(0)
    // At the matter's top level, which holds no documents
    const here = within(dialog).getByRole('button', { name: 'Copy Here' })
    await waitFor(() => expect(why(here)).toBe('Open a folder inside the matter to copy the documents into it.'))
    expect(here.hasAttribute('disabled')).toBe(true)
    expect(written.moved).toEqual([])
  })

  it("greys Copy Here out for a folder at a matter's top level for anyone but an administrator, and in the folder itself", async () => {
    const { all } = copyRoutes({ 'GET /v1/folders/110/children': children([correspondence, pleadings]), 'GET /v1/folders/113': pleadings, 'GET /v1/folders/113/children': children([]) })
    await renderApp('/folders/7', all)
    fireEvent.contextMenu(await row(/Drafts/))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Copy To…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Copy "Drafts" to…' })
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    const here = await within(dialog).findByRole('button', { name: 'Copy Here' })
    await waitFor(() => expect(why(here)).toBe('Administrators only'))
    await userEvent.click(within(dialog).getByRole('button', { name: /^Correspondence/ }))
    expect(await within(dialog).findByRole('button', { name: 'Drafts The folder itself' })).toBeTruthy()
    // Into its own parent, where the server always finds its name taken
    await waitFor(() => expect(why(within(dialog).getByRole('button', { name: 'Copy Here' }))).toBe("There's already one with that name here."))
    expect(within(dialog).getByRole('button', { name: 'Copy Here' }).hasAttribute('disabled')).toBe(true)
    // Anywhere else it can go
    await userEvent.click(within(dialog).getByRole('button', { name: 'Up One Level' }))
    await userEvent.click(await within(dialog).findByRole('button', { name: /^Pleadings/ }))
    await within(dialog).findByRole('heading', { name: 'Folders in Pleadings' })
    await waitFor(() => expect(within(dialog).getByRole('button', { name: 'Copy Here' }).hasAttribute('disabled')).toBe(false))
  })

  it('leaves Copy Here for documents and a folder together in the folder they are in, where the documents are copied as CE names them', async () => {
    const { all } = copyRoutes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    await addRow(/Drafts/)
    const dialog = await openCopy('Copy 2 Items to…')
    await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
    await userEvent.click(await within(dialog).findByRole('button', { name: /^Correspondence/ }))
    await within(dialog).findByRole('heading', { name: 'Folders in Correspondence' })
    await waitFor(() => expect(within(dialog).getByRole('button', { name: 'Copy Here' }).hasAttribute('disabled')).toBe(false))
  })

  it('opens with the box unticked again after a Cancel', async () => {
    const { all } = copyRoutes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    let dialog = await openCopy('Copy "Lease.docx" to…')
    await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Link the Copy to the Original' }))
    expect((within(dialog).getByRole('checkbox', { name: 'Link the Copy to the Original' }) as HTMLInputElement).checked).toBe(true)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    dialog = await openCopy('Copy "Lease.docx" to…')
    expect((within(dialog).getByRole('checkbox', { name: 'Link the Copy to the Original' }) as HTMLInputElement).checked).toBe(false)
  })

  it('never shows the box for a move', async () => {
    const { all } = copyRoutes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    await userEvent.click(within(await toolbar()).getByRole('button', { name: 'More' }))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Move To…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Move 1 Document' })
    expect(within(dialog).queryByRole('checkbox')).toBeNull()
  })
})
