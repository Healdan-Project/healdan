// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, createEvent, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { components } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { EVERY_COLUMN, FIRST_SORTS } from '../test/columns'
import { comeBack } from '../test/comeBack'
import { children, document, favorite, folder, page, problem, zone, type Routes } from '../test/fakeApi'
import { bringObservedIntoView } from '../test/intersection'
import { setListSize } from '../test/listSize'
import { arrows, COLUMNS, headingNames, keepShown, lastCells, propertyRoutes, sortBy } from '../test/properties'
import { renderApp } from '../test/renderApp'
import { tooltipOf } from '../test/tooltip'
import actionsCss from '../actions/actions.module.css?raw'

type S = components['schemas']

const store: S['FolderRef'] = { id: 2, name: 'Smoke', kind: 'store' }
const workspace: S['FolderRef'] = { id: 110, name: '1001.1 – Charter Dispute', kind: 'matter' }

const correspondence = folder({
  id: 7,
  name: 'Correspondence',
  path: [store, workspace, { id: 7, name: 'Correspondence', kind: 'folder' }],
})

const drafts = folder({ id: 8, name: 'Drafts', path: [...correspondence.path, { id: 8, name: 'Drafts', kind: 'folder' }] })

function letters(count: number): S['DocumentView'][] {
  return Array.from({ length: count }, (_, i) =>
    document({ docNumber: 10400 + i, name: `Letter ${String(i + 1).padStart(3, '0')}.docx`, folder: { id: 7, name: 'Correspondence', kind: 'folder' } }),
  )
}

const seven = [
  document({ docNumber: 10388, name: 'Letter from Dunmere Pryce.pdf', fileVersion: '1.0', version: '1.0' }),
  document({
    docNumber: 10431,
    name: 'Letter to Dunmere Pryce.docx',
    fileVersion: '3.0',
    version: '3.1',
    author: { username: 'pnair', displayName: 'Priya Nair' },
    lastModified: '2026-10-03T09:42:00Z',
  }),
  ...letters(5),
]

function routes(over: Routes = {}): Routes {
  return {
    'GET /v1/folders/7': correspondence,
    'GET /v1/folders/7/children': children([drafts, ...seven]),
    ...over,
  }
}

const main = () => screen.getByRole('main')
const list = () => within(main()).getByRole('grid')
const dataRows = () => within(list()).getAllByRole('row').slice(1)
// The list shows once the folder has answered
const findRow = async (name: RegExp) => within(await within(main()).findByRole('grid')).findByRole('row', { name })
const header = (name: string) => within(list()).getByRole('columnheader', { name: new RegExp(`^${name}`) })
/** The headings of a grid, as found before a popover hid the page around it */
const headerNames = (grid = list()) => within(grid).getAllByRole('columnheader', { hidden: true }).map((h) => h.textContent)

/** Opens a heading's menu by a right-click on it */
async function headingMenu(name: string) {
  expect(fireEvent.contextMenu(header(name))).toBe(false)
  return screen.findByRole('menu', { name: `${name} Column` })
}

