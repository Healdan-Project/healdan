// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { ApiError, type adminComponents } from '@healdan/api'
import { formatDateTime } from '@healdan/ui'
import { expectNoAxeViolations } from '../test/axe'
import { problem, searchIndexDocument, searchIndexRoutes, searchIndexUnreadable, type Routes, type SearchIndexRoutesOptions } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { slowAnswer } from '../test/slowAnswer'

type A = adminComponents['schemas']

// axe runs once for each state drawn; the themes' colours are tokens, which test/colours.test.ts checks in both themes.

const NAME = "Text Couldn't Be Read"
const table = () => screen.getByRole('table', { name: NAME })
const row = (docNumber: string) => within(table()).getByRole('rowheader', { name: docNumber }).closest('tr')!
const cells = (docNumber: string) => within(row(docNumber)).getAllByRole('cell').map((cell) => cell.textContent)
const under = (docNumber: string) => row(docNumber).nextElementSibling as HTMLElement
const docNumbers = () => within(table()).queryAllByRole('rowheader').map((header) => header.textContent)

async function open(options: SearchIndexRoutesOptions = {}, over: Routes = {}) {
  const fake = searchIndexRoutes(options)
  const rendered = await renderApp('/search-index?tab=unreadable', { ...fake.routes, ...over })
  await within(await screen.findByRole('table', { name: NAME })).findAllByRole('rowheader')
  return { ...rendered, fake }
}

