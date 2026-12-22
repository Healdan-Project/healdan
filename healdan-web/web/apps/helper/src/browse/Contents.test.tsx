// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { QueryClientProvider } from '@tanstack/react-query'
import type { components } from '@healdan/api'
import { createQueryClient, createSignedOut, MessagesProvider, ServicesProvider } from '@healdan/shell'
import { describe, expect, it } from 'vitest'
import { problemLookup } from '../strings'
import { client, documents, drafts, fakeApi, letter, me, page, problem, smokeMatter, type Routes } from '../test/fakeApi'
import { Contents, type ContentsProps } from './Contents'
import { useBrowse, type Shown } from './useBrowse'
import browseCss from './browse.module.css?raw'

type S = components['schemas']

// The two pages' lists: the Save page's, whose documents are greyed, and the Open page's
const SAVE = { documents: 'greyed', columns: ['title', 'docNumber', 'version', 'edited'], newFolder: true } as const
const OPEN = { documents: 'selectable', columns: ['title', 'docNumber', 'version', 'matter', 'edited'], fitted: true, newFolder: false } as const
type Page = Omit<ContentsProps, 'browse'>

function hold(by: S['UserRef'], device: string | null): S['HoldView'] {
  return { kind: 'checkout', by, since: '2026-12-10T09:00:00Z', device: device ? { id: 'mac', name: device, app: 'LibreOffice' } : null, heldOn: device ? { name: device, app: 'LibreOffice' } : null }
}

/** Someone else's check-out, and the person's own on their Mac, both in Documents */
const theirs: S['DocumentView'] = { ...letter, docNumber: 13, reference: '13', name: 'Lease heads.docx', hold: hold({ id: 2, name: 'Jane Smith' }, null) }
const mine: S['DocumentView'] = { ...letter, docNumber: 14, reference: '14', name: 'Rent schedule.xlsx', hold: hold({ id: me.id, name: me.name }, 'Healdan Helper on MacBook') }

const ROUTES: Routes = {
  'GET /v1/folders/111/children': page([drafts, letter, theirs, mine]),
  'GET /v1/documents/recent': page([letter]),
  'GET /v1/me/checkouts': page([mine]),
}

const atDocuments: Shown = { kind: 'folder', id: documents.id, name: 'Documents' }

/** The middle over the browsing, with what is selected written out for the test to read */
function Middle({ start, kind }: { start: Shown; kind: Page }) {
  const browse = useBrowse(start)
  const selected = browse.selected
  return (
    <>
      <Contents browse={browse} {...kind} />
      <output aria-label="Selected">
        {selected ? (selected.kind === 'folder' ? `folder ${selected.folder.id}` : `document ${selected.document.docNumber}${selected.version ? ` v${selected.version}` : ''}`) : 'nothing'}
      </output>
    </>
  )
}

function draw(kind: Page, start: Shown = atDocuments, routes: Routes = {}) {
  render(
    <ServicesProvider api={fakeApi({ ...ROUTES, ...routes })} signedOut={createSignedOut()}>
      <QueryClientProvider client={createQueryClient({ retry: false })}>
        <MessagesProvider lookup={problemLookup}>
          <Middle start={start} kind={kind} />
        </MessagesProvider>
      </QueryClientProvider>
    </ServicesProvider>,
  )
}

const row = async (name: RegExp | string) => within(await screen.findByRole('grid')).findByRole('row', { name })
const selected = () => screen.getByRole('status', { name: 'Selected' }).textContent
const headings = async () => within(await screen.findByRole('grid')).getAllByRole('columnheader').map((one) => one.textContent)

