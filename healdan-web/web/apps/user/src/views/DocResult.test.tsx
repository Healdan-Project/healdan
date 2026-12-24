// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { cleanup, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { detailsRoutes, letter, propertiesOf } from '../test/details'
import { document as documentView, page, problem, versionRow, type Routes } from '../test/fakeApi'
import { COLUMNS, headingNames, keepShown, lastCells, propertyRoutes } from '../test/properties'
import { renderApp } from '../test/renderApp'

function routes(over: Routes = {}): Routes {
  return {
    'GET /v1/lookup': ({ query }: { query?: Record<string, unknown> }) => ({ docNumber: 10388, version: query?.q === '#10388.2' ? '2.1' : '2.1' }),
    ...detailsRoutes(letter),
    ...over,
  }
}

const main = () => screen.getByRole('main')

describe('DocResult', () => {
  it('shows a result list with just that document, selected, with its details open', async () => {
    const { api } = await renderApp('/doc/10388', routes())

    expect(await within(main()).findByRole('heading', { level: 1, name: 'Document # 10388' })).toBeTruthy()
    const grid = await within(main()).findByRole('grid')
    const rows = within(grid).getAllByRole('row').slice(1)
    expect(rows).toHaveLength(1)
    expect(rows[0]!.getAttribute('aria-selected')).toBe('true')
    expect(within(rows[0]!).getByText('Letter from Dunmere Pryce.pdf')).toBeTruthy()

    const panel = await screen.findByRole('region', { name: 'Details' })
    expect(await within(panel).findByRole('heading', { level: 2, name: 'Letter from Dunmere Pryce.pdf' })).toBeTruthy()
    // The # goes to the server as typed, encoded as a query value
    expect(api.callsTo('GET /v1/lookup')[0]!.query).toEqual({ q: '#10388' })
    // No version was named, so the details start on Properties, and none is marked in Versions
    expect(within(panel).getByRole('tab', { name: 'Properties' }).getAttribute('aria-selected')).toBe('true')
    await userEvent.click(await within(panel).findByRole('tab', { name: /^Versions/ }))
    await within(panel).findAllByRole('listitem')
    const versions = within(panel).getByRole('tabpanel', { name: /^Versions/ })
    expect(versions.querySelector('[aria-current]')).toBeNull()
  })

  it("has the Documents search's columns, Matter among them, chosen there and here alike, and no sort", async () => {
    window.localStorage.setItem('healdan.columns.documents', JSON.stringify({ v: 1, shown: ['title', 'docNumber', 'matter', 'client'], widths: {} }))
    await renderApp('/doc/10388', routes())
    const grid = await within(main()).findByRole('grid')
    await within(grid).findByText('Letter from Dunmere Pryce.pdf')
    expect(within(grid).getAllByRole('columnheader').map((h) => h.textContent)).toEqual(['Title', 'Doc #', 'Matter', 'Client'])
    // One document: nothing to order it by
    expect(within(grid).getAllByRole('columnheader').every((h) => h.getAttribute('aria-sort') === null)).toBe(true)
    await userEvent.click(within(main()).getByRole('button', { name: 'Columns' }))
    expect(await screen.findByRole('dialog', { name: 'Columns', description: 'For Documents Search' })).toBeTruthy()
  })

  describe('a custom property column kept for the Documents search', () => {
    const invoice = { ...letter, properties: { amount: 1250.5 } }

    it('draws the value from the one row', async () => {
      keepShown('documents', ['title', 'p.amount'])
      await renderApp('/doc/10388', routes({ ...propertyRoutes, 'GET /v1/documents/10388': invoice }))
      await waitFor(() => expect(headingNames()).toEqual(['Title', 'Amount']))
      expect(lastCells()).toEqual(['1250.5'])
      expect(within(main()).getAllByRole('columnheader').every((one) => one.getAttribute('aria-sort') === null)).toBe(true)
    })

    it('keeps the value after a check-out, whose answer has no properties, until the document is read again', async () => {
      keepShown('documents', ['title', 'p.amount'])
      const held = { ...letter, hold: { kind: 'checkout' as const, by: { id: 5, name: 'Priya Nair' }, since: '2026-11-16T09:00:00Z', device: null, heldOn: null } }
      let asked = 0
      const { queryClient } = await renderApp(
        '/doc/10388',
        // The answer after the check-out never comes, so the row is the check-out's own
        routes({ ...propertyRoutes, 'GET /v1/documents/10388': () => (asked++ === 0 ? invoice : new Promise(() => {})), 'POST /v1/documents/10388/checkout': held }),
      )
      await waitFor(() => expect(headingNames()).toEqual(['Title', 'Amount']))
      // The toolbar's; the details have one too
      await userEvent.click((await within(main()).findAllByRole('button', { name: 'Check Out' }))[0]!)
      await waitFor(() => expect(queryClient.getQueryData(['documents', 10388])).toEqual({ ...held, properties: { amount: 1250.5 } }))
      expect(lastCells()).toEqual(['1250.5'])
    })

    it("is left out when the columns can't be had", async () => {
      keepShown('documents', ['title', 'p.amount', 'docNumber'])
      await renderApp('/doc/10388', routes({ [COLUMNS]: problem(500, 'internal'), 'GET /v1/documents/10388': invoice }))
      await within(await within(main()).findByRole('grid')).findByText('Letter from Dunmere Pryce.pdf')
      expect(headingNames()).toEqual(['Title', 'Doc #'])
    })
  })

  it('starts with the Documents search\'s default columns', async () => {
    await renderApp('/doc/10388', routes())
    const grid = await within(main()).findByRole('grid')
    await within(grid).findByText('Letter from Dunmere Pryce.pdf')
    expect(within(grid).getAllByRole('columnheader').map((h) => h.textContent)).toEqual(['Title', 'Doc #', 'Version', 'Matter', 'Author', 'Edit Date'])
  })

  // Spec 6.3: "#10388.2 selects version 2 in the details", which are in the Versions tab since the owner's dogfooding punch
  // list (2026-11-14): a # that names a version opens it
  it('opens the Versions tab with the version in the address marked', async () => {
    const { api } = await renderApp('/doc/10388.2', routes())

    const panel = await screen.findByRole('region', { name: 'Details' })
    await within(panel).findAllByRole('listitem')
    expect(within(panel).getByRole('tab', { name: /^Versions/ }).getAttribute('aria-selected')).toBe('true')
    const versions = within(panel).getByRole('tabpanel', { name: /^Versions/ })
    const marked = versions.querySelectorAll('[aria-current="true"]')
    expect(marked).toHaveLength(1)
    // The server answers a bare major with its latest snapshot, 2.1 here, not the whole version 2.0: version 2's own row
    expect(marked[0]!.textContent).toMatch(/^Version 2Latest 2\.1/)
    expect(api.callsTo('GET /v1/lookup')[0]!.query).toEqual({ q: '#10388.2' })
  })

  it('takes the other forms of a doc #', async () => {
    const { api } = await renderApp('/doc/10388v2.1', routes())

    await screen.findByRole('region', { name: 'Details' })
    expect(api.callsTo('GET /v1/lookup')[0]!.query).toEqual({ q: '#10388v2.1' })
  })

  it('says "No document # 10388 that you can see." for a document that is not there, and the same for one that is not readable', async () => {
    const gone = problem(404, 'not-found', 'No document #10388')
    await renderApp('/doc/10388', routes({ 'GET /v1/lookup': gone }))
    const first = (await within(main()).findByText('No document # 10388 that you can see.')).textContent

    // The same answer, whatever its words: the app doesn't tell the two apart
    const hidden = problem(404, 'not-found', 'Something else the server might say')
    cleanup()
    await renderApp('/doc/10388', routes({ 'GET /v1/lookup': hidden }))
    const second = (await within(main()).findByText('No document # 10388 that you can see.')).textContent

    expect(second).toBe(first)
    expect(screen.queryByRole('region', { name: 'Details' })).toBeNull()
  })

  it('shows the number as typed, and the same words for a version that is not there', async () => {
    await renderApp('/doc/10388.9', routes({ 'GET /v1/lookup': problem(404, 'not-found', 'Document #10388 has no version 9') }))

    expect(await within(main()).findByText('No document # 10388 that you can see.')).toBeTruthy()
  })

  it('shows the not-found view for something that is not a doc #', async () => {
    await renderApp('/doc/abc', routes({ 'GET /v1/lookup': problem(400, 'bad-request', "'abc' isn't a document number.") }))

    expect(await within(main()).findByText("Not found, or you can't see it.")).toBeTruthy()
  })

  it('shows a try-again for a failure that is not a 404', async () => {
    await renderApp('/doc/10388', routes({ 'GET /v1/lookup': problem(500, 'server-error') }))

    expect(await within(main()).findByText('Something went wrong.')).toBeTruthy()
    expect(within(main()).getByRole('button', { name: 'Try Again' })).toBeTruthy()
  })

  it('has Location, linking to the folder, since a pasted link has no breadcrumb', async () => {
    await renderApp('/doc/10388', routes())
    const panel = await screen.findByRole('region', { name: 'Details' })

    const link = await within(panel).findByRole('link', { name: 'Correspondence' })
    expect(link.getAttribute('href')).toBe('/app/folders/111')
  })

  it('shows the # words when the document goes away after the lookup found it', async () => {
    await renderApp('/doc/10388', routes({ 'GET /v1/documents/10388': problem(404, 'not-found') }))

    expect(await within(main()).findByText('No document # 10388 that you can see.')).toBeTruthy()
  })

  describe('a long timeline', () => {
    // 250 rows, newest first: 250.0 down to 1.0, as the server pages them 200 at a time
    const timeline = Array.from({ length: 250 }, (_, i) => versionRow({ version: `${250 - i}.0`, fileVersion: `${250 - i}.0` }))
    const long = (version: string) =>
      routes({
        'GET /v1/lookup': { docNumber: 10388, version },
        'GET /v1/documents/10388/versions': ({ query }: { query?: Record<string, unknown> }) => {
          const offset = Number(query?.offset ?? 0)
          const limit = Number(query?.limit ?? 50)
          return { ...page(timeline.slice(offset, offset + limit)), offset, limit, total: 250 }
        },
      })

    it('asks for 200 a page and offers the rest', async () => {
      const { api } = await renderApp('/doc/10388', long('250.0'))
      const panel = await screen.findByRole('region', { name: 'Details' })

      // The tab counts them all, not the page
      await userEvent.click(await within(panel).findByRole('tab', { name: 'Versions (250)' }))
      await within(panel).findAllByRole('listitem')
      const versions = within(panel).getByRole('tabpanel', { name: 'Versions (250)' })
      expect(within(versions).getAllByRole('listitem')).toHaveLength(200)
      expect(api.callsTo('GET /v1/documents/10388/versions')[0]!.query).toMatchObject({ limit: 200 })

      await userEvent.click(within(versions).getByRole('button', { name: 'Show More Versions' }))
      await waitFor(() => expect(within(versions).getAllByRole('listitem')).toHaveLength(250))
      expect(within(versions).queryByRole('button', { name: 'Show More Versions' })).toBeNull()
    })

    it('keeps the versions it has when the next page does not come', async () => {
      const failing = routes({
        'GET /v1/lookup': { docNumber: 10388, version: '250.0' },
        'GET /v1/documents/10388/versions': ({ query }: { query?: Record<string, unknown> }) => {
          const offset = Number(query?.offset ?? 0)
          if (offset > 0) return problem(500, 'internal')
          return { ...page(timeline.slice(0, 200)), offset, limit: 200, total: 250 }
        },
      })
      await renderApp('/doc/10388', failing)
      const panel = await screen.findByRole('region', { name: 'Details' })
      await userEvent.click(await within(panel).findByRole('tab', { name: 'Versions (250)' }))
      const versions = within(panel).getByRole('tabpanel', { name: 'Versions (250)' })
      await within(versions).findAllByRole('listitem')

      await userEvent.click(within(versions).getByRole('button', { name: 'Show More Versions' }))
      expect(await within(versions).findByText("The rest of the versions aren't available right now.")).toBeTruthy()
      expect(within(versions).getAllByRole('listitem')).toHaveLength(200)
    })

    it('loads on until the version a # names is shown and marked', async () => {
      await renderApp('/doc/10388.20', long('20.0'))
      const panel = await screen.findByRole('region', { name: 'Details' })

      await waitFor(() => {
        const marked = panel.querySelectorAll('[aria-current="true"]')
        expect(marked).toHaveLength(1)
        expect(marked[0]!.textContent).toContain('Version 20')
      })
    })
  })

  describe('going Back to another document', () => {
    // Two documents, each found by its own #, the first's lookup cached when Back returns to it. The router keys the view by
    // the address (DocRoute), so nothing the details held for one document, a question or a form, stays for the other.
    const other = documentView({ docNumber: 20777, name: 'Lease.docx', version: '3.0', fileVersion: '3.0' })
    // Comments may be changed on both, so a form left open would show on the other
    const editable = page(propertiesOf().map((field) => (field.name === 'comments' ? { ...field, editable: true } : field)))
    const both = () =>
      routes({
        'GET /v1/lookup': ({ query }: { query?: Record<string, unknown> }) => (query?.q === '#20777' ? { docNumber: 20777, version: '3.0' } : { docNumber: 10388, version: '2.1' }),
        ...detailsRoutes(other),
        'GET /v1/documents/10388/properties': editable,
        'GET /v1/documents/20777/properties': editable,
      })
    const details = () => screen.findByRole('region', { name: 'Details' })

    it('never keeps the Restore question open for the next document, so no row is restored on another document', async () => {
      const { api, router } = await renderApp('/doc/20777', both())
      await within(await details()).findByRole('heading', { level: 2, name: 'Lease.docx' })
      await router.navigate({ to: '/doc/$ref', params: { ref: '10388' } })
      const panel = await details()
      await within(panel).findByRole('heading', { level: 2, name: 'Letter from Dunmere Pryce.pdf' })
      await userEvent.click(within(panel).getByRole('tab', { name: /^Versions/ }))
      await userEvent.click(await within(panel).findByRole('button', { name: 'Restore Version 1' }))
      expect(await screen.findByRole('dialog', { name: 'Restore Version 1?' })).toBeTruthy()

      router.history.back()

      await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
      await screen.findByRole('heading', { level: 2, name: 'Lease.docx' })
      expect(api.calls.filter((call) => call.method === 'POST')).toEqual([])
    })

    it('never keeps the Edit Properties form open for the next document', async () => {
      const { router } = await renderApp('/doc/20777', both())
      await within(await details()).findByRole('heading', { level: 2, name: 'Lease.docx' })
      await router.navigate({ to: '/doc/$ref', params: { ref: '10388' } })
      const panel = await details()
      await within(panel).findByRole('heading', { level: 2, name: 'Letter from Dunmere Pryce.pdf' })
      const edit = await within(panel).findByRole('button', { name: 'Edit Properties' })
      await waitFor(() => expect((edit as HTMLButtonElement).disabled).toBe(false))
      await userEvent.click(edit)
      expect(await within(panel).findByRole('textbox', { name: 'Comments' })).toBeTruthy()

      router.history.back()

      await screen.findByRole('heading', { level: 2, name: 'Lease.docx' })
      const back = await details()
      // Its properties, as read, not the form
      expect(await within(back).findByText('Jamie Clarke')).toBeTruthy()
      expect(within(back).queryByRole('textbox', { name: 'Comments' })).toBeNull()
    })
  })

  it('passes axe', async () => {
    await renderApp('/doc/10388.2', routes())
    const panel = await screen.findByRole('region', { name: 'Details' })
    await within(panel).findAllByRole('listitem')
    await waitFor(() => expect(within(main()).getAllByRole('row')).toHaveLength(2))
    await expectNoAxeViolations(document.body)
  })
})