describe("Text Couldn't Be Read", () => {
  it('lists each document whose text couldn\'t be read, the latest first, with its doc #, title, matter, reason and when, and Try Again alone', async () => {
    const { view } = await open()
    expect(within(table()).getAllByRole('columnheader').map((heading) => heading.textContent)).toEqual(['Doc #', 'Title', 'Matter', 'Reason', 'When', 'Actions'])
    expect(docNumbers()).toEqual(['# 60', '# 10413', '# 10399'])
    expect(cells('# 60').slice(0, 4)).toEqual([
      'Broken Test File.pdf',
      '1001.1',
      "The file isn't a PDF the reader understands: End-of-File, expected line at offset 89",
      formatDateTime('2026-11-19T09:14:00Z'),
    ])
    expect(within(row('# 60')).getAllByRole('button').map((button) => button.getAttribute('aria-label'))).toEqual(['Try Again: # 60 Broken Test File.pdf'])
    expect(screen.getByText(/Its text is partly or wholly missing from the index: search still finds it by its name, doc # and properties/)).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })

  it('draws a reason as text, never markup, and says when none was kept', async () => {
    const hostile = '<img src=x onerror="alert(1)">'
    const { view } = await open({ unreadable: [{ document: searchIndexDocument(), reason: hostile, when: null }, { ...searchIndexUnreadable[1]!, reason: null }] })
    expect(cells('# 10412')[2]).toBe(hostile)
    expect(cells('# 10412')[3]).toBe('')
    expect(cells('# 10413')[2]).toBe('No reason was kept')
    expect(view.container.querySelector('img')).toBeNull()
  })

  it('greys out Try Again for a document with no doc #, saying why', async () => {
    const { view } = await open({ unreadable: [{ document: searchIndexDocument({ docNumber: null }), reason: 'The file needs a password to open.', when: null }] })
    const header = within(table()).getByRole('rowheader', { name: 'No doc #' })
    const button = within(header.closest('tr')!).getByRole('button')
    const why = screen.getByText("This document has no doc #, so it can't be read again from here. Reindex its folder to read it again.")
    expect(button.hasAttribute('disabled')).toBe(true)
    expect(button.getAttribute('aria-describedby')).toBe(why.id)
    await expectNoAxeViolations(view.container)
  })

  it('says so when nothing is there', async () => {
    const fake = searchIndexRoutes({ unreadable: [] })
    await renderApp('/search-index?tab=unreadable', fake.routes)
    expect(await screen.findByText("No indexed document has a file that couldn't be read.")).toBeTruthy()
  })

  it("keeps the rows while a new read fails, saying it couldn't refresh (P4-R15)", async () => {
    let failing = false
    const fake = searchIndexRoutes()
    const list = fake.routes['GET /v1/admin/search-index/unreadable']
    await renderApp('/search-index?tab=unreadable', {
      ...fake.routes,
      'GET /v1/admin/search-index/unreadable': (request: { query?: Record<string, unknown> }) => (failing ? problem(500, 'server-error') : list(request)),
    })
    await within(await screen.findByRole('table', { name: NAME })).findAllByRole('rowheader')
    failing = true
    await act(async () => void window.dispatchEvent(new Event('focus')))
    expect(await screen.findAllByText("Couldn't refresh this, so it shows what was read last.")).not.toHaveLength(0)
    expect(docNumbers()).toEqual(['# 60', '# 10413', '# 10399'])
  })

  it('loads more with Show More, a page at a time', async () => {
    const many: A['IndexFailure'][] = Array.from({ length: 130 }, (_, i) => ({ document: searchIndexDocument({ id: 6000 + i, docNumber: 20000 + i }), reason: 'The file is damaged', when: null }))
    const { api } = await open({ unreadable: many })
    expect(docNumbers()).toHaveLength(100)
    await userEvent.click(screen.getByRole('button', { name: 'Show More' }))
    await waitFor(() => expect(docNumbers()).toHaveLength(130))
    expect(api.callsTo('GET /v1/admin/search-index/unreadable').at(-1)?.query).toEqual({ offset: 100, limit: 100 })
  })
})

describe("Text Couldn't Be Read's Try Again", () => {
  it('by keyboard alone, reads the file now, holding its button, says how it went, and reads the list, the counts and the Dashboard again; the focus goes to the row that comes to its place', async () => {
    const slow = slowAnswer<A['TextRetry']>()
    const fake = searchIndexRoutes()
    const retry = fake.routes['POST /v1/admin/search-index/unreadable/*/retry']
    const { api } = await renderApp('/search-index?tab=unreadable', {
      ...fake.routes,
      'POST /v1/admin/search-index/unreadable/*/retry': (request: { params: string[] }) => slow.answered.then(() => retry(request)),
    })
    await within(await screen.findByRole('table', { name: NAME })).findAllByRole('rowheader')
    const before = { dashboard: api.callsTo('GET /v1/admin/dashboard').length, index: api.callsTo('GET /v1/admin/search-index').length }
    const button = within(row('# 60')).getByRole('button', { name: /^Try Again/ })
    button.focus()
    await userEvent.keyboard('{Enter}')
    expect(api.callsTo('POST /v1/admin/search-index/unreadable/60/retry')).toHaveLength(1)
    expect(button.getAttribute('data-pending')).toBe('true')
    await userEvent.keyboard('{Enter}')
    expect(api.callsTo('POST /v1/admin/search-index/unreadable/60/retry')).toHaveLength(1)
    await act(async () => slow.answer({ outcome: 'read', reason: null }))
    expect(await screen.findByText('Read the text of # 60 Broken Test File.pdf')).toBeTruthy()
    await waitFor(() => expect(docNumbers()).toEqual(['# 10413', '# 10399']))
    expect(await screen.findByRole('tab', { name: "Text Couldn't Be Read (2)" })).toBeTruthy()
    expect(api.callsTo('GET /v1/admin/dashboard').length).toBeGreaterThan(before.dashboard)
    expect(api.callsTo('GET /v1/admin/search-index').length).toBeGreaterThan(before.index)
    await waitFor(() => expect(document.activeElement).toBe(within(table()).getByRole('rowheader', { name: '# 10413' })))
  })

  it("says in the row when the text still couldn't be read, with the new reason, and the row stays", async () => {
    const { view } = await open({ reread: () => ({ outcome: 'unreadable', reason: 'The file is damaged' }) })
    const button = within(row('# 60')).getByRole('button', { name: /^Try Again/ })
    await userEvent.click(button)
    expect(await within(under('# 60')).findByText("Still couldn't be read: The file is damaged")).toBeTruthy()
    expect(await screen.findByText("# 60 Broken Test File.pdf's text still couldn't be read")).toBeTruthy()
    await waitFor(() => expect(cells('# 60')[2]).toBe('The file is damaged'))
    expect(document.activeElement).toBe(button)
    await expectNoAxeViolations(view.container)
  })

  it("says in the row when the index couldn't take it", async () => {
    await open({ reread: () => ({ outcome: 'failed', reason: 'Timed out' }) })
    await userEvent.click(within(row('# 60')).getByRole('button', { name: /^Try Again/ }))
    expect(await within(under('# 60')).findByText("Couldn't be indexed: Timed out")).toBeTruthy()
    expect(await screen.findByText("# 60 Broken Test File.pdf couldn't be indexed")).toBeTruthy()
  })

  it("says a refusal in its row, in the rule's words, reading only the counts and the Dashboard again", async () => {
    const sentence = "This document's text has been read since, or it's no longer indexed."
    const { api } = await open({}, { 'POST /v1/admin/search-index/unreadable/*/retry': problem(409, 'refused', sentence) })
    const reads = { list: api.callsTo('GET /v1/admin/search-index/unreadable').length, index: api.callsTo('GET /v1/admin/search-index').length }
    await userEvent.click(within(row('# 60')).getByRole('button', { name: /^Try Again/ }))
    expect((await within(under('# 60')).findByRole('alert')).textContent).toBe(sentence)
    await waitFor(() => expect(api.callsTo('GET /v1/admin/search-index').length).toBeGreaterThan(reads.index))
    await act(() => new Promise((resolve) => setTimeout(resolve, 50)))
    expect(api.callsTo('GET /v1/admin/search-index/unreadable')).toHaveLength(reads.list)
    expect(docNumbers()).toEqual(['# 60', '# 10413', '# 10399'])
  })

  it("says in its row that the document's storage can't be reached, in the server's sentence", async () => {
    const unreachable = new ApiError(503, 'storage-unreachable', "Client Work's storage can't be reached right now.", {
      status: 503,
      code: 'storage-unreachable',
      detail: "Client Work's storage can't be reached right now.",
    })
    await open({}, { 'POST /v1/admin/search-index/unreadable/*/retry': unreachable })
    await userEvent.click(within(row('# 60')).getByRole('button', { name: /^Try Again/ }))
    expect((await within(under('# 60')).findByRole('alert')).textContent).toBe("Client Work's storage can't be reached right now.")
  })
})
