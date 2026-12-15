// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClientProvider } from '@tanstack/react-query'
import { createQueryClient, createSignedOut, MessagesProvider, ServicesProvider } from '@healdan/shell'
import { describe, expect, it, vi } from 'vitest'
import { expectNoPageAxeViolations } from '../../../../packages/ui/src/test/axe'
import type { OpenRequest, PageMessage } from '../bridge'
import { problemLookup } from '../strings'
import { drafts, engagement, fakeApi, letter, minutes, page, problem, versionRow, type Routes } from '../test/fakeApi'
import { OpenPage } from './OpenPage'

/** The extensions the helper says open for editing: office documents, and no PDF */
const REQUEST: OpenRequest = { fromApp: true, editable: ['.docx', '.xlsx', '.pptx', '.odt'] }

/** Draws the page; `answer` is the helper's request, which by default comes at once */
function draw(request: Partial<OpenRequest> = {}, routes: Routes = {}, answer = Promise.resolve({ ...REQUEST, ...request })) {
  const signedOut = createSignedOut()
  const api = fakeApi(routes, signedOut.mark)
  const send = vi.fn<(message: PageMessage) => void>()
  render(
    <ServicesProvider api={api} signedOut={signedOut}>
      <QueryClientProvider client={createQueryClient({ retry: false })}>
        <MessagesProvider lookup={problemLookup}>
          <OpenPage bridge={{ request: answer, send }} />
        </MessagesProvider>
      </QueryClientProvider>
    </ServicesProvider>,
  )
  return { api, send }
}

const contents = () => screen.findByRole('grid')
const row = async (name: RegExp | string) => within(await contents()).findByRole('row', { name })
const openButton = () => screen.getByRole('button', { name: 'Open' })
const isOff = (button: HTMLElement) => button.getAttribute('disabled') !== null
const readOnly = () => screen.getByRole('checkbox', { name: 'Open Read-Only' }) as HTMLInputElement
/** Open Read-Only greyed, as the page has decided it: still in the Tab order, and described by the line that says why */
const isGreyed = () => readOnly().getAttribute('aria-disabled') === 'true'
const details = () => screen.getByRole('complementary', { name: 'Details' })
const pane = () => screen.getByRole('navigation', { name: 'Navigation' })
const search = () => screen.getByRole('searchbox', { name: 'Search' })
const versionsTab = () => screen.getByRole('tab', { name: /^Versions/ })
const SESSION_END = ['/api/v1/session', { method: 'DELETE', credentials: 'same-origin', keepalive: true, headers: { 'X-Healdan-Client': 'web' } }]

/** Selects a document of Recent Documents, and waits for its details */
async function choose(name: RegExp) {
  fireEvent.click(await row(name))
  await within(details()).findByRole('tab', { name: 'Properties' })
}

