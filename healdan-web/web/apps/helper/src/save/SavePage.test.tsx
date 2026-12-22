// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClientProvider } from '@tanstack/react-query'
import type { components } from '@healdan/api'
import { createQueryClient, createSignedOut, MessagesProvider, ServicesProvider } from '@healdan/shell'
import { ToastRegion } from '@healdan/ui'
import { describe, expect, it, vi } from 'vitest'
import { expectNoPageAxeViolations } from '../../../../packages/ui/src/test/axe'
import type { PageMessage, SaveRequest } from '../bridge'
import { problemLookup } from '../strings'
import { documents, drafts, fakeApi, fieldsPage, folder, form, letter, page, problem, smokeMatter, type Routes } from '../test/fakeApi'
import { SavePage } from './SavePage'

type S = components['schemas']

const REQUEST: SaveRequest = { app: 'LibreOffice', name: 'Engagement letter', formats: ['odt', 'docx'], defaultFormat: 'odt', docNumber: null }

/** Draws the page; `answer` is the helper's request, which by default comes at once */
function draw(request: Partial<SaveRequest> = {}, routes: Routes = {}, answer = Promise.resolve({ ...REQUEST, ...request })) {
  const signedOut = createSignedOut()
  const api = fakeApi(routes, signedOut.mark)
  const send = vi.fn<(message: PageMessage) => void>()
  render(
    <ServicesProvider api={api} signedOut={signedOut}>
      <QueryClientProvider client={createQueryClient({ retry: false })}>
        <MessagesProvider lookup={problemLookup}>
          <SavePage bridge={{ request: answer, send }} />
        </MessagesProvider>
      </QueryClientProvider>
    </ServicesProvider>,
  )
  return { api, send }
}

// The list, which shows Loading… in its place while a place's contents come
const contents = () => screen.findByRole('grid')
const row = async (name: RegExp | string) => within(await contents()).findByRole('row', { name })
const saveButton = () => screen.getByRole('button', { name: 'Save' })
const foot = () => screen.getByRole('contentinfo')

/** Opens Documents from Recent Folders, as a double-click does */
async function openDocuments() {
  fireEvent.doubleClick(await row(/Documents/))
  await screen.findByRole('heading', { level: 1, name: 'Documents' })
  await row(/Drafts/)
}

/** Selects Drafts and waits for its form, whose Document Type is required and empty */
async function selectDrafts() {
  await openDocuments()
  fireEvent.click(await row(/Drafts/))
  await waitFor(() => expect(within(foot()).getByText('Fill in Document Type.')).toBeTruthy())
}

/** Selects Drafts and fills in its Document Type, so Save is on */
async function readyToSave(type = 'Correspondence') {
  await selectDrafts()
  fireEvent.change(screen.getByRole('combobox', { name: /Document Type/ }), { target: { value: type } })
  await waitFor(() => expect(saveButton().getAttribute('disabled')).toBeNull())
}

/** A folder's form with nothing required, so Save turns on as soon as a folder is chosen */
const NOTHING_REQUIRED: Routes = { 'GET /v1/folders/*/form': page(form.filter((field) => !field.required)) }