describe('FolderView', () => {
  it('shows the breadcrumb, the name with its star, the count, and the list with subfolders first', async () => {
    const { api } = await renderApp('/folders/7', routes())

    const crumbs = await within(main()).findByRole('navigation', { name: 'Breadcrumb' })
    expect(within(crumbs).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Saltmarsh Shipping Ltd',
      '1001.1 – Charter Dispute',
      'Correspondence',
    ])
    expect(within(crumbs).getByRole('link', { name: '1001.1 – Charter Dispute' }).getAttribute('href')).toBe('/app/folders/110')
    expect(within(crumbs).getByText('Correspondence').getAttribute('aria-current')).toBe('page')

    expect(within(main()).getByRole('heading', { level: 1, name: 'Correspondence' })).toBeTruthy()
    expect(await within(main()).findByRole('button', { name: 'Add to Favorites' })).toBeTruthy()
    expect(await within(main()).findByText('7 documents')).toBeTruthy()

    await findRow(/Drafts/)
    expect(within(list()).getAllByRole('columnheader').map((h) => h.textContent)).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date'])
    const rows = dataRows()
    expect(rows).toHaveLength(8)
    expect(within(rows[0]!).getByRole('rowheader').textContent).toBe('Drafts')
    expect(rows[0]!.querySelector('.tabler-icon-folder')!.getAttribute('data-kind')).toBe('folder')
    const cells = within(rows[2]!).getAllByRole('gridcell').map((c) => c.textContent)
    expect(within(rows[2]!).getByRole('rowheader').textContent).toBe('Letter to Dunmere Pryce.docx')
    expect(rows[2]!.querySelector('.tabler-icon-file-type-docx')!.getAttribute('data-kind')).toBe('wordProcessing')
    // Doc #, the file's version in Healdan's numbering, the Author's name and the edit date
    expect(cells).toEqual(['10431', '3', 'Priya Nair', 'Oct 3, 2026'])

    expect(api.callsTo('GET /v1/folders/7/children')).toEqual([
      { method: 'GET', path: '/v1/folders/7/children', query: { zone, offset: 0, limit: 100 } },
    ])
  })

  it('sorts by a header, asking the server, and reverses on a second click', async () => {
    const { api, router } = await renderApp('/folders/7', routes())
    await findRow(/Drafts/)
    // The server's own order is by title
    expect(within(list()).getByRole('columnheader', { name: /Title/ }).getAttribute('aria-sort')).toBe('ascending')

    fireEvent.click(within(list()).getByRole('columnheader', { name: /Doc #/ }))
    await waitFor(() => expect(router.history.location.search).toBe('?sort=docNumber&order=asc'))
    await waitFor(() =>
      expect(api.callsTo('GET /v1/folders/7/children').at(-1)?.query).toEqual({ sort: 'docNumber', order: 'asc', zone, offset: 0, limit: 100 }),
    )
    await waitFor(() => expect(within(list()).getByRole('columnheader', { name: /Doc #/ }).getAttribute('aria-sort')).toBe('ascending'))

    fireEvent.click(within(list()).getByRole('columnheader', { name: /Doc #/ }))
    await waitFor(() =>
      expect(api.callsTo('GET /v1/folders/7/children').at(-1)?.query).toEqual({ sort: 'docNumber', order: 'desc', zone, offset: 0, limit: 100 }),
    )
    expect(router.history.location.search).toBe('?sort=docNumber&order=desc')
  })

  it('sorts by Edit Date newest first at its first click, asking the server, then oldest first', async () => {
    const { api, router } = await renderApp('/folders/7', routes())
    await findRow(/Drafts/)
    fireEvent.click(header('Edit Date'))
    await waitFor(() => expect(router.history.location.search).toBe('?sort=edited&order=desc'))
    await waitFor(() =>
      expect(api.callsTo('GET /v1/folders/7/children').at(-1)?.query).toEqual({ sort: 'edited', order: 'desc', zone, offset: 0, limit: 100 }),
    )
    await waitFor(() => expect(header('Edit Date').getAttribute('aria-sort')).toBe('descending'))

    fireEvent.click(header('Edit Date'))
    await waitFor(() => expect(router.history.location.search).toBe('?sort=edited&order=asc'))
    await waitFor(() =>
      expect(api.callsTo('GET /v1/folders/7/children').at(-1)?.query).toEqual({ sort: 'edited', order: 'asc', zone, offset: 0, limit: 100 }),
    )
  })

  it('keeps the rows, without a count, while a new order loads, marking the list busy', async () => {
    let release = () => {}
    await renderApp(
      '/folders/7',
      routes({
        'GET /v1/folders/7/children': ({ query }: { query?: Record<string, unknown> }) => {
          const answer = children([drafts, ...[...seven].reverse()])
          return query?.sort ? new Promise((resolve) => (release = () => resolve(answer))) : children([drafts, ...seven])
        },
      }),
    )
    await findRow(/Drafts/)
    fireEvent.click(within(list()).getByRole('columnheader', { name: /Doc #/ }))
    await waitFor(() => expect(list().closest('[aria-busy="true"]')).toBeTruthy())
    expect(within(list()).getByRole('row', { name: /Letter from Dunmere Pryce/ })).toBeTruthy()
    // The count isn't shown, or announced, for rows that are about to change
    expect(within(main()).queryByText('7 documents')).toBeNull()
    act(() => release())
    await waitFor(() => expect(list().closest('[aria-busy="true"]')).toBeNull())
    expect(await within(main()).findByText('7 documents')).toBeTruthy()
  })

  it('hiding Author from its heading menu keeps the layout for every folder', async () => {
    const reply = document({ docNumber: 10500, name: 'Draft Reply.docx', folder: { id: 8, name: 'Drafts', kind: 'folder' } })
    const { router } = await renderApp('/folders/7', routes({ 'GET /v1/folders/8': drafts, 'GET /v1/folders/8/children': children([reply]) }))
    await findRow(/Drafts/)
    await userEvent.click(within(await headingMenu('Author')).getByRole('menuitem', { name: 'Hide Author' }))
    await waitFor(() => expect(headerNames()).toEqual(['Title', 'Doc #', 'Version', 'Edit Date']))
    // Kept for a folder's list, and for nothing else
    expect(JSON.parse(window.localStorage.getItem('healdan.columns.folder')!).shown).toEqual(['title', 'docNumber', 'version', 'edited'])
    expect(window.localStorage.getItem('healdan.columns.beside')).toBeNull()

    await router.navigate({ to: '/folders/$id', params: { id: '8' } })
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Drafts' })).toBeTruthy()
    await findRow(/Draft Reply/)
    expect(headerNames()).toEqual(['Title', 'Doc #', 'Version', 'Edit Date'])
  })

  it('moves a column by a drag of its heading, kept for every folder, and the folder\'s drop zone files nothing and says nothing', async () => {
    const { api } = await renderApp('/folders/7', routes())
    await findRow(/Drafts/)
    // What a browser's DataTransfer does in a drag, which jsdom lacks: one is carried from the dragstart to the dragend
    const carried = new Map<string, string>()
    const dataTransfer = {
      get types() {
        return [...carried.keys()]
      },
      setData: (type: string, value: string) => void carried.set(type, value),
      getData: (type: string) => carried.get(type) ?? '',
      effectAllowed: 'uninitialized',
      dropEffect: 'none',
    }
    // A drag event with the pointer at clientX: jsdom has no DragEvent, so the place is set on the event. False when it was
    // cancelled, as by whatever took the drop
    const drag = (type: 'dragStart' | 'dragEnter' | 'dragOver' | 'drop' | 'dragEnd', target: Element, clientX = 0) => {
      const event = createEvent[type](target, { dataTransfer })
      Object.defineProperty(event, 'clientX', { value: clientX })
      return fireEvent(target, event)
    }
    // jsdom lays nothing out: the headings are given their boxes, Title 0 to 220, then 100 pixels each
    let left = 0
    for (const [name, width] of [['Title', 220], ['Doc #', 100], ['Version', 100], ['Author', 100], ['Edit Date', 100]] as const) {
      const box = new DOMRect(left, 0, width, 34)
      header(name).getBoundingClientRect = () => box
      left += width
    }

    // Author, dropped before Doc #'s midpoint (270), goes before Doc #
    drag('dragStart', header('Author'))
    drag('dragEnter', header('Doc #'), 240)
    expect(drag('dragOver', header('Doc #'), 240)).toBe(false)
    expect(drag('drop', header('Doc #'), 240)).toBe(false)
    drag('dragEnd', header('Author'))
    await waitFor(() => expect(headerNames()).toEqual(['Title', 'Author', 'Doc #', 'Version', 'Edit Date']))
    expect(JSON.parse(window.localStorage.getItem('healdan.columns.folder')!).shown).toEqual(['title', 'author', 'docNumber', 'version', 'edited'])
    // The folder's own drop zone, round the list, never heard of it: nothing filed, no form, no notice
    expect(globalThis.document.querySelector('[data-dropping]')).toBeNull()
    expect(api.callsTo('POST /v1/documents')).toHaveLength(0)
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(screen.queryByRole('region', { name: 'Notifications' })).toBeNull()
    expect(screen.queryByText(/Drag the email to Finder/)).toBeNull()
  })

  it('Choose Columns… shows Client', async () => {
    await renderApp('/folders/7', routes())
    await findRow(/Drafts/)
    const grid = list()
    await userEvent.click(within(await headingMenu('Doc #')).getByRole('menuitem', { name: 'Choose Columns…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Columns', description: 'For Folders' })
    // Every document column a folder's list doesn't show at first, and none of Recent's or Checked Out to Me's
    for (const name of ['Matter', 'Client', 'Location', 'Date Filed', 'Size', 'File Type']) expect(within(dialog).getByRole('checkbox', { name })).toBeTruthy()
    for (const name of ['Last Used', 'Computer', 'Checked Out']) expect(within(dialog).queryByRole('checkbox', { name })).toBeNull()

    await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Client' }))
    await waitFor(() => expect(headerNames(grid)).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date', 'Client']))
    // A document's client, and the subfolder's, which is the client of the matter it's in
    const rows = within(grid).getAllByRole('row', { hidden: true }).slice(1)
    expect(within(rows[0]!).getAllByRole('gridcell', { hidden: true }).at(-1)!.textContent).toBe('Saltmarsh Shipping Ltd')
    expect(within(rows[2]!).getAllByRole('gridcell', { hidden: true }).at(-1)!.textContent).toBe('Saltmarsh Shipping Ltd')
    expect(JSON.parse(window.localStorage.getItem('healdan.columns.folder')!).shown).toEqual(['title', 'docNumber', 'version', 'author', 'edited', 'client'])
  })

  describe("a folder's Class", () => {
    /** Opens the Columns panel, which must have the line under its title */
    async function panelSays(line: string) {
      await userEvent.click(within(main()).getByRole('button', { name: 'Columns' }))
      expect(await screen.findByRole('dialog', { name: 'Columns', description: line })).toBeTruthy()
    }

    it("with a layout of its own starts with that Class's columns, kept apart from every other folder's", async () => {
      const email = { ...correspondence, listColumns: { docClass: 'Email', columns: ['title', 'from', 'to', 'sent', 'docNumber'] as S['ListColumn'][] } }
      await renderApp('/folders/7', routes({ 'GET /v1/folders/7': email }))
      await findRow(/Drafts/)
      expect(headerNames()).toEqual(['Title', 'From', 'To', 'Sent', 'Doc #'])
      await panelSays('For Folders of Class Email')
      await userEvent.keyboard('{Escape}')
      await userEvent.click(within(await headingMenu('To')).getByRole('menuitem', { name: 'Hide To' }))
      await waitFor(() => expect(headerNames()).toEqual(['Title', 'From', 'Sent', 'Doc #']))
      expect(JSON.parse(window.localStorage.getItem('healdan.columns.folder.class.Email')!).shown).toEqual(['title', 'from', 'sent', 'docNumber'])
      expect(window.localStorage.getItem('healdan.columns.folder')).toBeNull()
    })

    it('without one draws the standard columns', async () => {
      const plain = { ...correspondence, listColumns: { docClass: 'Document', columns: null } }
      await renderApp('/folders/7', routes({ 'GET /v1/folders/7': plain }))
      await findRow(/Drafts/)
      expect(headerNames()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date'])
      await panelSays('For Folders')
    })

    it('an answer with no listColumns draws the standard columns', async () => {
      expect(correspondence).not.toHaveProperty('listColumns')
      await renderApp('/folders/7', routes())
      await findRow(/Drafts/)
      expect(headerNames()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date'])
      await panelSays('For Folders')
    })
  })

  describe('every document column sorts on a folder, asking the server', () => {
    /** Renders the folder with every document column shown */
    async function everyColumn() {
      window.localStorage.setItem('healdan.columns.folder', JSON.stringify({ v: 1, shown: EVERY_COLUMN, widths: {} }))
      const rendered = await renderApp('/folders/7', routes())
      await findRow(/Drafts/)
      return rendered
    }

    it('with an arrow on the one the list is in, and room for one on the others', async () => {
      await everyColumn()
      expect(headerNames()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date', 'Matter', 'Client', 'Location', 'Date Filed', 'Size', 'File Type', 'Class', 'Subclass', 'Typist', 'From', 'To', 'Sent'])
      expect(within(list()).getAllByRole('columnheader').map((one) => one.getAttribute('aria-sort'))).toEqual(['ascending', ...Array(16).fill('none')])
    })

    // One click each, so that no test waits out many: Date Filed and Sent newest first, the others A to Z
    it.each(FIRST_SORTS)('%s, first by %s %s', async (name, sort, order) => {
      const { api, router } = await everyColumn()
      fireEvent.click(header(name))
      await waitFor(() => expect(router.history.location.search).toBe(`?sort=${sort}&order=${order}`))
      await waitFor(() => expect(api.callsTo('GET /v1/folders/7/children').at(-1)?.query).toEqual({ sort, order, zone, offset: 0, limit: 100 }))
      await waitFor(() => expect(header(name).getAttribute('aria-sort')).toBe(order === 'asc' ? 'ascending' : 'descending'))
    })

    it("and a heading's menu sorts it", async () => {
      const { api, router } = await everyColumn()
      const menu = await headingMenu('Matter')
      await userEvent.click(within(menu).getByRole('menuitemradio', { name: 'Sort Descending' }))
      await waitFor(() => expect(router.history.location.search).toBe('?sort=matter&order=desc'))
      await waitFor(() => expect(api.callsTo('GET /v1/folders/7/children').at(-1)?.query).toEqual({ sort: 'matter', order: 'desc', zone, offset: 0, limit: 100 }))
    })
  })

  describe("the folder's properties", () => {
    const invoices = {
      ...correspondence,
      propertyColumns: [
        { id: 'p.invoiceno', label: 'Invoice No', type: 'string', list: false },
        { id: 'p.due', label: 'Due', type: 'date', list: false },
      ] satisfies S['PropertyColumn'][],
    }
    const billed = document({ docNumber: 10388, name: 'Invoice.pdf', properties: { invoiceno: 'INV-0042', due: '2026-03-04T00:00:00Z' } })
    const invoiceRoutes = () => routes({ 'GET /v1/folders/7': invoices, 'GET /v1/folders/7/children': children([drafts, billed]) })

    it('are offered under Properties and shown as cells', async () => {
      const { api } = await renderApp('/folders/7', { ...invoiceRoutes(), ...propertyRoutes })
      await findRow(/Drafts/)
      const grid = list()
      await userEvent.click(within(main()).getByRole('button', { name: 'Columns' }))
      const dialog = await screen.findByRole('dialog', { name: 'Columns' })
      const group = within(dialog).getByRole('group', { name: 'Properties' })
      expect(within(group).getAllByRole('checkbox').map((box) => box.getAttribute('aria-label'))).toEqual(['Invoice No', 'Due'])
      await userEvent.click(within(group).getByRole('checkbox', { name: 'Invoice No' }))
      await waitFor(() => expect(headerNames(grid).at(-1)).toBe('Invoice No'))
      const last = within(grid).getAllByRole('row', { hidden: true }).slice(1).map((row) => within(row).getAllByRole('gridcell', { hidden: true }).at(-1)!.textContent)
      expect(last).toEqual(['', 'INV-0042'])
      // They come with the folder: nothing asks for every property
      expect(api.callsTo(COLUMNS)).toEqual([])
    })

    it('sorts by a date property ascending for an address with no order, as its type comes only with the folder', async () => {
      window.localStorage.setItem('healdan.columns.folder', JSON.stringify({ v: 1, shown: ['title', 'p.due'], widths: {} }))
      const { api } = await renderApp('/folders/7?sort=p.due', invoiceRoutes())
      await findRow(/Drafts/)
      expect(api.callsTo('GET /v1/folders/7/children').map((call) => call.query)).toEqual([{ sort: 'p.due', order: 'asc', zone, offset: 0, limit: 100 }])
      await waitFor(() => expect(header('Due').getAttribute('aria-sort')).toBe('ascending'))
    })

    it('sorts by a property', async () => {
      window.localStorage.setItem('healdan.columns.folder', JSON.stringify({ v: 1, shown: ['title', 'p.invoiceno', 'p.due'], widths: {} }))
      const { api, router } = await renderApp('/folders/7', invoiceRoutes())
      await findRow(/Drafts/)
      fireEvent.click(header('Invoice No'))
      await waitFor(() => expect(router.history.location.search).toBe('?sort=p.invoiceno&order=asc'))
      await waitFor(() => expect(api.callsTo('GET /v1/folders/7/children').at(-1)?.query).toEqual({ sort: 'p.invoiceno', order: 'asc', zone, offset: 0, limit: 100 }))
      await waitFor(() => expect(header('Invoice No').getAttribute('aria-sort')).toBe('ascending'))
      // A date newest first, as the built-in ones
      fireEvent.click(header('Due'))
      await waitFor(() => expect(router.history.location.search).toBe('?sort=p.due&order=desc'))
    })

    it("a property sort in the address the folder doesn't offer draws the list unsorted", async () => {
      const { api } = await renderApp('/folders/7?sort=p.gone&order=desc', invoiceRoutes())
      await findRow(/Drafts/)
      // The server answers its usual order for it, and no heading says otherwise
      expect(api.callsTo('GET /v1/folders/7/children').map((call) => call.query)).toEqual([{ sort: 'p.gone', order: 'desc', zone, offset: 0, limit: 100 }])
      expect(within(list()).getAllByRole('columnheader').map((one) => one.getAttribute('aria-sort'))).toEqual(Array(5).fill('none'))
    })

    it('a sort in the address that is neither a column nor a property id is none', async () => {
      const { api } = await renderApp('/folders/7?sort=p.Not-One', invoiceRoutes())
      await findRow(/Drafts/)
      expect(api.callsTo('GET /v1/folders/7/children')[0]?.query).toEqual({ zone, offset: 0, limit: 100 })
    })
  })

  describe("the properties' filters", () => {
    const bills = {
      ...correspondence,
      propertyColumns: [
        { id: 'p.supplier', label: 'Supplier', type: 'string', list: true },
        { id: 'p.amount', label: 'Amount', type: 'decimal', list: false },
      ] satisfies S['PropertyColumn'][],
    }
    const CHILDREN = 'GET /v1/folders/7/children'

    /** The folder's page with the folder's own answer held back until `answer` is called */
    async function held(path: string, view: S['FolderView'] = bills) {
      let release: (value: unknown) => void = () => {}
      const waiting = new Promise((resolve) => (release = resolve))
      const rendered = await renderApp(path, routes({ 'GET /v1/folders/7': () => waiting }))
      await waitFor(() => expect(rendered.api.callsTo('GET /v1/folders/7')).toHaveLength(1))
      return { ...rendered, answer: () => act(() => release(view)) }
    }

    it('wait for the folder, then go with the list and "of 7" is asked for', async () => {
      const { api, answer } = await held('/folders/7?type=pdf&p.supplier=A&p.supplier=B&p.amount.min=500')
      // A filter that needs no folder waits with them, as they are one request
      expect(api.callsTo(CHILDREN)).toEqual([])
      answer()
      await findRow(/Drafts/)
      await waitFor(() => expect(api.callsTo(CHILDREN)).toHaveLength(2))
      const queries = api.callsTo(CHILDREN).map((call) => call.query)
      expect(queries).toContainEqual({ type: ['pdf'], 'p.supplier': ['A', 'B'], 'p.amount.min': '500', zone, offset: 0, limit: 100 })
      expect(queries).toContainEqual({ limit: 1 })
      expect(within(main()).getByRole('button', { name: 'Filters 3 in Use' })).toBeTruthy()
    })

    it("aren't sent, or counted, for a property the folder doesn't offer or a value the API refuses", async () => {
      const { api, answer } = await held('/folders/7?p.gone=x&p.amount.min=abc')
      answer()
      await findRow(/Drafts/)
      expect(api.callsTo(CHILDREN).map((call) => call.query)).toEqual([{ zone, offset: 0, limit: 100 }])
      expect(within(main()).getByRole('button', { name: 'Filters' })).toBeTruthy()
    })

    it("aren't sent for a folder with no properties", async () => {
      const { api, answer } = await held('/folders/7?p.supplier=A', correspondence)
      answer()
      await findRow(/Drafts/)
      expect(api.callsTo(CHILDREN).map((call) => call.query)).toEqual([{ zone, offset: 0, limit: 100 }])
    })

    it('with none in the address, the list is asked for at once, a sort by a property too', async () => {
      const { api } = await held('/folders/7?type=pdf&sort=p.amount')
      await waitFor(() => expect(api.callsTo(CHILDREN)).toHaveLength(2))
    })

    it('go with the counts, which wait for the folder too', async () => {
      let release: (value: unknown) => void = () => {}
      const waiting = new Promise((resolve) => (release = resolve))
      const { api, router } = await renderApp('/folders/8', routes({ 'GET /v1/folders/8': drafts, 'GET /v1/folders/8/children': children(seven), 'GET /v1/folders/7': () => waiting }))
      // Filters stay open from one folder to the next, so the next one's counts are wanted before it has answered
      await userEvent.click(await within(main()).findByRole('button', { name: 'Filters' }))
      await act(() => router.navigate({ to: '/folders/$id', params: { id: '7' }, search: { 'p.supplier': ['A'] } }))
      await waitFor(() => expect(api.callsTo('GET /v1/folders/7')).toHaveLength(1))
      // Its Supplier's row starts open, as it has a filter, so its options are counted too.
      // The left pane's own ask, for the subfolders, takes no filters and doesn't wait
      expect(api.callsTo(CHILDREN).filter((call) => call.query?.type !== 'folder')).toEqual([])
      act(() => release(bills))
      await waitFor(() =>
        expect(api.callsTo(CHILDREN).map((call) => call.query)).toContainEqual({ 'p.supplier': ['A'], zone, facets: 'type,author,class,p.supplier', limit: 1 }),
      )
    })
  })

  it('keeps a sort by Matter from the address', async () => {
    const { api } = await renderApp('/folders/7?sort=matter&order=desc', routes())
    await findRow(/Drafts/)
    expect(api.callsTo('GET /v1/folders/7/children')[0]?.query).toEqual({ sort: 'matter', order: 'desc', zone, offset: 0, limit: 100 })
  })

  it("takes a column's first sort for an address with no order: a date newest first, as a click does", async () => {
    const dated = await renderApp('/folders/7?sort=edited', routes())
    await findRow(/Drafts/)
    expect(dated.api.callsTo('GET /v1/folders/7/children')[0]?.query).toEqual({ sort: 'edited', order: 'desc', zone, offset: 0, limit: 100 })
    expect(header('Edit Date').getAttribute('aria-sort')).toBe('descending')
    dated.view.unmount()
    const numbered = await renderApp('/folders/7?sort=docNumber', routes())
    await findRow(/Drafts/)
    expect(numbered.api.callsTo('GET /v1/folders/7/children')[0]?.query).toEqual({ sort: 'docNumber', order: 'asc', zone, offset: 0, limit: 100 })
    expect(header('Doc #').getAttribute('aria-sort')).toBe('ascending')
  })

  it('a refetch while the Columns panel is open keeps it open and its focus', async () => {
    let release: (value: unknown) => void = () => {}
    let calls = 0
    const { api } = await renderApp(
      '/folders/7',
      routes({
        'GET /v1/folders/7/children': () => {
          calls += 1
          return calls === 1 ? children([drafts, ...seven]) : new Promise((resolve) => (release = resolve))
        },
      }),
    )
    await findRow(/Drafts/)
    const grid = list()
    await userEvent.click(within(main()).getByRole('button', { name: 'Columns' }))
    const dialog = await screen.findByRole('dialog', { name: 'Columns' })
    const box = within(dialog).getByRole('checkbox', { name: 'Version' })
    act(() => box.focus())

    // A folder's list is asked for again at every return to the window
    comeBack()
    await waitFor(() => expect(api.callsTo('GET /v1/folders/7/children')).toHaveLength(2))
    act(() => release(children([drafts, document({ docNumber: 10600, name: 'Another Letter.docx' }), ...seven])))
    await waitFor(() => expect(within(grid).getAllByRole('rowheader', { hidden: true }).map((cell) => cell.textContent)).toContain('Another Letter.docx'))
    expect(screen.getByRole('dialog', { name: 'Columns' })).toBe(dialog)
    expect(within(dialog).getByRole('checkbox', { name: 'Version' })).toBe(box)
    expect(globalThis.document.activeElement).toBe(box)
  })

  it('keeps a sort from the address', async () => {
    const { api } = await renderApp('/folders/7?sort=edited&order=desc', routes())
    await findRow(/Drafts/)
    expect(within(list()).getByRole('columnheader', { name: /Edit Date/ }).getAttribute('aria-sort')).toBe('descending')
    expect(api.callsTo('GET /v1/folders/7/children')[0]?.query).toEqual({ sort: 'edited', order: 'desc', zone, offset: 0, limit: 100 })
  })

  it('asks for the next 100 rows once as the end comes into view, and the count stays the total', async () => {
    // Sized, the list draws the rows in view, as in a browser: with none it would draw all 200, and each again at every page
    setListSize(1280, 680)
    const all = letters(250)
    const { api } = await renderApp(
      '/folders/7',
      routes({
        'GET /v1/folders/7/children': ({ query }: { query?: Record<string, unknown> }) => {
          const offset = Number(query?.offset)
          return children(all.slice(offset, offset + Number(query?.limit)), { offset, total: 250, documents: 250 })
        },
      }),
    )
    await findRow(/Letter 001/)
    // How many rows the list holds, drawn or not: its heading row and the documents loaded
    const held = () => Number(list().getAttribute('aria-rowcount'))
    expect(held()).toBe(1 + 100)
    expect(within(main()).getByText('250 documents')).toBeTruthy()

    act(() => {
      bringObservedIntoView()
      bringObservedIntoView()
    })
    await waitFor(() => expect(held()).toBe(1 + 200))
    expect(api.callsTo('GET /v1/folders/7/children').map((call) => call.query?.offset)).toEqual([0, 100])
    expect(within(main()).getByText('250 documents')).toBeTruthy()
    // Scrolled past its end, where the list stops, it draws the last document loaded
    list().scrollTop = Number.MAX_SAFE_INTEGER
    fireEvent.scroll(list())
    await findRow(/Letter 200/)
  })

  it('puts the selected document in the address', async () => {
    const { router } = await renderApp('/folders/7', routes())
    const row = await findRow(/Letter from Dunmere Pryce/)
    fireEvent.click(within(row).getByRole('rowheader'))
    await waitFor(() => expect(router.history.location.search).toBe('?sel=10388'))
    expect(row.getAttribute('aria-selected')).toBe('true')
  })

  it('keeps several selected documents in the view, out of the address, which holds one', async () => {
    const user = userEvent.setup()
    const { router } = await renderApp('/folders/7?sel=10388', routes())
    const first = await findRow(/Letter from Dunmere Pryce/)
    const second = within(list()).getByRole('row', { name: /Letter to Dunmere Pryce/ })
    await user.keyboard('{Shift>}')
    await user.click(within(second).getByRole('rowheader'))
    await user.keyboard('{/Shift}')
    await waitFor(() => expect(router.history.location.search).toBe(''))
    expect(first.getAttribute('aria-selected')).toBe('true')
    expect(second.getAttribute('aria-selected')).toBe('true')

    await user.click(within(second).getByRole('rowheader'))
    await waitFor(() => expect(router.history.location.search).toBe('?sel=10431'))
    expect(first.getAttribute('aria-selected')).toBe('false')
  })

  it('selects the document an address names', async () => {
    await renderApp('/folders/7?sel=10431', routes())
    const named = await findRow(/Letter to Dunmere Pryce/)
    expect(named.getAttribute('aria-selected')).toBe('true')
    expect(within(list()).getByRole('row', { name: /Letter from Dunmere Pryce/ }).getAttribute('aria-selected')).toBe('false')
  })

  it('opens a subfolder with Enter, and selects a document with it', async () => {
    const { router } = await renderApp('/folders/7', routes({ 'GET /v1/folders/8': drafts, 'GET /v1/folders/8/children': children([]) }))
    const doc = await findRow(/Letter to Dunmere Pryce/)
    act(() => doc.focus())
    fireEvent.keyDown(doc, { key: 'Enter' })
    fireEvent.keyUp(doc, { key: 'Enter' })
    await waitFor(() => expect(router.history.location.search).toBe('?sel=10431'))

    const sub = within(list()).getByRole('row', { name: /Drafts/ })
    act(() => sub.focus())
    fireEvent.keyDown(sub, { key: 'Enter' })
    fireEvent.keyUp(sub, { key: 'Enter' })
    await waitFor(() => expect(router.history.location.pathname).toBe('/app/folders/8'))
    expect(await within(main()).findByText('This folder is empty.')).toBeTruthy()
  })

  it('adds the folder to Favorites with the star, and takes it out again', async () => {
    let favorites: S['FavoriteView'][] = []
    const { api } = await renderApp(
      '/folders/7',
      routes({
        'GET /v1/me/favorites': () => page(favorites),
        'POST /v1/me/favorites': () => {
          favorites = [favorite(correspondence, 950)]
          return favorites[0]
        },
        'DELETE /v1/me/favorites/*': () => {
          favorites = []
          return undefined
        },
      }),
    )
    fireEvent.click(await within(main()).findByRole('button', { name: 'Add to Favorites' }))
    const remove = await within(main()).findByRole('button', { name: 'Remove from Favorites' })
    expect(api.callsTo('POST /v1/me/favorites')).toHaveLength(1)
    // The pane's list shows it too
    expect(await within(screen.getByRole('navigation', { name: 'Navigation' })).findByRole('link', { name: /Correspondence/ })).toBeTruthy()

    fireEvent.click(remove)
    expect(await within(main()).findByRole('button', { name: 'Add to Favorites' })).toBeTruthy()
    expect(api.callsTo('DELETE /v1/me/favorites/950')).toHaveLength(1)
  })

  it('fills a favorite\'s star with the helper\'s amber, edged so it shows on a light page', async () => {
    await renderApp('/folders/7', routes({ 'GET /v1/me/favorites': page([favorite(correspondence, 950)]) }))
    const star = await within(main()).findByRole('button', { name: 'Remove from Favorites' })
    expect(star.querySelector('.starred .tabler-icon-star-filled')).toBeTruthy()
    // jsdom draws nothing, so the rule that edges it is read instead
    expect(actionsCss).toMatch(/\.starred svg\s*\{[^}]*stroke:\s*var\(--hd-star-edge\)/)
  })

  it('says so when a favorite can\'t be changed', async () => {
    await renderApp('/folders/7', routes({ 'GET /v1/me/favorites': page([]), 'POST /v1/me/favorites': problem(500, 'server-error') }))
    fireEvent.click(await within(main()).findByRole('button', { name: 'Add to Favorites' }))
    expect(await screen.findByText('Something went wrong.')).toBeTruthy()
  })

  it('shows a matter\'s top level: its folders and search folders, and its documents if any', async () => {
    const top = folder({ id: 110, name: '1001.1 – Charter Dispute', kind: 'matter', canFile: false, path: [store, workspace] })
    const search = folder({ id: 112, name: 'My Recent Docs Here', kind: 'searchFolder', path: [store, workspace, { id: 112, name: 'My Recent Docs Here', kind: 'searchFolder' }] })
    await renderApp(
      '/folders/110',
      routes({
        'GET /v1/folders/110': top,
        'GET /v1/folders/110/children': ({ query }: { query?: Record<string, unknown> }) =>
          query?.type === 'folder' ? children([correspondence, search]) : children([correspondence, search, document({ docNumber: 10002, name: 'Engagement Letter.pdf' })]),
      }),
    )
    const crumbs = await within(main()).findByRole('navigation', { name: 'Breadcrumb' })
    expect(within(crumbs).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Saltmarsh Shipping Ltd', '1001.1 – Charter Dispute'])
    expect(within(main()).getByRole('heading', { level: 1, name: '1001.1 – Charter Dispute' })).toBeTruthy()
    // A matter goes in My Matters, not Favorites
    expect(within(main()).queryByRole('button', { name: /Favorites/ })).toBeNull()

    await findRow(/Engagement Letter/)
    expect(dataRows().map((row) => within(row).getByRole('rowheader').textContent)).toEqual(['Correspondence', 'My Recent Docs Here', 'Engagement Letter.pdf'])
    expect(dataRows()[1]!.querySelector('.tabler-icon-folder-search')).toBeTruthy()
    expect(within(main()).getByText('1 document')).toBeTruthy()
  })

  it('lists a search folder in its own order until a header is clicked', async () => {
    const recent = folder({ id: 112, name: 'My Recent Docs Here', kind: 'searchFolder', path: [store, workspace, { id: 112, name: 'My Recent Docs Here', kind: 'searchFolder' }] })
    await renderApp('/folders/112', routes({ 'GET /v1/folders/112': recent, 'GET /v1/folders/112/children': children(seven) }))
    await findRow(/Letter from Dunmere Pryce/)
    for (const header of within(list()).getAllByRole('columnheader')) expect(header.getAttribute('aria-sort')).not.toBe('ascending')
  })

  describe("a search folder's count", () => {
    const finder = folder({ id: 112, name: 'Open Invoices', kind: 'searchFolder', path: [store, workspace, { id: 112, name: 'Open Invoices', kind: 'searchFolder' }] })
    const lists = 'GET /v1/folders/112/children'
    const count = () => within(within(main()).getByRole('toolbar')).getByRole('status').textContent

    it('says the list is the newest of more when the answer says there are more', async () => {
      await renderApp('/folders/112', routes({ 'GET /v1/folders/112': finder, [lists]: children(seven, { total: 1000, documents: 1000, more: true }) }))
      await findRow(/Letter from Dunmere Pryce/)
      expect(count()).toBe('The newest 1,000 of more')
    })

    it('says how many there are when the answer has them all', async () => {
      await renderApp('/folders/112', routes({ 'GET /v1/folders/112': finder, [lists]: children(seven, { total: 1000, documents: 1000 }) }))
      await findRow(/Letter from Dunmere Pryce/)
      expect(count()).toBe('1,000 documents')
    })

    it('says how many of the newest pass the filters, when there are more', async () => {
      await renderApp(
        '/folders/112?type=pdf',
        routes({
          'GET /v1/folders/112': finder,
          [lists]: ({ query }: { query?: Record<string, unknown> }) => (query?.type ? children(seven, { more: true }) : children(seven, { total: 1000, documents: 1000, more: true })),
        }),
      )
      await findRow(/Letter from Dunmere Pryce/)
      await waitFor(() => expect(count()).toBe('7 of the newest 1,000'))
    })

    it("still says the list was cut when how many the newest are can't be had", async () => {
      await renderApp(
        '/folders/112?type=pdf',
        routes({
          'GET /v1/folders/112': finder,
          [lists]: ({ query }: { query?: Record<string, unknown> }) => (query?.type ? children(seven, { more: true }) : problem(500, 'server-error')),
        }),
      )
      await findRow(/Letter from Dunmere Pryce/)
      await waitFor(() => expect(count()).toBe('7 of the newest documents'))
    })
  })

  describe("a search folder's custom properties", () => {
    const finder = folder({ id: 112, name: 'Open Invoices', kind: 'searchFolder', path: [store, workspace, { id: 112, name: 'Open Invoices', kind: 'searchFolder' }], propertyColumns: [] })
    const found = [document({ docNumber: 10500, name: 'Invoice.pdf', properties: { amount: 12 } }), document({ docNumber: 10501, name: 'Letter.pdf', properties: {} })]
    const finderRoutes = (over: Routes = {}) => routes({ ...propertyRoutes, 'GET /v1/folders/112': finder, 'GET /v1/folders/112/children': children(found), ...over })
    const lists = 'GET /v1/folders/112/children'

    it('are all offered, in the layout of every folder, and sort on the server', async () => {
      keepShown('folder', ['title', 'p.amount'])
      const { api, router } = await renderApp('/folders/112', finderRoutes())
      await waitFor(() => expect(headingNames()).toEqual(['Title', 'Amount']))
      await findRow(/Invoice/)
      expect(lastCells()).toEqual(['12', ''])
      expect(arrows()).toEqual([])
      expect(api.callsTo(COLUMNS).map((call) => call.query)).toEqual([{ all: true }])
      sortBy('Amount')
      await waitFor(() => expect(router.history.location.search).toBe('?sort=p.amount&order=asc'))
      await waitFor(() => expect(api.callsTo(lists).at(-1)?.query).toEqual({ sort: 'p.amount', order: 'asc', zone, offset: 0, limit: 100 }))
      await waitFor(() => expect(arrows()).toEqual([['Amount', 'ascending']]))
      await userEvent.click(within(main()).getByRole('button', { name: 'Columns' }))
      const dialog = await screen.findByRole('dialog', { name: 'Columns', description: 'For Folders' })
      expect(within(dialog).getByRole('checkbox', { name: 'Due', description: 'Invoice' })).toBeTruthy()
    })

    it("have no filter rows, and a filter by one in the address isn't sent", async () => {
      const { api } = await renderApp('/folders/112?p.region=North', finderRoutes())
      await findRow(/Invoice/)
      expect(api.callsTo(lists).map((call) => call.query)).toEqual([{ zone, offset: 0, limit: 100 }])
      await userEvent.click(within(main()).getByRole('button', { name: /^Filters/ }))
      const panel = await screen.findByRole('region', { name: 'Filters' })
      expect(within(panel).queryByRole('button', { name: /^Region/ })).toBeNull()
      expect(within(panel).queryByRole('heading', { name: 'Properties' })).toBeNull()
    })

    it("leave the list as it was when they can't be had, a sort by one sent and no arrow shown", async () => {
      keepShown('folder', ['title', 'p.amount', 'docNumber'])
      const { api } = await renderApp('/folders/112?sort=p.amount&order=desc', finderRoutes({ [COLUMNS]: problem(500, 'internal') }))
      await findRow(/Invoice/)
      expect(headingNames()).toEqual(['Title', 'Doc #'])
      expect(arrows()).toEqual([])
      expect(api.callsTo(lists).map((call) => call.query)).toEqual([{ sort: 'p.amount', order: 'desc', zone, offset: 0, limit: 100 }])
    })
  })

  it('says a Store can\'t be opened as a folder', async () => {
    await renderApp(
      '/folders/2',
      routes({
        'GET /v1/folders/2': folder({ id: 2, name: 'Smoke', kind: 'store', matter: null, path: [store] }),
        'GET /v1/folders/2/children': problem(409, 'not-browsable'),
      }),
    )
    expect(await within(main()).findByText("That can't be opened as a folder.")).toBeTruthy()
    expect(within(main()).queryByRole('grid')).toBeNull()
    expect(within(main()).queryByRole('button', { name: /Favorites/ })).toBeNull()
  })

  it('says a folder that isn\'t there, or can\'t be read, is not found', async () => {
    await renderApp('/folders/99', routes())
    expect(await within(main()).findByText("Not found, or you can't see it.")).toBeTruthy()
    expect(within(main()).queryByRole('grid')).toBeNull()
  })

  it('shows a list that failed with Try Again, which asks again', async () => {
    let fail = true
    const { api } = await renderApp(
      '/folders/7',
      routes({ 'GET /v1/folders/7/children': () => (fail ? problem(500, 'server-error') : children(seven)) }),
    )
    const retry = await within(main()).findByRole('button', { name: 'Try Again' })
    fail = false
    fireEvent.click(retry)
    await findRow(/Letter from Dunmere Pryce/)
    expect(api.callsTo('GET /v1/folders/7/children')).toHaveLength(2)
  })

  // Web polish spec 5.2: Upload (the accent), New Folder, then one joined group of the document's buttons, all icons
  it("lays the toolbar out as icons: Upload, New Folder, then the document's group", async () => {
    await renderApp('/folders/7', routes())
    await findRow(/Drafts/)
    const toolbar = within(main()).getByRole('toolbar', { name: 'Folder Actions' })
    const named = (buttons: HTMLElement[]) => buttons.map((button) => button.getAttribute('aria-label'))
    expect(named(within(toolbar).getAllByRole('button'))).toEqual(['Upload', 'New Folder', 'Open', 'Preview', 'Download', 'Check Out', 'More', 'Filters'])
    const group = within(toolbar).getByRole('group')
    expect(named(within(group).getAllByRole('button'))).toEqual(['Open', 'Preview', 'Download', 'Check Out', 'More'])
    // None shows its label as text: its tooltip does
    for (const button of within(toolbar).getAllByRole('button')) expect(button.textContent, button.getAttribute('aria-label')!).toBe('')
    expect(getComputedStyle(within(toolbar).getByRole('button', { name: 'Upload' })).backgroundColor).toBe('rgb(12, 105, 192)')
  })

  it('names every button in a tooltip, with Enter for Open and Space for Preview', async () => {
    const user = userEvent.setup()
    await renderApp('/folders/7?sel=10388', routes())
    await findRow(/Letter from Dunmere Pryce/)
    const toolbar = within(main()).getByRole('toolbar', { name: 'Folder Actions' })
    const tip = async (name: string) => {
      await user.hover(within(toolbar).getByRole('button', { name }))
      const shown = await screen.findByRole('tooltip', {}, { timeout: 2000 })
      const text = shown.textContent
      await user.unhover(within(toolbar).getByRole('button', { name }))
      await waitFor(() => expect(screen.queryByRole('tooltip')).toBeNull())
      return text
    }
    expect(await tip('Open')).toBe('Open Enter')
    expect(await tip('Preview')).toBe('Preview Space')
    expect(await tip('Upload')).toBe('Upload')
    expect(await tip('More')).toBe('More')
  })

  it("shows each disabled button's name with nothing selected", async () => {
    const user = userEvent.setup()
    await renderApp('/folders/7', routes())
    await findRow(/Drafts/)
    const download = within(within(main()).getByRole('toolbar', { name: 'Folder Actions' })).getByRole('button', { name: 'Download' })
    expect(download.hasAttribute('disabled')).toBe(true)
    await user.hover(download.parentElement!)
    expect((await screen.findByRole('tooltip', {}, { timeout: 2000 })).textContent).toBe('Download')
  })

  // Web polish spec 4.3: the folder's kind icon before its name, at 22 pixels
  it("puts the folder's icon before its name", async () => {
    await renderApp('/folders/7', routes())
    const heading = await within(main()).findByRole('heading', { level: 1, name: 'Correspondence' })
    const icon = heading.querySelector('svg')!
    expect(icon.classList.contains('tabler-icon-folder')).toBe(true)
    expect(icon.getAttribute('width')).toBe('22')
    expect(icon.getAttribute('aria-hidden')).toBe('true')
  })

  it("puts a matter's briefcase before its own folder's name", async () => {
    const top = folder({ id: 110, name: '1001.1 – Charter Dispute', kind: 'matter', canFile: false, path: [store, workspace] })
    await renderApp('/folders/110', routes({ 'GET /v1/folders/110': top, 'GET /v1/folders/110/children': children([correspondence]) }))
    const heading = await within(main()).findByRole('heading', { level: 1, name: '1001.1 – Charter Dispute' })
    expect(heading.querySelector('svg')!.classList.contains('tabler-icon-briefcase')).toBe(true)
  })

  it("draws the breadcrumb's links blue and the client grey", async () => {
    await renderApp('/folders/8', routes({ 'GET /v1/folders/8': drafts, 'GET /v1/folders/8/children': children([]) }))
    const crumbs = await within(main()).findByRole('navigation', { name: 'Breadcrumb' })
    expect(getComputedStyle(within(crumbs).getByRole('link', { name: '1001.1 – Charter Dispute' })).color).toBe('rgb(12, 105, 192)')
    expect(getComputedStyle(within(crumbs).getByRole('link', { name: 'Correspondence' })).color).toBe('rgb(12, 105, 192)')
    expect(getComputedStyle(within(crumbs).getByText('Saltmarsh Shipping Ltd')).color).toBe('rgb(110, 110, 115)')
    expect(getComputedStyle(within(crumbs).getByText('Drafts')).color).toBe('rgb(29, 29, 31)')
  })

  it('passes axe', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    await findRow(/Drafts/)
    await expectNoAxeViolations(main())
  })
})

describe("The open folder's heading", () => {
  it('renames the open folder from the ⋯ beside its name', async () => {
    let name = 'Correspondence'
    const open = () => folder({ id: 111, name, path: [store, workspace, { id: 111, name, kind: 'folder' }] })
    const { api } = await renderApp('/folders/111', {
      'GET /v1/folders/111': () => open(),
      'GET /v1/folders/111/children': children([]),
      'PATCH /v1/folders/*': ({ body }: { body?: unknown }) => {
        name = (body as { name: string }).name
        return open()
      },
    })
    fireEvent.click(await within(main()).findByRole('button', { name: 'More for Correspondence' }))
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Rename' }))
    const input = await screen.findByRole('textbox', { name: 'New Name of Correspondence' })
    await waitFor(() => expect(globalThis.document.activeElement).toBe(input))
    await userEvent.keyboard('Letters{Enter}')
    await waitFor(() => expect(api.callsTo('PATCH /v1/folders/111')).toHaveLength(1))
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Letters' })).toBeTruthy()
    await waitFor(() => expect(globalThis.document.activeElement?.closest('[data-rename-menu]')?.getAttribute('data-rename-menu')).toBe('f111'))
  })

  it('closes the field once its save answers, though Rename was chosen again while it saved', async () => {
    let name = 'Correspondence'
    let answer: () => void = () => {}
    const open = () => folder({ id: 111, name, path: [store, workspace, { id: 111, name, kind: 'folder' }] })
    await renderApp('/folders/111', {
      'GET /v1/folders/111': () => open(),
      'GET /v1/folders/111/children': children([]),
      // The save waits until the test lets it end
      'PATCH /v1/folders/*': ({ body }: { body?: unknown }) =>
        new Promise((resolve) => {
          answer = () => {
            name = (body as { name: string }).name
            resolve(open())
          }
        }),
    })
    const more = await within(main()).findByRole('button', { name: 'More for Correspondence' })
    fireEvent.click(more)
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Rename' }))
    const input = await screen.findByRole('textbox', { name: 'New Name of Correspondence' })
    await waitFor(() => expect(globalThis.document.activeElement).toBe(input))
    await userEvent.keyboard('Letters{Enter}')
    // Rename again, from the ⋯ beside the field, while the save is under way
    fireEvent.click(more)
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Rename' }))
    answer()
    await waitFor(() => expect(screen.queryByRole('textbox', { name: /New Name of/ })).toBeNull())
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Letters' })).toBeTruthy()
  })

  it("greys Rename out on a matter's own heading", async () => {
    await renderApp('/folders/110', {
      'GET /v1/folders/110': folder({ id: 110, name: '1001.1 – Charter Dispute', kind: 'matter', canRename: false, canFile: false, path: [store, workspace] }),
      'GET /v1/folders/110/children': children([]),
    })
    fireEvent.click(await within(main()).findByRole('button', { name: 'More for 1001.1 – Charter Dispute' }))
    expect((await screen.findByRole('menuitem', { name: 'Rename' })).getAttribute('aria-disabled')).toBe('true')
  })

  it('has no ⋯ on a Store, which opens as no folder', async () => {
    await renderApp('/folders/2', { 'GET /v1/folders/2': folder({ id: 2, name: 'Smoke', kind: 'store', matter: null, canRename: false, canFile: false, path: [store] }) })
    await within(main()).findByRole('heading', { level: 1, name: 'Smoke' })
    expect(within(main()).queryByRole('button', { name: 'More for Smoke' })).toBeNull()
  })

  // Web polish spec 5.3: every icon-only button is named in a tooltip: the heading's ⋯ and the star
  it('names its icon buttons in tooltips', async () => {
    await renderApp('/folders/7', routes())
    await within(main()).findByRole('heading', { level: 1, name: 'Correspondence' })
    expect(await tooltipOf(within(main()).getByRole('button', { name: 'More for Correspondence' }))).toBe('More for Correspondence')
    expect(await tooltipOf(await within(main()).findByRole('button', { name: 'Add to Favorites' }))).toBe('Add to Favorites')
  })
})