describe('Open from Healdan', () => {
  it('opens on Recent Documents with the search on Documents', async () => {
    draw()
    expect(await screen.findByRole('heading', { level: 1, name: 'Recent Documents' })).toBeTruthy()
    expect(await row(/Engagement letter/)).toBeTruthy()
    expect((screen.getByRole('combobox', { name: 'Search In' }) as HTMLSelectElement).value).toBe('documents')
    expect(search().getAttribute('placeholder')).toBe('Search documents, or # and a doc number')

    // The left pane picks places, documents among them: Checked Out to Me above Recent, and Recent's Documents marked
    expect(within(pane()).getByRole('button', { name: /^Checked Out to Me/ })).toBeTruthy()
    expect(within(pane()).getByRole('button', { name: 'Documents' }).getAttribute('aria-current')).toBe('location')
    expect(within(pane()).queryByText('Trash')).toBeNull()

    expect(within(details()).getByText('Choose a document to see its properties and versions.')).toBeTruthy()
    expect(isOff(openButton())).toBe(true)
    expect(readOnly().checked).toBe(false)
  })

  it('Open sends { type: "open", docNumber, version: null, readOnly: false } for the selected document', async () => {
    const fetch = vi.mocked(globalThis.fetch)
    const { send } = draw()
    await choose(/Engagement letter/)
    expect((await row(/Engagement letter/)).getAttribute('aria-selected')).toBe('true')
    // The details: the name, its number, the version that opens and its size, as the Properties page writes them, and its
    // properties
    expect(within(details()).getByRole('heading', { name: 'Engagement letter.docx' })).toBeTruthy()
    expect(within(details()).getByText('#10377 · v2.0 · 47 KB')).toBeTruthy()
    expect(await within(details()).findByText('Memo')).toBeTruthy()
    expect(fetch).not.toHaveBeenCalled()

    await userEvent.click(openButton())
    expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: 10377, version: null, readOnly: false }]])
    expect(fetch.mock.calls).toEqual([SESSION_END])
  })

  // The helper pages' Review Focus 4
  it("Open before the details load sends the row's doc # and no version", async () => {
    const hanging = () => new Promise(() => {})
    for (const routes of [
      // Nothing of the letter's has come
      { 'GET /v1/documents/12': hanging, 'GET /v1/documents/12/versions': hanging },
      // Its versions have, with a 1.0 of its own, older than its file, which the last document's pick named too
      { 'GET /v1/documents/12': hanging, 'GET /v1/documents/12/versions': page([versionRow('1.1'), versionRow('1.0')]) },
    ]) {
      const { send } = draw({}, { ...routes, 'GET /v1/documents/recent': page([engagement, { ...letter, version: '1.1', fileVersion: '1.1' }]) })
      await choose(/Engagement letter/)
      await userEvent.click(versionsTab())
      await userEvent.click(await within(details()).findByRole('button', { name: /^Version 1/ }))
      expect(readOnly().checked).toBe(true)

      fireEvent.click(await row(/Letter to Jane Smith/))
      await waitFor(() => expect(readOnly().checked).toBe(false))
      await userEvent.click(openButton())
      expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: letter.docNumber, version: null, readOnly: false }]])
      cleanup()
    }
  })

  it('#10377 v2 and Enter shows that document selected, with its version picked', async () => {
    const { send } = draw()
    await row(/Engagement letter/)
    await userEvent.type(search(), '#10377 v2{Enter}')
    expect(await screen.findByRole('heading', { level: 1, name: 'Document # 10377' })).toBeTruthy()
    const found = await row(/Engagement letter/)
    expect(within(await contents()).getAllByRole('row')).toHaveLength(2)
    await waitFor(() => expect(found.getAttribute('aria-selected')).toBe('true'))

    // Versions shows it, its row pressed: 2.0, inside version 2, whose newest row (2.1) kept its file
    await waitFor(() => expect(versionsTab().getAttribute('aria-selected')).toBe('true'))
    const picked = await within(details()).findByRole('button', { pressed: true })
    expect(picked.textContent).toMatch(/^Version 2/)
    expect(picked.textContent).not.toContain('Latest')

    // 2.0's file is the document's current one, so it opens for editing, as itself
    expect(readOnly().checked).toBe(false)
    await userEvent.click(openButton())
    expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: 10377, version: null, readOnly: false }]])
  })

  it('a second # for the same document picks the version it names, not the last one', async () => {
    const { send } = draw()
    await row(/Engagement letter/)
    await userEvent.type(search(), '#10377 v1{Enter}')
    expect((await within(details()).findByRole('button', { pressed: true })).textContent).toMatch(/^Version 1/)
    await userEvent.clear(search())
    await userEvent.type(search(), '#10377 v2{Enter}')
    await waitFor(() => expect(within(details()).getByRole('button', { pressed: true }).textContent).toMatch(/^Version 2/))
    expect(within(details()).getByRole('button', { pressed: true }).textContent).not.toContain('Latest')
    await waitFor(() => expect(readOnly().checked).toBe(false))
    await userEvent.click(openButton())
    expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: 10377, version: null, readOnly: false }]])
  })

  it('#10377 v1 and Enter, once its versions have come, opens that older version read-only and says so', async () => {
    const { send } = draw()
    await row(/Engagement letter/)
    await userEvent.type(search(), '#10377 v1{Enter}')
    const picked = await within(details()).findByRole('button', { pressed: true })
    expect(picked.textContent).toMatch(/^Version 1/)
    expect(readOnly().checked).toBe(true)
    expect(isGreyed()).toBe(true)
    expect(within(details()).getByText('Older version: opens read-only')).toBeTruthy()
    // A double-click on the row opens what the Open button would
    fireEvent.doubleClick(await row(/Engagement letter/))
    expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: 10377, version: '1.0', readOnly: true }]])
  })

  it('opens nothing for a # that names a version until its versions have come, and a bare # opens the document as it is', async () => {
    const { send } = draw({}, { 'GET /v1/documents/10377/versions': () => new Promise(() => {}) })
    await row(/Engagement letter/)
    await userEvent.type(search(), '#10377 v1{Enter}')
    const found = await row(/Engagement letter/)
    await waitFor(() => expect(found.getAttribute('aria-selected')).toBe('true'))
    await within(details()).findByRole('heading', { name: 'Engagement letter.docx' })
    expect(isOff(openButton())).toBe(true)
    // The versions haven't come: it isn't known yet that the version isn't there
    expect(within(details()).queryByText(/has no version/)).toBeNull()
    await userEvent.click(openButton())
    fireEvent.doubleClick(found)
    fireEvent.keyDown(found, { key: 'Enter' })
    expect(send).not.toHaveBeenCalled()

    // A # with no version picks none: the document opens as it is
    await userEvent.clear(search())
    await userEvent.type(search(), '#10377{Enter}')
    await waitFor(() => expect(isOff(openButton())).toBe(false))
    await userEvent.click(openButton())
    expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: 10377, version: null, readOnly: false }]])
  })

  it("opens nothing for a # whose version the document doesn't have, or whose versions can't be read, until one is picked", async () => {
    // A version the timeline ends without
    const { send } = draw({}, { 'GET /v1/lookup': { docNumber: 10377, version: '1.5' } })
    await row(/Engagement letter/)
    await userEvent.type(search(), '#10377 v1.5{Enter}')
    expect(await within(details()).findByRole('button', { name: /^Version 1/ })).toBeTruthy()
    expect(within(details()).queryByRole('button', { pressed: true })).toBeNull()
    expect(isOff(openButton())).toBe(true)
    // The header says why Open is off
    expect(within(details()).getByText('This document has no version 1.5.')).toBeTruthy()
    fireEvent.keyDown(await row(/Engagement letter/), { key: 'Enter' })
    expect(send).not.toHaveBeenCalled()
    // Picking one opens that one
    await userEvent.click(within(details()).getByRole('button', { name: /^Version 2.*Latest 2\.1/ }))
    expect(within(details()).queryByText('This document has no version 1.5.')).toBeNull()
    await userEvent.click(openButton())
    expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: 10377, version: null, readOnly: false }]])
    cleanup()

    // Versions that can't be read
    const failed = draw({}, { 'GET /v1/documents/10377/versions': problem(500, 'server-error') })
    await row(/Engagement letter/)
    await userEvent.type(search(), '#10377 v1{Enter}')
    expect(await within(details()).findByText("The versions aren't available right now.")).toBeTruthy()
    expect(isOff(openButton())).toBe(true)
    fireEvent.doubleClick(await row(/Engagement letter/))
    expect(failed.send).not.toHaveBeenCalled()
  })

  it("a # the server doesn't know says so in the middle", async () => {
    draw()
    await row(/Engagement letter/)
    await userEvent.type(search(), '#99999{Enter}')
    expect(await screen.findByText('No document # 99999 that you can see.')).toBeTruthy()
    expect(screen.getByRole('heading', { level: 1, name: 'Document # 99999' })).toBeTruthy()
    expect(screen.queryByRole('grid')).toBeNull()
    expect(within(details()).getByText('Choose a document to see its properties and versions.')).toBeTruthy()
    expect(isOff(openButton())).toBe(true)
  })

  it('with nothing selected the details say "Choose a document to see its properties and versions."; with a folder, "Double-click to open it."', async () => {
    draw()
    await row(/Engagement letter/)
    expect(within(details()).getByText('Choose a document to see its properties and versions.')).toBeTruthy()
    await userEvent.click(within(pane()).getByRole('button', { name: 'Folders' }))
    fireEvent.click(await row(/Documents/))
    expect(await within(details()).findByText('Double-click to open it.')).toBeTruthy()
    expect(isOff(openButton())).toBe(true)
  })

  it('the Versions tab stays chosen while another document is chosen', async () => {
    draw()
    await choose(/Engagement letter/)
    await userEvent.click(versionsTab())
    expect(await within(details()).findByRole('button', { name: /^Version 1/ })).toBeTruthy()
    fireEvent.click(await row(/Letter to Jane Smith/))
    await within(details()).findByRole('heading', { name: 'Letter to Jane Smith.odt' })
    expect(versionsTab().getAttribute('aria-selected')).toBe('true')
    expect(await within(details()).findByRole('button', { name: /^Version 1/ })).toBeTruthy()
  })

  it("the details' star adds the document to My Favorites", async () => {
    let starred = false
    const favorite = { id: 902, type: 'document', name: engagement.name, item: engagement }
    const { api } = draw({}, {
      'POST /v1/me/favorites': () => {
        starred = true
        return favorite
      },
      'GET /v1/me/favorites': () => page(starred ? [favorite] : []),
    })
    await choose(/Engagement letter/)
    // The native window's words, as the middle's folder star says them
    await userEvent.click(await within(details()).findByRole('button', { name: 'Add to Favorites' }))
    expect(await within(details()).findByRole('button', { name: 'Remove from Favorites' })).toBeTruthy()
    expect(api.callsTo('POST /v1/me/favorites').map((call) => call.body)).toEqual([{ docNumber: 10377 }])
  })

  it('a favourite document opens its folder with the document selected, its details shown and its row in view', async () => {
    const scrolled = vi.fn<(this: HTMLElement) => void>(function (this: HTMLElement) {})
    HTMLElement.prototype.scrollIntoView = scrolled
    try {
      const favorite = { id: 902, type: 'document', name: engagement.name, item: engagement }
      draw({}, { 'GET /v1/me/favorites': page([favorite]), 'GET /v1/folders/111/children': page([drafts, letter, engagement]) })
      await screen.findByRole('heading', { level: 1, name: 'Recent Documents' })
      const entry = await within(pane()).findByRole('button', { name: 'Engagement letter.docx' })
      await userEvent.click(entry)
      expect(await screen.findByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
      const chosen = await row(/Engagement letter/)
      await waitFor(() => expect(chosen.getAttribute('aria-selected')).toBe('true'))
      expect(await within(details()).findByRole('heading', { name: 'Engagement letter.docx' })).toBeTruthy()
      expect(scrolled.mock.contexts).toContain(chosen)
      // The focus stays in the pane, where the person chose
      expect(document.activeElement).toBe(entry)

      // With the folder shown and another document chosen, the favourite chooses its document, not nothing
      fireEvent.click(await row(/Letter to Jane Smith/))
      await within(details()).findByRole('heading', { name: 'Letter to Jane Smith.odt' })
      await userEvent.click(entry)
      await waitFor(() => expect(chosen.getAttribute('aria-selected')).toBe('true'))
      expect(await within(details()).findByRole('heading', { name: 'Engagement letter.docx' })).toBeTruthy()

      // And with it chosen already, it stays chosen
      await userEvent.click(entry)
      expect(chosen.getAttribute('aria-selected')).toBe('true')
      expect(within(details()).getByRole('heading', { name: 'Engagement letter.docx' })).toBeTruthy()
    } finally {
      delete (HTMLElement.prototype as Partial<HTMLElement>).scrollIntoView
    }
  })

  it("a favourite document its folder's list hasn't selects nothing there, not the document chosen before", async () => {
    // The favourites still name Documents, but the cached list is from before the letter came
    const favorite = { id: 902, type: 'document', name: engagement.name, item: engagement }
    draw({}, { 'GET /v1/me/favorites': page([favorite]), 'GET /v1/folders/111/children': page([drafts, letter]) })
    await screen.findByRole('heading', { level: 1, name: 'Recent Documents' })
    const entry = await within(pane()).findByRole('button', { name: 'Engagement letter.docx' })
    await userEvent.click(entry)
    await screen.findByRole('heading', { level: 1, name: 'Documents' })
    const other = await row(/Letter to Jane Smith/)
    fireEvent.click(other)
    await within(details()).findByRole('heading', { name: 'Letter to Jane Smith.odt' })
    await userEvent.click(entry)
    await waitFor(() => expect(other.getAttribute('aria-selected')).not.toBe('true'))
    expect(within(details()).queryByRole('heading', { name: 'Letter to Jane Smith.odt' })).toBeNull()
  })

  it('Open has no New Folder', async () => {
    draw()
    await row(/Engagement letter/)
    await userEvent.click(within(pane()).getByRole('button', { name: 'Folders' }))
    fireEvent.doubleClick(await row(/Documents/))
    await screen.findByRole('heading', { level: 1, name: 'Documents' })
    await row(/Drafts/)
    expect(screen.queryByRole('button', { name: 'New Folder' })).toBeNull()
  })

  it('Open Read-Only is ticked and greyed for a document the person may not edit, and says why', async () => {
    const locked = { ...engagement, canEdit: false }
    const { send } = draw({}, { 'GET /v1/documents/recent': page([locked, letter]), 'GET /v1/documents/10377': locked })
    // Otherwise the box is the person's, and stays as they left it from one document to the next
    await choose(/Letter to Jane Smith/)
    expect(isGreyed()).toBe(false)
    await userEvent.click(readOnly())
    expect(readOnly().checked).toBe(true)

    await choose(/Engagement letter/)
    await waitFor(() => expect(isGreyed()).toBe(true))
    expect(readOnly().checked).toBe(true)
    expect(within(details()).getByText("Opens read-only: you can't edit this document")).toBeTruthy()

    await choose(/Letter to Jane Smith/)
    await waitFor(() => expect(isGreyed()).toBe(false))
    expect(readOnly().checked).toBe(true)
    await userEvent.click(readOnly())
    expect(within(details()).queryByText("Opens read-only: you can't edit this document")).toBeNull()

    await choose(/Engagement letter/)
    await waitFor(() => expect(readOnly().checked).toBe(true))
    await userEvent.click(openButton())
    expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: 10377, version: null, readOnly: true }]])
  })

  it('greys Open Read-Only without taking it out of the Tab order, and gives it the line that says why as its description', async () => {
    const locked = { ...engagement, canEdit: false }
    draw({}, { 'GET /v1/documents/recent': page([locked, minutes, letter]), 'GET /v1/documents/10377': locked })
    const why = (text: string) => within(details()).getByText(text).id
    await choose(/Engagement letter/)
    await waitFor(() => expect(isGreyed()).toBe(true))
    expect(readOnly().disabled).toBe(false)
    expect(readOnly().tabIndex).toBe(0)
    expect(readOnly().getAttribute('aria-describedby')).toBe(why("Opens read-only: you can't edit this document"))
    // It stays as the page decided
    await userEvent.click(readOnly())
    expect(readOnly().checked).toBe(true)

    // A PDF's note under the thumbnail, for a file the Mac's default app opens
    await choose(/Board minutes/)
    await waitFor(() => expect(readOnly().getAttribute('aria-describedby')).toBe(why("PDFs open read-only in the computer's default app. Turn on Healdan support in CoffeePDF to edit them there.")))

    // The person's own box has no such line
    await choose(/Letter to Jane Smith/)
    await waitFor(() => expect(isGreyed()).toBe(false))
    expect(readOnly().getAttribute('aria-describedby')).toBeNull()
  })

  it("doesn't describe Open Read-Only by a line that says something else, a version the document hasn't", async () => {
    const locked = { ...engagement, canEdit: false }
    draw({}, { 'GET /v1/documents/recent': page([locked, letter]), 'GET /v1/documents/10377': locked, 'GET /v1/lookup': { docNumber: 10377, version: '1.5' } })
    await row(/Engagement letter/)
    await userEvent.type(search(), '#10377 v1.5{Enter}')
    const line = await within(details()).findByText('This document has no version 1.5.')
    await waitFor(() => expect(isGreyed()).toBe(true))
    expect(line.id).not.toBe(readOnly().getAttribute('aria-describedby'))
  })

  it('the arrow keys choose the document they move to, so Enter and Open act on the one the details show', async () => {
    for (const act of [() => userEvent.keyboard('{Enter}'), () => userEvent.click(openButton())]) {
      const { send } = draw()
      await choose(/Engagement letter/)
      ;(await row(/Engagement letter/)).focus()
      await userEvent.keyboard('{ArrowDown}{ArrowDown}')
      const chosen = await row(/Letter to Jane Smith/)
      expect(document.activeElement).toBe(chosen)
      expect(chosen.getAttribute('aria-selected')).toBe('true')
      expect(await within(details()).findByRole('heading', { name: 'Letter to Jane Smith.odt' })).toBeTruthy()
      await act()
      expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: letter.docNumber, version: null, readOnly: false }]])
      cleanup()
    }
  })

  it('picking an older version ticks and greys Open Read-Only, says so, and sends that version', async () => {
    const { send } = draw()
    await choose(/Engagement letter/)
    await userEvent.click(versionsTab())
    await userEvent.click(await within(details()).findByRole('button', { name: /^Version 1/ }))
    expect(readOnly().checked).toBe(true)
    expect(isGreyed()).toBe(true)
    expect(within(details()).getByText('Older version: opens read-only')).toBeTruthy()
    expect(within(details()).getByText('#10377 · v1.0 · 47 KB')).toBeTruthy()

    // The newest row holds the current file, though its number is newer (Review Focus 2)
    await userEvent.click(within(details()).getByRole('button', { name: /^Version 2.*Latest 2\.1/ }))
    expect(readOnly().checked).toBe(false)
    expect(within(details()).queryByText('Older version: opens read-only')).toBeNull()

    await userEvent.click(within(details()).getByRole('button', { name: /^Version 1/ }))
    await userEvent.click(openButton())
    expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: 10377, version: '1.0', readOnly: true }]])
  })

  it("a PDF opens read-only in the computer's default app unless the helper can edit PDFs, and says so", async () => {
    const note = "PDFs open read-only in the computer's default app. Turn on Healdan support in CoffeePDF to edit them there."
    draw()
    await choose(/Board minutes/)
    expect(within(details()).getByText(note)).toBeTruthy()
    expect(readOnly().checked).toBe(true)
    expect(isGreyed()).toBe(true)
    cleanup()

    draw({ editable: [...REQUEST.editable, '.pdf'] })
    await choose(/Board minutes/)
    expect(within(details()).queryByText(note)).toBeNull()
    expect(isGreyed()).toBe(false)
  })

  it('says a document that is no office document opens read-only', async () => {
    const picture = { ...minutes, docNumber: 10361, reference: '10361', name: 'Site plan.png', kind: 'picture' as const }
    draw({}, { 'GET /v1/documents/recent': page([picture]), 'GET /v1/documents/10361': picture })
    await choose(/Site plan/)
    expect(within(details()).getByText('Only office documents can be edited from here: this one opens read-only.')).toBeTruthy()
    expect(readOnly().checked).toBe(true)
  })

  it("Open is off for a document that can't be opened, which says so", async () => {
    const shut = { ...engagement, canOpen: false }
    const { send } = draw({}, { 'GET /v1/documents/recent': page([shut]), 'GET /v1/documents/10377': shut })
    await choose(/Engagement letter/)
    expect(within(details()).getByText("You can't open this document here")).toBeTruthy()
    expect(isOff(openButton())).toBe(true)
    const document = await row(/Engagement letter/)
    fireEvent.doubleClick(document)
    fireEvent.keyDown(document, { key: 'Enter' })
    expect(send).not.toHaveBeenCalled()
  })

  it("keeps Open off for a document the server no longer gives, and says it can't be found", async () => {
    const { send } = draw({}, { 'GET /v1/documents/10377': problem(404, 'not-found') })
    const gone = await row(/Engagement letter/)
    fireEvent.click(gone)
    expect(await within(details()).findByText("Not found, or you can't see it.")).toBeTruthy()
    expect(isOff(openButton())).toBe(true)
    fireEvent.doubleClick(gone)
    fireEvent.keyDown(gone, { key: 'Enter' })
    expect(send).not.toHaveBeenCalled()
  })

  it('goes into a folder once for an Enter held down on its row', async () => {
    draw()
    await row(/Engagement letter/)
    await userEvent.click(within(pane()).getByRole('button', { name: 'Folders' }))
    fireEvent.keyDown(await row(/Documents/), { key: 'Enter' })
    await screen.findByRole('heading', { level: 1, name: 'Documents' })
    fireEvent.keyDown(await row(/Drafts/), { key: 'Enter', repeat: true })
    expect(screen.getByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
  })

  it('opens a document on a double-click or Enter on its row, once for an Enter held down', async () => {
    for (const press of [(one: HTMLElement) => fireEvent.doubleClick(one), (one: HTMLElement) => {
      fireEvent.keyDown(one, { key: 'Enter' })
      fireEvent.keyDown(one, { key: 'Enter', repeat: true })
    }]) {
      const { send } = draw()
      await choose(/Engagement letter/)
      press(await row(/Engagement letter/))
      expect(send.mock.calls).toEqual([[{ type: 'open', docNumber: 10377, version: null, readOnly: false }]])
      cleanup()
    }
  })

  it('Open from Local Computer… shows only with fromApp, and sends local', async () => {
    draw({ fromApp: false })
    await row(/Engagement letter/)
    expect(screen.queryByRole('button', { name: 'Open from Local Computer…' })).toBeNull()
    cleanup()

    const { send } = draw({ fromApp: true })
    await row(/Engagement letter/)
    await userEvent.click(screen.getByRole('button', { name: 'Open from Local Computer…' }))
    expect(send.mock.calls).toEqual([[{ type: 'local' }]])
  })

  it('Esc sends cancel', async () => {
    const fetch = vi.mocked(globalThis.fetch)
    for (const press of [() => userEvent.keyboard('{Escape}'), () => userEvent.click(screen.getByRole('button', { name: 'Cancel' }))]) {
      fetch.mockClear()
      const { send } = draw()
      await row(/Engagement letter/)
      await press()
      expect(send.mock.calls).toEqual([[{ type: 'cancel' }]])
      expect(fetch.mock.calls).toEqual([SESSION_END])
      cleanup()
    }

    // While the page waits for the helper's request too
    const { send } = draw({}, {}, new Promise<OpenRequest>(() => {}))
    expect(screen.getByText('Loading…')).toBeTruthy()
    await userEvent.keyboard('{Escape}')
    expect(send.mock.calls).toEqual([[{ type: 'cancel' }]])
  })

  it('empties the search box on Esc, and stays open', async () => {
    const { send } = draw()
    await row(/Engagement letter/)
    await userEvent.type(search(), '#10377')
    await userEvent.keyboard('{Escape}')
    expect((search() as HTMLInputElement).value).toBe('')
    expect(send).not.toHaveBeenCalled()
  })

  it('the held document\'s line says "Checked out to <name>" for someone else\'s', async () => {
    draw()
    const held = await row(/Lease heads/)
    expect(within(held).getByText('Checked out to Jane Smith')).toBeTruthy()
    // Selectable, as every document here is, though it opens read-only when the time comes
    fireEvent.click(held)
    expect(held.getAttribute('aria-selected')).toBe('true')
  })

  it('has no accessibility violations', async () => {
    draw()
    await choose(/Engagement letter/)
    await within(details()).findByText('Memo')
    await expectNoPageAxeViolations(document, 'Healdan Helper')
  })
})