describe('Save to Healdan', () => {
  it('opens on Recent Folders, with the name ready to type over, the format chosen and Save off', async () => {
    draw()
    expect(await screen.findByRole('heading', { level: 1, name: 'Recent Folders' })).toBeTruthy()
    expect(await row(/Documents/)).toBeTruthy()

    // The left pane picks places: no Trash, no Checked Out to Me, no Recent Documents
    const pane = screen.getByRole('navigation', { name: 'Navigation' })
    expect(within(pane).queryByText('Trash')).toBeNull()
    expect(within(pane).queryByText('Checked Out to Me')).toBeNull()
    expect(within(pane).getByRole('button', { name: 'Folders' })).toBeTruthy()

    const name = screen.getByRole('textbox', { name: /Name/ }) as HTMLInputElement
    expect(name.value).toBe('Engagement letter')
    await waitFor(() => expect(document.activeElement).toBe(name))
    expect([name.selectionStart, name.selectionEnd]).toEqual([0, 'Engagement letter'.length])

    const format = screen.getByRole('combobox', { name: 'File Format' }) as HTMLSelectElement
    expect(format.value).toBe('odt')
    expect(format.selectedOptions[0]!.textContent).toBe('OpenDocument Text (.odt)')

    expect(saveButton().getAttribute('disabled')).not.toBeNull()
    expect(within(foot()).getByText('Choose a folder to file the document in.')).toBeTruthy()
    // Nowhere to go back, forward or up from where it starts
    for (const move of ['Back', 'Forward', 'Up']) expect(screen.getByRole('button', { name: move }).getAttribute('aria-disabled')).toBe('true')
  })

  it("lists a folder's contents, documents greyed and never selected, and saves into the folder selected", async () => {
    draw({}, NOTHING_REQUIRED)
    await openDocuments()
    expect(screen.getByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
    const document = await row(/Letter to Jane Smith/)
    expect(document.getAttribute('aria-disabled')).toBe('true')
    fireEvent.click(document)
    expect(document.getAttribute('aria-selected')).toBeNull()
    // The folder shown is the target until another is selected
    await waitFor(() => expect(within(foot()).getByText('Saves into Documents')).toBeTruthy())

    fireEvent.click(await row(/Drafts/))
    expect((await row(/Drafts/)).getAttribute('aria-selected')).toBe('true')
    await waitFor(() => expect(within(foot()).getByText('Saves into Drafts')).toBeTruthy())
  })

  it('keeps Save off while a required field is empty, saying which, and sends only what was filled in', async () => {
    const { send } = draw()
    await selectDrafts()
    const type = screen.getByRole('combobox', { name: /Document Type/ }) as HTMLSelectElement
    // Marked as required, as the shared control marks it
    expect(type.required).toBe(true)
    // Client and Matter are the matter's, read-only
    expect(screen.getByText('1 – Smoke Client')).toBeTruthy()
    expect(screen.getByText('1.1 – Smoke Matter', { selector: 'dd' })).toBeTruthy()

    expect(saveButton().getAttribute('disabled')).not.toBeNull()
    fireEvent.click(saveButton())
    expect(send).not.toHaveBeenCalled()

    fireEvent.change(type, { target: { value: 'Correspondence' } })
    await waitFor(() => expect(within(foot()).getByText('Saves into Drafts')).toBeTruthy())
    await userEvent.click(saveButton())
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: drafts.id, name: 'Engagement letter', format: 'odt', properties: { documentType: 'Correspondence' } }]])
  })

  it("says while the folder's form loads, and when it can't be read, and keeps Save off", async () => {
    draw({}, { 'GET /v1/folders/112/form': () => new Promise(() => {}), 'GET /v1/folders/111/form': problem(500, 'server-error') })
    await openDocuments()
    await waitFor(() => expect(within(foot()).getByText("The properties couldn't be read from Healdan. Try again in a moment.")).toBeTruthy())
    expect(saveButton().getAttribute('disabled')).not.toBeNull()
    fireEvent.click(await row(/Drafts/))
    await waitFor(() => expect(within(foot()).getByText('Loading the properties…')).toBeTruthy())
    expect(saveButton().getAttribute('disabled')).not.toBeNull()
  })

  it('saves in the format chosen, under the name typed, trimmed, for the helper to drop an offered extension from', async () => {
    const { send } = draw()
    await readyToSave('Memo')
    fireEvent.change(screen.getByRole('combobox', { name: 'File Format' }), { target: { value: 'docx' } })
    const name = screen.getByRole('textbox', { name: /Name/ })
    await userEvent.clear(name)
    await userEvent.type(name, ' Lease.docx ')
    await userEvent.click(saveButton())
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: drafts.id, name: 'Lease.docx', format: 'docx', properties: { documentType: 'Memo' } }]])
  })

  it("keeps Save off for a name the helper won't file, in the helper's words", async () => {
    draw()
    await readyToSave()
    const name = screen.getByRole('textbox', { name: /Name/ })
    for (const [typed, why] of [
      ['Leases/2026', "A name can't contain / or \\."],
      ['a'.repeat(252), 'The name is too long: at most 255 characters with its extension.'],
    ]) {
      fireEvent.change(name, { target: { value: typed } })
      expect(saveButton().getAttribute('disabled')).not.toBeNull()
      expect(within(foot()).getByText(why!)).toBeTruthy()
    }
    fireEvent.change(name, { target: { value: 'a'.repeat(251) } })
    await waitFor(() => expect(saveButton().getAttribute('disabled')).toBeNull())
  })

  it('keeps Save off for a name that is an offered extension alone, or spaces', async () => {
    draw()
    await readyToSave()
    const name = screen.getByRole('textbox', { name: /Name/ })
    for (const typed of ['.docx', '   ']) {
      await userEvent.clear(name)
      await userEvent.type(name, typed)
      expect(saveButton().getAttribute('disabled')).not.toBeNull()
      expect(within(foot()).getByText('Give the document a name.')).toBeTruthy()
    }
  })

  it('answers Save to Local Computer, Cancel and Esc, and then ends its session', async () => {
    const fetch = vi.mocked(globalThis.fetch)
    for (const [press, message] of [
      [() => userEvent.click(screen.getByRole('button', { name: 'Save to Local Computer…' })), { type: 'local' }],
      [() => userEvent.click(screen.getByRole('button', { name: 'Cancel' })), { type: 'cancel' }],
      [() => userEvent.keyboard('{Escape}'), { type: 'cancel' }],
    ] as const) {
      fetch.mockClear()
      const { send } = draw()
      await screen.findByRole('heading', { level: 1, name: 'Recent Folders' })
      expect(fetch).not.toHaveBeenCalled()
      await press()
      expect(send.mock.calls).toEqual([[message]])
      expect(fetch.mock.calls).toEqual([['/api/v1/session', { method: 'DELETE', credentials: 'same-origin', keepalive: true, headers: { 'X-Healdan-Client': 'web' } }]])
      cleanup()
    }
  })

  it("cancels on Esc while it waits for the helper's request, and ends its session", async () => {
    const fetch = vi.mocked(globalThis.fetch)
    const { send } = draw({}, {}, new Promise<SaveRequest>(() => {}))
    expect(screen.getByText('Loading…')).toBeTruthy()
    await userEvent.keyboard('{Escape}')
    expect(send.mock.calls).toEqual([[{ type: 'cancel' }]])
    expect(fetch.mock.calls.filter(([url]) => url === '/api/v1/session')).toHaveLength(1)
  })

  it('cancels on Esc while Save as New Document reads its original', async () => {
    const { send } = draw({ docNumber: 12 }, { 'GET /v1/documents/12': () => new Promise(() => {}) })
    await screen.findByText('Loading…')
    await userEvent.keyboard('{Escape}')
    expect(send.mock.calls).toEqual([[{ type: 'cancel' }]])
  })

  it('empties the search box on Esc, and stays open', async () => {
    const { send } = draw()
    await screen.findByRole('heading', { level: 1, name: 'Recent Folders' })
    const search = screen.getByRole('searchbox', { name: 'Search' }) as HTMLInputElement
    await userEvent.type(search, 'smoke')
    await userEvent.keyboard('{Escape}')
    expect(search.value).toBe('')
    expect(send).not.toHaveBeenCalled()
  })

  it("closes a date's calendar on Esc, and stays open", async () => {
    const dated: Routes = { 'GET /v1/folders/*/form': page([...form.filter((field) => !field.required), { ...form[0]!, name: 'dateSigned', label: 'Date Signed', type: 'date', editable: true, value: null, source: null }]) }
    const { send } = draw({}, dated)
    await openDocuments()
    fireEvent.click(await row(/Drafts/))
    await userEvent.click(await screen.findByRole('button', { name: /calendar/i }))
    await screen.findByRole('dialog')
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(send).not.toHaveBeenCalled()
  })

  it('ends its session when the page goes, once', async () => {
    const fetch = vi.mocked(globalThis.fetch)
    draw()
    await screen.findByRole('heading', { level: 1, name: 'Recent Folders' })
    window.dispatchEvent(new Event('pagehide'))
    window.dispatchEvent(new Event('pagehide'))
    expect(fetch.mock.calls.filter(([url]) => url === '/api/v1/session')).toHaveLength(1)
  })

  it('makes a new folder in the folder shown, lists it and selects it', async () => {
    let made = false
    const briefs = folder([...documents.path, { id: 113, name: 'Briefs', kind: 'folder' }])
    const { api } = draw({}, {
      ...NOTHING_REQUIRED,
      'POST /v1/folders': () => {
        made = true
        return briefs
      },
      'GET /v1/folders/111/children': () => page(made ? [briefs, drafts, letter] : [drafts, letter]),
    })
    await openDocuments()
    await userEvent.click(screen.getByRole('button', { name: 'New Folder' }))
    await userEvent.type(screen.getByRole('textbox', { name: 'Name of the New Folder' }), 'Briefs{Enter}')
    await waitFor(async () => expect((await row(/Briefs/)).getAttribute('aria-selected')).toBe('true'))
    expect(api.callsTo('POST /v1/folders').map((call) => call.body)).toEqual([{ parentId: documents.id, name: 'Briefs' }])
    expect(within(foot()).getByText('Saves into Briefs')).toBeTruthy()
    expect(screen.queryByRole('textbox', { name: 'Name of the New Folder' })).toBeNull()
  })

  it("doesn't select a new folder made after the person moved to another place", async () => {
    let finish!: () => void
    const briefs = folder([...documents.path, { id: 113, name: 'Briefs', kind: 'folder' }])
    const { api } = draw({}, {
      ...NOTHING_REQUIRED,
      'POST /v1/folders': () => new Promise((resolve) => (finish = () => resolve(briefs))),
    })
    await openDocuments()
    await userEvent.click(screen.getByRole('button', { name: 'New Folder' }))
    await userEvent.type(screen.getByRole('textbox', { name: 'Name of the New Folder' }), 'Briefs{Enter}')
    await waitFor(() => expect(api.callsTo('POST /v1/folders')).toHaveLength(1))
    // Drafts is opened while the folder is being made, then the folder comes
    fireEvent.doubleClick(await row(/Drafts/))
    await screen.findByRole('heading', { level: 1, name: 'Drafts' })
    finish()
    await waitFor(() => expect(within(foot()).getByText('Saves into Drafts')).toBeTruthy())
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(within(foot()).getByText('Saves into Drafts')).toBeTruthy()
  })

  it("closes New Folder's bar when the person leaves the folder, so it isn't there on return", async () => {
    draw({}, NOTHING_REQUIRED)
    await openDocuments()
    await userEvent.click(screen.getByRole('button', { name: 'New Folder' }))
    expect(screen.getByRole('textbox', { name: 'Name of the New Folder' })).toBeTruthy()
    fireEvent.doubleClick(await row(/Drafts/))
    await screen.findByRole('heading', { level: 1, name: 'Drafts' })
    await userEvent.click(screen.getByRole('button', { name: 'Back' }))
    await screen.findByRole('heading', { level: 1, name: 'Documents' })
    await row(/Drafts/)
    expect(screen.queryByRole('textbox', { name: 'Name of the New Folder' })).toBeNull()
  })

  it("keeps a picked person's name when another folder's form shows the field, and saves that person", async () => {
    const author: S['ProfileField'] = { name: 'author', label: 'Author', type: 'user', required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, classes: null }
    const { send } = draw({}, {
      'GET /v1/folders/*/form': page([...form.filter((field) => !field.required), author]),
      'GET /v1/users': page([{ id: 7, username: 'pat', name: 'Pat Example' }]),
    })
    await openDocuments()
    const field = (await screen.findByRole('combobox', { name: 'Author' })) as HTMLInputElement
    await userEvent.type(field, 'pa')
    await userEvent.click(await within(await screen.findByRole('listbox')).findByRole('option', { name: 'Pat Example' }))
    expect(field.value).toBe('Pat Example')
    // Drafts' form, not read yet, takes the place of Documents': the field is drawn afresh, still naming the person
    fireEvent.click(await row(/Drafts/))
    await waitFor(() => expect(within(foot()).getByText('Saves into Drafts')).toBeTruthy())
    expect(((await screen.findByRole('combobox', { name: 'Author' })) as HTMLInputElement).value).toBe('Pat Example')
    await userEvent.click(saveButton())
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: drafts.id, name: 'Engagement letter', format: 'odt', properties: { author: { id: 7 } } }]])
  })

  it("says why a new folder wasn't made, and selects nothing", async () => {
    draw({}, { ...NOTHING_REQUIRED, 'POST /v1/folders': problem(403, 'forbidden') })
    await openDocuments()
    await userEvent.click(screen.getByRole('button', { name: 'New Folder' }))
    await userEvent.type(screen.getByRole('textbox', { name: 'Name of the New Folder' }), 'Briefs{Enter}')
    expect(await screen.findByText("You don't have permission to do that.")).toBeTruthy()
    expect(within(await contents()).queryAllByRole('row').filter((one) => one.getAttribute('aria-selected') === 'true')).toEqual([])
    expect(within(foot()).getByText('Saves into Documents')).toBeTruthy()
  })

  it('stars the folder shown, and takes the star off', async () => {
    let starred = false
    const favorite = { id: 901, type: 'folder', name: 'Documents', item: documents }
    const { api } = draw({}, {
      'POST /v1/me/favorites': () => {
        starred = true
        return favorite
      },
      'DELETE /v1/me/favorites/*': () => {
        starred = false
        return undefined
      },
      'GET /v1/me/favorites': () => page(starred ? [favorite] : []),
    })
    await openDocuments()
    await userEvent.click(await screen.findByRole('button', { name: 'Add to Favorites' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Remove from Favorites' }))
    await screen.findByRole('button', { name: 'Add to Favorites' })
    expect(api.calls.filter((call) => call.path.startsWith('/v1/me/favorites') && call.method !== 'GET').map((call) => `${call.method} ${call.path}`)).toEqual([
      'POST /v1/me/favorites',
      'DELETE /v1/me/favorites/901',
    ])
    expect(api.callsTo('POST /v1/me/favorites')[0]!.body).toEqual({ folderId: documents.id })
  })

  it("says which app offered no formats, in place of the list, and won't save", async () => {
    draw({ app: 'Word', formats: [], defaultFormat: null })
    await openDocuments()
    expect(within(foot()).getByText("Word didn't say which formats it can save in.")).toBeTruthy()
    expect(screen.getAllByText("Word didn't say which formats it can save in.")).toHaveLength(2)
  })

  it("says LibreOffice offered no formats, in place of the list, and won't save", async () => {
    draw({ formats: [], defaultFormat: null })
    await openDocuments()
    fireEvent.click(await row(/Drafts/))
    expect(within(foot()).getByText("LibreOffice didn't say which formats it can save in.")).toBeTruthy()
    expect(screen.getAllByText("LibreOffice didn't say which formats it can save in.").length).toBeGreaterThan(0)
    expect(screen.queryByRole('combobox', { name: 'File Format' })).toBeNull()
    expect(saveButton().getAttribute('disabled')).not.toBeNull()
  })

  it("opens Save as New Document on the original's folder, with its properties and its name", async () => {
    const { send } = draw({ docNumber: 12, name: 'Letter to Jane Smith #12 v1.0' })
    expect(await screen.findByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
    const name = screen.getByRole('textbox', { name: /Name/ }) as HTMLInputElement
    expect(name.value).toBe('Letter to Jane Smith')
    const type = (await screen.findByRole('combobox', { name: /Document Type/ })) as HTMLSelectElement
    expect(type.value).toBe('Memo')
    await waitFor(() => expect(within(foot()).getByText('Saves into Documents')).toBeTruthy())
    await userEvent.click(saveButton())
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: documents.id, name: 'Letter to Jane Smith', format: 'odt', properties: { documentType: 'Memo' } }]])
  })

  // As the native window's Carry: only what differs from the form it was made on goes to another folder's form
  it("gives another folder's own value to a property the original had from its folder, and carries one it changed", async () => {
    const withType = (value: string) => page(form.map((one) => (one.name === 'documentType' ? { ...one, value, source: 'inherited' as const } : one)))
    const { send } = draw({ docNumber: 12 }, {
      // Documents gives Memo, which the original has from it; Drafts gives Pleading
      'GET /v1/folders/111/form': withType('Memo'),
      'GET /v1/folders/112/form': withType('Pleading'),
    })
    expect(((await screen.findByRole('combobox', { name: /Document Type/ })) as HTMLSelectElement).value).toBe('Memo')
    fireEvent.click(await row(/Drafts/))
    await waitFor(() => expect(within(foot()).getByText('Saves into Drafts')).toBeTruthy())
    expect((screen.getByRole('combobox', { name: /Document Type/ }) as HTMLSelectElement).value).toBe('Pleading')

    // A value changed on Drafts' form differs from it, so it carries back to Documents', reached by opening Drafts and
    // going up
    fireEvent.change(screen.getByRole('combobox', { name: /Document Type/ }), { target: { value: 'Correspondence' } })
    fireEvent.doubleClick(await row(/Drafts/))
    await screen.findByRole('heading', { level: 1, name: 'Drafts' })
    await userEvent.click(screen.getByRole('button', { name: 'Up' }))
    await screen.findByRole('heading', { level: 1, name: 'Documents' })
    await waitFor(() => expect(within(foot()).getByText('Saves into Documents')).toBeTruthy())
    expect((screen.getByRole('combobox', { name: /Document Type/ }) as HTMLSelectElement).value).toBe('Correspondence')
    await userEvent.click(saveButton())
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: documents.id, name: 'Letter to Jane Smith', format: 'odt', properties: { documentType: 'Correspondence' } }]])
  })

  it('adds the matter it saves into to My Matters with +, and the tree shows it, the window left as it was (#418)', async () => {
    let mine: S['MatterView'][] = []
    const { api, send } = draw({}, {
      ...NOTHING_REQUIRED,
      'GET /v1/matters/mine': () => page(mine),
      'PUT /v1/me/matters/*': () => {
        mine = [smokeMatter]
        return undefined
      },
    })
    await openDocuments()
    const pane = screen.getByRole('navigation', { name: 'Navigation' })
    const add = await within(pane).findByRole('button', { name: 'Add This Matter to My Matters' })
    // Pressed from the keyboard, so the focus is the +'s
    add.focus()
    await userEvent.keyboard('{Enter}')
    const tree = await within(pane).findByRole('treegrid', { name: 'My Matters' })
    const matter = within(tree).getByRole('row', { name: /1\.1 – Smoke Matter/ })
    expect(api.callsTo('PUT /v1/me/matters/110')).toHaveLength(1)
    // Once it's there, + has nothing to add, and the window still saves where it did: nothing was sent to the helper
    await waitFor(() => expect(within(pane).queryByRole('button', { name: 'Add This Matter to My Matters' })).toBeNull())
    // The focus the + held goes to the matter's row, not to the page
    await waitFor(() => expect(document.activeElement).toBe(matter))
    expect(screen.getByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
    expect(within(foot()).getByText('Saves into Documents')).toBeTruthy()
    expect(send).not.toHaveBeenCalledWith(expect.objectContaining({ type: 'save' }))
  })

  it('offers + for the folder chosen in a list, and none outside a matter or for a matter already in My Matters', async () => {
    draw({}, { 'GET /v1/matters/mine': page([]) })
    // Recent Folders is no place in a matter, so nothing is offered until a folder in one is chosen
    await row(/Documents/)
    const pane = screen.getByRole('navigation', { name: 'Navigation' })
    // My Matters' own note, so My Matters is known: My Favorites says None yet. too
    await within(within(pane).getByRole('region', { name: 'My Matters' })).findByText('None yet.')
    expect(within(pane).queryByRole('button', { name: 'Add This Matter to My Matters' })).toBeNull()
    fireEvent.click(await row(/Documents/))
    expect(await within(pane).findByRole('button', { name: 'Add This Matter to My Matters' })).toBeTruthy()
    cleanup()

    // The default My Matters holds the matter already. Once the tree and the folder shown are known, nothing is offered.
    draw({}, NOTHING_REQUIRED)
    await openDocuments()
    await within(screen.getByRole('navigation', { name: 'Navigation' })).findByRole('treegrid', { name: 'My Matters' })
    await waitFor(() => expect(within(foot()).getByText('Saves into Documents')).toBeTruthy())
    expect(screen.queryByRole('button', { name: 'Add This Matter to My Matters' })).toBeNull()
  })

  it('says a refused + in a toast, and keeps it offered', async () => {
    // The page's toasts are drawn by App's region, which this test draws beside the page
    render(<ToastRegion />)
    const { api } = draw({}, { 'GET /v1/matters/mine': page([]), 'PUT /v1/me/matters/*': problem(404, 'not-found') })
    await openDocuments()
    await userEvent.click(await screen.findByRole('button', { name: 'Add This Matter to My Matters' }))
    // The shared catalogue's words for not-found, as the helper's catalogue has none of its own
    expect(within(await screen.findByRole('alertdialog')).getByText("Not found, or you can't see it.")).toBeTruthy()
    expect(api.callsTo('PUT /v1/me/matters/110')).toHaveLength(1)
    expect(screen.getByRole('button', { name: 'Add This Matter to My Matters' })).toBeTruthy()
  })

  it('answers Save only once a + on its way has come, as the answer ends the session (#418)', async () => {
    let finish = () => {}
    const { send } = draw({}, {
      ...NOTHING_REQUIRED,
      'GET /v1/matters/mine': page([]),
      'PUT /v1/me/matters/*': () => new Promise<undefined>((resolve) => (finish = () => resolve(undefined))),
    })
    await openDocuments()
    await userEvent.click(await screen.findByRole('button', { name: 'Add This Matter to My Matters' }))
    await waitFor(() => expect(saveButton().getAttribute('disabled')).toBeNull())
    fireEvent.click(saveButton())
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(send).not.toHaveBeenCalledWith(expect.objectContaining({ type: 'save' }))
    finish()
    await waitFor(() => expect(send).toHaveBeenCalledWith(expect.objectContaining({ type: 'save', folderId: documents.id })))
  })

  it('says the helper is no longer signed in once a call answers 401, turns Save off, and still cancels', async () => {
    let revoked = false
    const { send } = draw({}, { 'POST /v1/me/favorites': () => (revoked ? problem(401, 'unauthenticated') : undefined) })
    await readyToSave()
    expect(screen.queryByText('Healdan Helper is no longer signed in. Close this window and save again.')).toBeNull()

    // The token is revoked while the window is open: the page's next call is 401
    revoked = true
    await userEvent.click(screen.getByRole('button', { name: 'Add to Favorites' }))
    expect(await within(foot()).findByText('Healdan Helper is no longer signed in. Close this window and save again.')).toBeTruthy()
    expect(saveButton().getAttribute('disabled')).not.toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(send.mock.calls).toEqual([[{ type: 'cancel' }]])
  })

  it('says when a search stopped at the first 50 found', async () => {
    const many = Array.from({ length: 50 }, (_, i) => folder([...documents.path, { id: 200 + i, name: `Smoke ${i}`, kind: 'folder' }]))
    draw({}, { 'GET /v1/search': { items: many, offset: 0, limit: 50, total: 120 } })
    await screen.findByRole('heading', { level: 1, name: 'Recent Folders' })
    await userEvent.type(screen.getByRole('searchbox', { name: 'Search' }), 'smoke{Enter}')
    await row(/Smoke 49/)
    expect(screen.getByText('Showing the first 50: add words to narrow the search.')).toBeTruthy()
  })

  it('starts the search on Matters, and opens a matter found to its folders', async () => {
    const { api } = draw()
    await screen.findByRole('heading', { level: 1, name: 'Recent Folders' })
    // A Save window starts on Matters: the matter is what a person looks for first
    expect((screen.getByRole('combobox', { name: 'Search In' }) as HTMLSelectElement).value).toBe('matters')
    await userEvent.type(screen.getByRole('searchbox', { name: 'Search' }), 'smoke{Enter}')
    expect(await screen.findByRole('heading', { level: 1, name: 'Matters matching “smoke”' })).toBeTruthy()
    expect(api.callsTo('GET /v1/search')[0]!.query).toMatchObject({ scope: 'matters', q: 'smoke', zone: Intl.DateTimeFormat().resolvedOptions().timeZone })
    fireEvent.doubleClick(await row(/1\.1 – Smoke Matter/))
    expect(await screen.findByRole('heading', { level: 1, name: '1.1 – Smoke Matter' })).toBeTruthy()
    expect(await row(/Documents/)).toBeTruthy()
    // The matter's own folder takes no documents
    expect(within(foot()).getByText('Choose a folder to file the document in.')).toBeTruthy()
  })

  it('on the Save page, choosing Recent ▸ Clients switches the search to Clients', async () => {
    draw()
    await screen.findByRole('heading', { level: 1, name: 'Recent Folders' })
    const scope = screen.getByRole('combobox', { name: 'Search In' }) as HTMLSelectElement
    expect(scope.value).toBe('matters')
    await userEvent.click(within(screen.getByRole('navigation', { name: 'Navigation' })).getByRole('button', { name: 'Clients' }))
    await screen.findByRole('heading', { level: 1, name: 'Recent Clients' })
    expect(scope.value).toBe('clients')
    expect(screen.getByRole('searchbox', { name: 'Search' }).getAttribute('placeholder')).toBe('Search clients')
  })

  it("on the Save page, a client opens at its own matters, where nothing can be filed until a matter's folder is chosen", async () => {
    draw()
    await screen.findByRole('heading', { level: 1, name: 'Recent Folders' })
    await userEvent.click(within(screen.getByRole('navigation', { name: 'Navigation' })).getByRole('button', { name: 'Clients' }))
    fireEvent.doubleClick(await row(/Smoke Client/))
    expect(await screen.findByRole('heading', { level: 1, name: 'Smoke Client' })).toBeTruthy()
    expect(within(foot()).getByText('Choose a folder to file the document in.')).toBeTruthy()
    fireEvent.doubleClick(await row(/1\.1 – Smoke Matter/))
    expect(await screen.findByRole('heading', { level: 1, name: '1.1 – Smoke Matter' })).toBeTruthy()
  })

  it('on the Save page, Enter in Name presses Save when it is on, and does nothing when it is off', async () => {
    const { send } = draw()
    await selectDrafts()
    const name = screen.getByRole('textbox', { name: /Name/ })
    // Off: Document Type is required and empty
    await userEvent.type(name, '{Enter}')
    expect(send).not.toHaveBeenCalled()
    expect(within(foot()).getByText('Fill in Document Type.')).toBeTruthy()

    fireEvent.change(screen.getByRole('combobox', { name: /Document Type/ }), { target: { value: 'Correspondence' } })
    await waitFor(() => expect(saveButton().getAttribute('disabled')).toBeNull())
    // A list keeps Enter for itself
    screen.getByRole('combobox', { name: 'File Format' }).focus()
    await userEvent.keyboard('{Enter}')
    expect(send).not.toHaveBeenCalled()
    await userEvent.type(name, '{Enter}')
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: drafts.id, name: 'Engagement letter', format: 'odt', properties: { documentType: 'Correspondence' } }]])
  })

  it("doesn't press Save on an Enter in Name that is part of a composition", async () => {
    const { send } = draw()
    await readyToSave()
    const name = screen.getByRole('textbox', { name: /Name/ })
    fireEvent.keyDown(name, { key: 'Enter', isComposing: true })
    // WebKit, the helper's web view on macOS, sends the keydown that commits a composition with isComposing false and keyCode 229
    fireEvent.keyDown(name, { key: 'Enter', keyCode: 229 })
    expect(send).not.toHaveBeenCalled()
    fireEvent.keyDown(name, { key: 'Enter', keyCode: 13 })
    expect(send).toHaveBeenCalledTimes(1)
  })

  it('presses Save once for an Enter held down in Name', async () => {
    const { send } = draw()
    await readyToSave()
    const name = screen.getByRole('textbox', { name: /Name/ })
    fireEvent.keyDown(name, { key: 'Enter', keyCode: 13 })
    fireEvent.keyDown(name, { key: 'Enter', keyCode: 13, repeat: true })
    fireEvent.keyDown(name, { key: 'Enter', keyCode: 13, repeat: true })
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: drafts.id, name: 'Engagement letter', format: 'odt', properties: { documentType: 'Correspondence' } }]])
  })

  it("presses Save on Enter in a property's one-line text field when it is on", async () => {
    const subject: S['ProfileField'] = { name: 'subject', label: 'Subject', type: 'string', required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, classes: null }
    const { send } = draw({}, { 'GET /v1/folders/*/form': page([...form, subject]) })
    await readyToSave()
    await userEvent.type(screen.getByRole('textbox', { name: 'Subject' }), 'Lease{Enter}')
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: drafts.id, name: 'Engagement letter', format: 'odt', properties: { documentType: 'Correspondence', subject: 'Lease' } }]])
  })

  it('moves the focus with the arrow keys and leaves the selection, the folder Save saves into, as it was', async () => {
    draw()
    await openDocuments()
    fireEvent.click(await row(/Drafts/))
    ;(await row(/Drafts/)).focus()
    await userEvent.keyboard('{ArrowDown}')
    expect(document.activeElement).toBe(await row(/Letter to Jane Smith/))
    expect((await row(/Drafts/)).getAttribute('aria-selected')).toBe('true')
    expect((await row(/Letter to Jane Smith/)).getAttribute('aria-selected')).toBeNull()
  })

  it("says who holds a held document in a folder's list", async () => {
    const held: S['DocumentView'] = { ...letter, docNumber: 13, reference: '13', name: 'Lease heads.docx', hold: { kind: 'checkout', by: { id: 2, name: 'Jane Smith' }, since: null, device: null, heldOn: null } }
    draw({}, { 'GET /v1/folders/111/children': page([drafts, letter, held]) })
    await openDocuments()
    const document = await row(/Lease heads/)
    expect(within(document).getByText('Checked out to Jane Smith')).toBeTruthy()
    expect(document.getAttribute('aria-disabled')).toBe('true')
  })

  it('goes into a folder once for an Enter held down, and not for one that ends a composition', async () => {
    draw()
    fireEvent.keyDown(await row(/Documents/), { key: 'Enter', isComposing: true })
    fireEvent.keyDown(await row(/Documents/), { key: 'Enter', keyCode: 229 })
    expect(screen.getByRole('heading', { level: 1, name: 'Recent Folders' })).toBeTruthy()
    fireEvent.keyDown(await row(/Documents/), { key: 'Enter' })
    await screen.findByRole('heading', { level: 1, name: 'Documents' })
    fireEvent.keyDown(await row(/Drafts/), { key: 'Enter', repeat: true })
    expect(screen.getByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
  })

  it("opens a place from the keyboard, the focus following into the new place's list", async () => {
    draw()
    const inGrid = async () => (await contents()).contains(document.activeElement)
    const first = await row(/Documents/)
    first.focus()
    fireEvent.keyDown(first, { key: 'Enter' })
    await row(/Drafts/)
    await waitFor(async () => expect(await inGrid()).toBe(true))

    // A place with nothing in it gives the focus to its heading
    fireEvent.keyDown(await row(/Drafts/), { key: 'Enter' })
    const heading = await screen.findByRole('heading', { level: 1, name: 'Drafts' })
    await screen.findByText('Nothing here yet.')
    await waitFor(() => expect(document.activeElement).toBe(heading))
  })

  it('leaves the focus where the person puts it while the place opened from the keyboard loads', async () => {
    let answer!: (items: unknown) => void
    draw({}, { 'GET /v1/folders/111/children': () => new Promise((resolve) => (answer = resolve)) })
    const first = await row(/Documents/)
    first.focus()
    fireEvent.keyDown(first, { key: 'Enter' })
    await screen.findByRole('heading', { level: 1, name: 'Documents' })

    // Into Name, typing, while Documents loads, and after it has
    const name = screen.getByRole('textbox', { name: /Name/ })
    await userEvent.click(name)
    await userEvent.type(name, ' draft')
    expect(document.activeElement).toBe(name)
    answer(page([drafts, letter]))
    await row(/Drafts/)
    // Typed wherever the focus is (userEvent.type would click Name first, giving the focus back)
    expect(document.activeElement).toBe(name)
    await userEvent.keyboard(' two')
    expect(document.activeElement).toBe(name)
    expect((name as HTMLInputElement).value).toBe('Engagement letter draft two')
  })

  it("leaves the focus in New Folder's name when it is opened while the place opened from the keyboard loads", async () => {
    let answer!: (items: unknown) => void
    draw({}, { 'GET /v1/folders/111/children': () => new Promise((resolve) => (answer = resolve)) })
    const first = await row(/Documents/)
    first.focus()
    fireEvent.keyDown(first, { key: 'Enter' })
    await screen.findByRole('heading', { level: 1, name: 'Documents' })

    await userEvent.click(await screen.findByRole('button', { name: 'New Folder' }))
    const field = screen.getByRole('textbox', { name: 'Name of the New Folder' }) as HTMLInputElement
    await userEvent.type(field, 'Bri')
    expect(document.activeElement).toBe(field)
    answer(page([drafts, letter]))
    await row(/Drafts/)
    // Typed wherever the focus is (userEvent.type would click the field first, giving the focus back)
    expect(document.activeElement).toBe(field)
    await userEvent.keyboard('efs')
    expect(document.activeElement).toBe(field)
    expect(field.value).toBe('Briefs')
  })

  it('stops following a place opened from the keyboard once another place is shown some other way', async () => {
    let answer!: (items: unknown) => void
    draw({}, { 'GET /v1/folders/111/children': () => new Promise((resolve) => (answer = resolve)) })
    const first = await row(/Documents/)
    first.focus()
    fireEvent.keyDown(first, { key: 'Enter' })
    const heading = await screen.findByRole('heading', { level: 1, name: 'Documents' })
    // The heading holds the focus while Documents loads
    await waitFor(() => expect(document.activeElement).toBe(heading))

    // The pane shows Recent Clients, by a click that leaves the focus where it is
    fireEvent.click(within(screen.getByRole('navigation', { name: 'Navigation' })).getByRole('button', { name: 'Clients' }))
    await screen.findByRole('heading', { level: 1, name: 'Recent Clients' })
    await row(/Smoke Client/)
    answer(page([drafts, letter]))
    await row(/Smoke Client/)
    expect(document.activeElement).toBe(heading)
    expect((await contents()).contains(document.activeElement)).toBe(false)
  })

  it('leaves the focus on Back when it is pressed while the place opened from the keyboard loads', async () => {
    draw({}, { 'GET /v1/folders/111/children': () => new Promise(() => {}) })
    const first = await row(/Documents/)
    first.focus()
    fireEvent.keyDown(first, { key: 'Enter' })
    await screen.findByRole('heading', { level: 1, name: 'Documents' })
    const back = screen.getByRole('button', { name: 'Back' })
    await userEvent.click(back)
    // Recent Folders is known already, so its list draws at once
    await row(/Documents/)
    expect(document.activeElement).toBe(back)
  })

  it('goes back, forward and up from the top bar, the focus staying on the button pressed', async () => {
    draw()
    fireEvent.doubleClick(await row(/Documents/))
    fireEvent.doubleClick(await row(/Drafts/))
    await screen.findByRole('heading', { level: 1, name: 'Drafts' })
    await userEvent.click(screen.getByRole('button', { name: 'Up' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
    await userEvent.click(screen.getByRole('button', { name: 'Back' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Drafts' })).toBeTruthy()
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Back' }))
    await userEvent.click(screen.getByRole('button', { name: 'Forward' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
    await row(/Drafts/)
    // Nowhere further to go forward: the button is off, and keeps the focus
    const forward = screen.getByRole('button', { name: 'Forward' })
    expect(forward.getAttribute('aria-disabled')).toBe('true')
    expect(document.activeElement).toBe(forward)
    await userEvent.keyboard('{Enter}')
    expect(screen.getByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
  })

  it('has no accessibility violations', async () => {
    draw()
    await selectDrafts()
    await screen.findByRole('combobox', { name: /Document Type/ })
    await expectNoPageAxeViolations(document, 'Healdan Helper')
  })
})

describe('Save to Healdan by Class', () => {
  const options = ['Invoice', 'Letters'].map((value) => ({ value, label: value, class: null }))
  const text = (name: string, label: string, over: Partial<S['ProfileField']> = {}): S['ProfileField'] => ({ name, label, type: 'string', required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, classes: null, ...over })
  const listed = (values: Record<string, string> = {}) =>
    [
      text('docclass', 'Class', { options }),
      text('invoiceno', 'Invoice No', { classes: ['Invoice'], required: true }),
      text('reference', 'Reference', { classes: ['Invoice', 'Letters'] }),
    ].map((one) => ({ ...one, value: values[one.name] ?? null }))

  it("doesn't carry a property the target's Class lacks into Save as New Document, and carries one it has", async () => {
    const { send } = draw({ docNumber: 12 }, {
      // The original has no Class of its own and counts as Invoice; the folder's Class is Letters
      'GET /v1/documents/12/properties': fieldsPage(listed({ invoiceno: 'INV-7', reference: 'R-1' }), 'Invoice'),
      'GET /v1/folders/*/form': fieldsPage(listed(), 'Letters'),
    })
    await waitFor(() => expect(within(foot()).getByText('Saves into Documents')).toBeTruthy())
    expect(screen.queryByRole('textbox', { name: /Invoice No/ })).toBeNull()
    expect((screen.getByRole('textbox', { name: 'Reference' }) as HTMLInputElement).value).toBe('R-1')
    await userEvent.click(saveButton())
    expect(send.mock.calls[0]![0]).toMatchObject({ properties: { reference: 'R-1' } })
    expect((send.mock.calls[0]![0] as { properties: object }).properties).not.toHaveProperty('invoiceno')
  })

  it('follows the Class of the folder it saves into, on a move to a folder of another Class', async () => {
    const { send } = draw({}, {
      'GET /v1/folders/*/form': ({ params }: { params: string[] }) => fieldsPage(listed(), params[0] === String(drafts.id) ? 'Letters' : 'Invoice'),
    })
    await openDocuments()
    await userEvent.type(await screen.findByRole('textbox', { name: /Invoice No/ }), 'INV-7')
    fireEvent.click(await row(/Drafts/))
    await waitFor(() => expect(within(foot()).getByText('Saves into Drafts')).toBeTruthy())
    await waitFor(() => expect(screen.queryByRole('textbox', { name: /Invoice No/ })).toBeNull())
    await userEvent.type(screen.getByRole('textbox', { name: 'Reference' }), 'R-1')
    await userEvent.click(saveButton())
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: drafts.id, name: 'Engagement letter', format: 'odt', properties: { reference: 'R-1' } }]])
  })

  it("keeps what a folder's Class hides for the next folder that shows it, so passing through one loses nothing", async () => {
    const { send } = draw({ docNumber: 12 }, {
      'GET /v1/documents/12/properties': fieldsPage(listed({ invoiceno: 'INV-0042' }), 'Invoice'),
      'GET /v1/folders/*/form': ({ params }: { params: string[] }) => fieldsPage(listed(), params[0] === String(drafts.id) ? 'Letters' : 'Invoice'),
    })
    await waitFor(() => expect(within(foot()).getByText('Saves into Documents')).toBeTruthy())
    fireEvent.doubleClick(await row(/Drafts/))
    await waitFor(() => expect(within(foot()).getByText('Saves into Drafts')).toBeTruthy())
    expect(screen.queryByRole('textbox', { name: /Invoice No/ })).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Up' }))
    await waitFor(() => expect(within(foot()).getByText('Saves into Documents')).toBeTruthy())
    expect((screen.getByRole('textbox', { name: /Invoice No/ }) as HTMLInputElement).value).toBe('INV-0042')
    await userEvent.click(saveButton())
    expect(send.mock.calls[0]![0]).toMatchObject({ folderId: documents.id, properties: { invoiceno: 'INV-0042' } })
  })

  it("drops what was typed into a field that leaves on a Class change, and doesn't wait for a required one that enters", async () => {
    const { send } = draw({}, { 'GET /v1/folders/*/form': fieldsPage(listed(), 'Letters') })
    await openDocuments()
    const choose = (value: string) => userEvent.selectOptions(screen.getByRole('combobox', { name: 'Class' }), value)
    await screen.findByRole('combobox', { name: 'Class' })
    expect(screen.queryByRole('textbox', { name: /Invoice No/ })).toBeNull()
    await choose('Invoice')
    // The folder may pass one down that its form isn't told of
    expect(within(foot()).getByText('Saves into Documents')).toBeTruthy()
    await userEvent.type(screen.getByRole('textbox', { name: /Invoice No/ }), 'INV-7')
    await choose('Letters')
    await choose('Invoice')
    expect((screen.getByRole('textbox', { name: /Invoice No/ }) as HTMLInputElement).value).toBe('')
    await choose('Letters')
    await userEvent.click(saveButton())
    expect(send.mock.calls).toEqual([[{ type: 'save', folderId: documents.id, name: 'Engagement letter', format: 'odt', properties: { docclass: 'Letters' } }]])
  })
})