describe("The middle's list", () => {
  it('Enter on a folder row goes into it', async () => {
    draw(OPEN)
    const folder = await row(/Drafts/)
    folder.focus()
    fireEvent.keyDown(folder, { key: 'Enter' })
    expect(await screen.findByRole('heading', { level: 1, name: 'Drafts' })).toBeTruthy()
    expect(await screen.findByText('Nothing here yet.')).toBeTruthy()
  })

  it("selects a document by a click or Space where documents are selectable, as Open's are", async () => {
    draw(OPEN)
    const document = await row(/Letter to Jane Smith/)
    expect(document.getAttribute('aria-disabled')).toBeNull()
    expect(document.getAttribute('aria-selected')).toBe('false')
    fireEvent.click(document)
    expect(selected()).toBe('document 12')
    expect((await row(/Letter to Jane Smith/)).getAttribute('aria-selected')).toBe('true')
    const other = await row(/Lease heads/)
    other.focus()
    fireEvent.keyDown(other, { key: ' ' })
    expect(selected()).toBe('document 13')
    fireEvent.click(await row(/Drafts/))
    expect(selected()).toBe('folder 112')
  })

  it("greys documents where they can't be selected, as Save's are", async () => {
    draw(SAVE)
    const document = await row(/Letter to Jane Smith/)
    expect(document.getAttribute('aria-disabled')).toBe('true')
    expect(document.getAttribute('aria-selected')).toBeNull()
    fireEvent.click(document)
    expect(selected()).toBe('nothing')
  })

  it("draws the Open page's five columns, with each document's matter", async () => {
    draw(OPEN)
    expect(await headings()).toEqual(['Title', 'Doc #', 'Version', 'Matter', 'Edited'])
    expect(within(await row(/Letter to Jane Smith/)).getByText('1.1 – Smoke Matter')).toBeTruthy()
  })

  it("draws the Save page's four columns", async () => {
    draw(SAVE)
    expect(await headings()).toEqual(['Title', 'Doc #', 'Version', 'Edited'])
  })

  it("fits the Open page's columns to the list's width, a cut-short title or matter saying itself in full", async () => {
    draw(OPEN)
    const grid = await screen.findByRole('grid')
    expect(grid.classList.contains('browseFitted')).toBe(true)
    // Title has no width of its own: it takes what the others leave
    expect(within(grid).getAllByRole('columnheader').map((one) => one.getAttribute('class'))).toEqual([null, 'browseColDocNumber browseNumber', 'browseColVersion browseNumber', 'browseColMatter', 'browseColEdited'])
    const letterRow = await row(/Letter to Jane Smith/)
    expect(within(letterRow).getByText('1.1 – Smoke Matter').getAttribute('title')).toBe('1.1 – Smoke Matter')
    expect(within(letterRow).getByText('Letter to Jane Smith.odt').getAttribute('title')).toBe('Letter to Jane Smith.odt')
    // Title takes what the others leave; narrower than the window's 1000 pixels leave, Edited goes, then Matter, so Title
    // keeps its room down to the window's narrowest
    expect(browseCss).toMatch(/\.browseFitted\s*\{[^}]*table-layout:\s*fixed/)
    expect(browseCss).toMatch(/@container[^{]*\{\s*\.browseFitted \.browseColEdited\s*\{[^}]*display:\s*none/)
    expect(browseCss).toMatch(/@container[^{]*\{\s*\.browseFitted \.browseColMatter\s*\{[^}]*display:\s*none/)
  })

  it("leaves the Save page's columns as wide as their words", async () => {
    draw(SAVE)
    const grid = await screen.findByRole('grid')
    expect(grid.classList.contains('browseFitted')).toBe(false)
  })

  it("says who holds a held document, on a line under its title, in the native window's words", async () => {
    for (const kind of [OPEN, SAVE]) {
      draw(kind)
      expect(within(await row(/Lease heads/)).getByText('Checked out to Jane Smith')).toBeTruthy()
      expect(within(await row(/Rent schedule/)).getByText('Checked out to you on MacBook')).toBeTruthy()
      expect(within(await row(/Letter to Jane Smith/)).queryByText(/Checked out/)).toBeNull()
      cleanup()
    }
  })

  it("offers no New Folder where the page has none, as the Open page's", async () => {
    draw(OPEN)
    await row(/Drafts/)
    expect(screen.queryByRole('button', { name: 'New Folder' })).toBeNull()
  })

  it("lists Recent Documents, the Open page's place", async () => {
    draw(OPEN, { kind: 'recent', of: 'documents' })
    expect(await screen.findByRole('heading', { level: 1, name: 'Recent Documents' })).toBeTruthy()
    expect(await row(/Letter to Jane Smith/)).toBeTruthy()
  })

  it("opens a client of Recent Clients at its own matters, under the client's name", async () => {
    // The Clients search, which also finds clients whose names contain the number, isn't asked
    draw(OPEN, { kind: 'recent', of: 'clients' }, { 'GET /v1/search': problem(500, 'internal') })
    fireEvent.doubleClick(await row(/Smoke Client/))
    expect(await screen.findByRole('heading', { level: 1, name: 'Smoke Client' })).toBeTruthy()
    expect(screen.getByText('Client 1')).toBeTruthy()
    const only = await row(/1\.1 – Smoke Matter/)
    // Not the client on each row too, as the heading says it
    expect(within(only).queryByText('Smoke Client')).toBeNull()
    expect(within(await screen.findByRole('grid')).getAllByRole('row')).toHaveLength(2)
    fireEvent.doubleClick(only)
    expect(await screen.findByRole('heading', { level: 1, name: '1.1 – Smoke Matter' })).toBeTruthy()
  })

  it("lists every page of a client's matters", async () => {
    const all = Array.from({ length: 230 }, (_, at) => ({ ...smokeMatter, id: 1000 + at, number: at + 1, display: `1.${at + 1} – Matter ${at + 1}` }))
    draw(OPEN, { kind: 'client', number: 1, name: client.name }, {
      'GET /v1/clients/1/matters': ({ query }: { query?: Record<string, unknown> }) => {
        const [offset, limit] = [Number(query?.offset), Number(query?.limit)]
        return { items: all.slice(offset, offset + limit), offset, limit, total: all.length }
      },
    })
    expect(await row(/1\.230 – Matter 230/)).toBeTruthy()
    expect(within(await screen.findByRole('grid')).getAllByRole('row')).toHaveLength(231)
  })

  it('lists the documents checked out to the person, with who holds each', async () => {
    draw(OPEN, { kind: 'checkedOut' })
    expect(await screen.findByRole('heading', { level: 1, name: 'Checked Out to Me' })).toBeTruthy()
    expect(within(await row(/Rent schedule/)).getByText('Checked out to you on MacBook')).toBeTruthy()
  })

  it('says when nothing is checked out to the person', async () => {
    draw(OPEN, { kind: 'checkedOut' }, { 'GET /v1/me/checkouts': page([]) })
    expect(await screen.findByText('You have nothing checked out.')).toBeTruthy()
  })

  it('shows the document a doc # names, alone and selected, with the version the # names', async () => {
    draw(OPEN, { kind: 'jump', ref: '10377v2' })
    expect(await screen.findByRole('heading', { level: 1, name: 'Document # 10377' })).toBeTruthy()
    expect(within(await screen.findByRole('grid')).getAllByRole('row')).toHaveLength(2)
    expect(await row(/Engagement letter/)).toBeTruthy()
    await waitFor(() => expect(selected()).toBe('document 10377 v2.0'))
  })

  it('selects the document a doc # with no version names, with none', async () => {
    draw(OPEN, { kind: 'jump', ref: '10377' })
    await waitFor(() => expect(selected()).toBe('document 10377'))
  })

  it("says when the server doesn't know a doc #, and selects nothing", async () => {
    draw(OPEN, { kind: 'jump', ref: '99999v2' })
    expect(await screen.findByText('No document # 99999 that you can see.')).toBeTruthy()
    expect(screen.queryByRole('grid')).toBeNull()
    expect(selected()).toBe('nothing')
  })
})
