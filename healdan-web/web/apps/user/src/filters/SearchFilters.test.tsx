// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { components } from '@healdan/api'
import { TYPING_DELAY_MS } from '@healdan/shell'
import { expectNoAxeViolations } from '../test/axe'
import { document, problem, type FakeApi, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import type { PropertyColumn } from './propertyFilters'

type S = components['schemas']
type Query = Record<string, unknown> | undefined

const COLUMNS = 'GET /v1/properties/columns'
const SEARCH = 'GET /v1/search'
const TICK = 'Tick a Class to filter by its properties.'
const NOT_APPLIED = "The filters by property aren't applied, as the properties aren't available right now."
const UNAVAILABLE = "The counts aren't available right now."

const region: PropertyColumn = { id: 'p.region', label: 'Region', type: 'string', list: true }
const notes: PropertyColumn = { id: 'p.notes', label: 'Notes', type: 'string', list: false }
const supplier: PropertyColumn = { id: 'p.supplier', label: 'Supplier', type: 'string', list: true, classes: ['Invoice'] }
const sentTo: PropertyColumn = { id: 'p.sentto', label: 'Sent To', type: 'user', list: false, classes: ['Invoice', 'Letter'] }
const every = [region, notes, supplier, sentTo]

const facets: S['Facets'] = {
  type: [{ value: 'pdf', count: 2 }],
  class: [{ value: 'Invoice', count: 2 }, { value: 'Letter', count: 1 }],
}
const counted: NonNullable<S['Facets']['properties']> = {
  'p.region': { options: [{ value: 'North', count: 2 }] },
  'p.supplier': { options: [{ value: 'A', count: 2 }], none: 1 },
}

/** What the filters asked of the route: the list's columns are asked for apart, every one (`all`) */
const filterColumns = (api: FakeApi) => api.callsTo(COLUMNS).flatMap(({ query }) => (query?.all === undefined ? [query] : []))

/** What the route answers for the Classes asked about */
const answerFor = (query: Query): S['OfferedPropertyColumns'] => {
  const classes = (query?.class ?? []) as string[]
  return { columns: every.filter((column) => !column.classes || column.classes.some((one) => classes.includes(one))), limited: true }
}

function routes(over: Routes = {}): Routes {
  return {
    [COLUMNS]: ({ query }: { query: Query }) => answerFor(query),
    [SEARCH]: ({ query }: { query: Query }) => {
      const asked = String(query?.facets ?? '').split(',')
      const properties = Object.fromEntries(Object.entries(counted).filter(([id]) => asked.includes(id)))
      return {
        items: [document({ docNumber: 10388, name: 'Paper.pdf' })],
        offset: 0,
        limit: 100,
        total: 1,
        ...(query?.facets ? { facets: { ...facets, ...(Object.keys(properties).length > 0 && { properties }) } } : {}),
      }
    },
    ...over,
  }
}

const main = () => within(screen.getByRole('main'))
const panel = () => within(screen.getByRole('region', { name: 'Filters' }))
const section = () => within(panel().getByRole('group', { name: 'Properties' }))
const names = () => section().getAllByRole('button').map((one) => one.textContent?.trim())
const row = (name: string) => section().getByRole('button', { name: new RegExp(`^${name}`) })
const tick = async (name: RegExp) => userEvent.click(await panel().findByRole('checkbox', { name }))
const pauses = () => act(() => new Promise((resolve) => setTimeout(resolve, 2 * TYPING_DELAY_MS)))

/** A search's page, once its documents are drawn */
async function at(search: string, over: Routes = {}) {
  const rendered = await renderApp(`/search${search}`, routes(over))
  return {
    ...rendered,
    address: () => decodeURIComponent(rendered.router.history.location.search),
    /** The lists asked for, without their counts */
    lists: () => rendered.api.callsTo(SEARCH).map((call) => call.query).filter((query) => !query?.facets),
    counts: () => rendered.api.callsTo(SEARCH).map((call) => call.query).filter((query) => query?.facets),
  }
}

async function openFilters() {
  await userEvent.click(await main().findByRole('button', { name: /^Filters/ }))
  await screen.findByRole('region', { name: 'Filters' })
}

/** Answers that wait to be let go, for a set of Classes */
function held(isHeld: (query: Query) => boolean) {
  let release: () => void = () => {}
  const gate = new Promise<void>((resolve) => (release = resolve))
  return {
    release: () => act(async () => release()),
    route: async ({ query }: { query: Query }) => {
      if (isHeld(query)) await gate
      return answerFor(query)
    },
  }
}

describe("a search's properties", () => {
  it('are those of every Class at first, with a line on the rest, and a ticked Class adds its own', async () => {
    await at('?q=paper')
    await openFilters()
    expect(await section().findByText(TICK)).toBeTruthy()
    expect(names()).toEqual(['Region', 'Notes'])
    await tick(/^Invoice/)
    await waitFor(() => expect(names()).toEqual(['Region', 'Notes', 'Supplier', 'Sent To']))
    expect(section().queryByText(TICK)).toBeNull()
  })

  it('have the line alone where every property is a Class’s own, and no line where none is', async () => {
    const { view } = await at('?q=paper', { [COLUMNS]: { columns: [], limited: true } })
    await openFilters()
    expect(await section().findByText(TICK)).toBeTruthy()
    expect(section().queryByRole('button')).toBeNull()
    view.unmount()

    await at('?q=paper', { [COLUMNS]: { columns: [region], limited: false } })
    await openFilters()
    await waitFor(() => expect(names()).toEqual(['Region']))
    expect(screen.queryByText(TICK)).toBeNull()
  })

  it('have no heading with neither a row nor the line', async () => {
    const { api } = await at('?q=paper', { [COLUMNS]: { columns: [], limited: false } })
    await openFilters()
    await panel().findByRole('checkbox', { name: /^Invoice/ })
    expect(filterColumns(api)).toEqual([{}])
    expect(screen.queryByRole('heading', { name: 'Properties' })).toBeNull()
  })

  it('name the Classes of a limited one only with two or more ticked, closed with a summary too', async () => {
    await at('?q=paper&class=Invoice&p.supplier=A&p.supplier.none=true')
    await openFilters()
    await waitFor(() => expect(names()).toContain('Supplier'))
    await tick(/^Letter/)
    await waitFor(() => expect(names()).toEqual(['Region', 'Notes', 'Supplier Invoice', 'Sent To Invoice, Letter']))
    await userEvent.click(row('Supplier'))
    expect(section().getByRole('button', { name: 'Supplier Invoice A +1' })).toBeTruthy()
    await expectNoAxeViolations(screen.getByRole('main'))
  })

  it('count the open tick lists, and keep an open row open and its values drawn as a Class is ticked', async () => {
    const columns = held((query) => query?.class !== undefined)
    const { counts } = await at('?q=paper', { [COLUMNS]: columns.route })
    await openFilters()
    await waitFor(() => expect(names()).toEqual(['Region', 'Notes']))
    await userEvent.click(row('Region'))
    expect(await section().findByRole('checkbox', { name: 'North, 2' })).toBeTruthy()
    expect(counts().at(-1)?.facets).toBe('type,author,class,client,matter,p.region')
    await tick(/^Invoice/)
    await waitFor(() => expect(counts().at(-1)?.class).toEqual(['Invoice']))
    expect(section().getByRole('checkbox', { name: 'North, 2' })).toBeTruthy()
    expect(names()).toEqual(['Region', 'Notes'])
    await columns.release()
    await waitFor(() => expect(names()).toContain('Supplier'))
    expect(section().getByRole('checkbox', { name: 'North, 2' })).toBeTruthy()
  })
})

describe("a search's property filters", () => {
  it('hold the search, its counts and its total until the columns answer, then go with it', async () => {
    const columns = held(() => true)
    const { api, lists, counts } = await at('?q=paper&class=Invoice&p.supplier=A&p.supplier=B', { [COLUMNS]: columns.route })
    await openFilters()
    expect(within(main().getByRole('grid')).getByText('Loading…')).toBeTruthy()
    expect(api.callsTo(SEARCH)).toEqual([])
    expect(filterColumns(api)).toEqual([{ class: ['Invoice'] }])
    await columns.release()
    expect(await main().findByText('Supplier: A +1')).toBeTruthy()
    expect(await main().findByText('1 document')).toBeTruthy()
    expect(lists()).toHaveLength(1)
    expect(lists()[0]).toMatchObject({ q: 'paper', class: ['Invoice'], 'p.supplier': ['A', 'B'] })
    await waitFor(() => expect(counts()).toHaveLength(1))
    expect(counts()[0]).toMatchObject({ facets: 'type,author,class,client,matter,p.supplier', 'p.supplier': ['A', 'B'] })
  })

  it('go unsent, with no chip, while their Class is not ticked, and come back as it is ticked', async () => {
    const { address, lists } = await at('?q=paper&p.supplier=A')
    expect(await main().findByText('1 document')).toBeTruthy()
    expect(lists()).toHaveLength(1)
    expect(Object.keys(lists()[0]!)).not.toContain('p.supplier')
    expect(screen.queryByRole('group', { name: 'Filters in Use' })).toBeNull()
    await openFilters()
    await tick(/^Invoice/)
    expect(await main().findByText('Supplier: A')).toBeTruthy()
    expect(address()).toBe('?q=paper&p.supplier=A&class=Invoice')
    await waitFor(() => expect(lists().at(-1)).toMatchObject({ class: ['Invoice'], 'p.supplier': ['A'] }))
  })

  it('hold nothing when there are none: the search is asked for at once', async () => {
    const columns = held(() => true)
    const { lists } = await at('?q=paper&class=Invoice', { [COLUMNS]: columns.route })
    expect(await main().findByText('1 document')).toBeTruthy()
    expect(lists()).toHaveLength(1)
    await columns.release()
    expect(lists()).toHaveLength(1)
  })

  it('stay as typed while a ticked Class’s columns are asked for, and are sent once they come', async () => {
    const columns = held((query) => query?.class !== undefined)
    const { address, lists } = await at('?q=paper&p.region=North&p.notes=early', { [COLUMNS]: columns.route })
    await openFilters()
    const field = () => section().getByRole<HTMLInputElement>('textbox', { name: 'Notes' })
    await waitFor(() => expect(field().value).toBe('early'))
    await panel().findByRole('checkbox', { name: /^Invoice/ })
    const before = lists().length
    fireEvent.change(field(), { target: { value: 'late' } })
    fireEvent.click(panel().getByRole('checkbox', { name: /^Invoice/ }))
    await waitFor(() => expect(address()).toContain('class=Invoice'))
    expect(field().value).toBe('late')
    expect(main().getByText('Region: North')).toBeTruthy()
    await waitFor(() => expect(address()).toBe('?q=paper&p.region=North&p.notes=late&class=Invoice'))
    expect(field().value).toBe('late')
    expect(lists()).toHaveLength(before)
    await columns.release()
    await waitFor(() => expect(lists()).toHaveLength(before + 1))
    expect(lists().at(-1)).toMatchObject({ class: ['Invoice'], 'p.region': ['North'], 'p.notes': 'late' })
    expect(field().value).toBe('late')
  })

  it("leave the search running without them when the columns can't be had, and stay in the address at a change", async () => {
    let broken = true
    const { address, lists, queryClient } = await at('?q=paper&class=Invoice&p.supplier=A', {
      [COLUMNS]: ({ query }: { query: Query }) => (broken ? problem(500, 'internal') : answerFor(query)),
    })
    expect(await main().findByText('1 document')).toBeTruthy()
    expect(Object.keys(lists()[0]!)).not.toContain('p.supplier')
    // Said beside the results, with the panel closed
    expect(main().getByText(NOT_APPLIED).getAttribute('role')).toBe('status')
    await openFilters()
    expect(await section().findByText(NOT_APPLIED)).toBeTruthy()
    expect(panel().queryByText(UNAVAILABLE)).toBeNull()
    expect(section().queryByRole('button')).toBeNull()
    await tick(/^PDF/)
    await waitFor(() => expect(address()).toBe('?q=paper&class=Invoice&p.supplier=A&type=pdf'))
    await waitFor(() => expect(lists().at(-1)).toMatchObject({ type: ['pdf'] }))
    expect(Object.keys(lists().at(-1)!)).not.toContain('p.supplier')
    // The next try finds them
    broken = false
    await act(() => queryClient.refetchQueries({ queryKey: ['propertyColumns'] }))
    await waitFor(() => expect(lists().at(-1)).toMatchObject({ type: ['pdf'], 'p.supplier': ['A'] }))
    expect(screen.queryByText(NOT_APPLIED)).toBeNull()
  })

  it('say once that the counts and the properties are unavailable when neither can be had', async () => {
    await at('?q=paper', {
      [COLUMNS]: problem(500, 'internal'),
      [SEARCH]: ({ query }: { query: Query }) => (query?.facets ? problem(500, 'internal') : { items: [], offset: 0, limit: 100, total: 0 }),
    })
    await openFilters()
    await waitFor(() => expect(panel().getAllByText(UNAVAILABLE)).toHaveLength(1))
    await waitFor(() => expect(panel().queryByText('Loading…')).toBeNull())
    expect(panel().getAllByText(UNAVAILABLE)).toHaveLength(1)
  })

  it.each([
    { properties: 'failed', counts: 'had', line: 'section' },
    { properties: 'failed', counts: 'had, then failed', line: 'section' },
    { properties: 'failed', counts: 'failed', line: 'panel' },
    { properties: 'had', counts: 'had', line: undefined },
    { properties: 'had', counts: 'failed', line: 'panel' },
  ])('say what is unavailable once at most: properties $properties, counts $counts', async ({ properties, counts, line }) => {
    let broken = counts === 'failed'
    const { queryClient } = await at('?q=paper', {
      ...(properties === 'failed' && { [COLUMNS]: problem(500, 'internal') }),
      [SEARCH]: ({ query }: { query: Query }) => (!query?.facets ? { items: [], offset: 0, limit: 100, total: 0 } : broken ? problem(500, 'internal') : { items: [], offset: 0, limit: 1, total: 0, facets }),
    })
    await openFilters()
    await waitFor(() => expect(panel().queryByText('Loading…')).toBeNull())
    if (counts === 'had, then failed') {
      broken = true
      await act(() => queryClient.refetchQueries({ queryKey: ['search', 'facets'] }))
      expect(queryClient.getQueriesData({ queryKey: ['search', 'facets'] })).toHaveLength(1)
      expect(queryClient.getQueryCache().find({ queryKey: ['search', 'facets'], exact: false })?.state.status).toBe('error')
      // The counts already had stay
      expect(panel().getByRole('checkbox', { name: /^Invoice/ })).toBeTruthy()
    }
    await waitFor(() => expect(panel().queryAllByText(UNAVAILABLE)).toHaveLength(line ? 1 : 0))
    // The address holds no filter by a property, so none is left out
    expect(screen.queryByText(NOT_APPLIED)).toBeNull()
    const group = panel().queryByRole('group', { name: 'Properties' })
    expect(group ? within(group).queryAllByText(UNAVAILABLE) : []).toHaveLength(line === 'section' ? 1 : 0)
  })

  it('stay in the address unsent as their Class is unticked, and go at the next change', async () => {
    const { address, lists } = await at('?q=paper&class=Invoice&p.supplier=A')
    await openFilters()
    expect(await main().findByText('Supplier: A')).toBeTruthy()
    await tick(/^Invoice/)
    await waitFor(() => expect(address()).toBe('?q=paper&p.supplier=A'))
    await waitFor(() => expect(main().queryByText('Supplier: A')).toBeNull())
    await waitFor(() => expect(Object.keys(lists().at(-1)!)).not.toContain('class'))
    expect(Object.keys(lists().at(-1)!)).not.toContain('p.supplier')
    // Ticked again before any other change, it's back
    await tick(/^Invoice/)
    expect(await main().findByText('Supplier: A')).toBeTruthy()
    await tick(/^Invoice/)
    await waitFor(() => expect(main().queryByText('Supplier: A')).toBeNull())
    await tick(/^PDF/)
    await waitFor(() => expect(address()).toBe('?q=paper&type=pdf'))
  })

  it('never go to another search when a text was typed just before running it', async () => {
    const { address, router } = await at('?q=paper')
    await openFilters()
    await waitFor(() => expect(names()).toContain('Notes'))
    await userEvent.click(row('Notes'))
    fireEvent.change(section().getByRole('textbox', { name: 'Notes' }), { target: { value: 'late' } })
    await act(() => router.navigate({ to: '/search', search: { scope: 'documents', q: 'card' } }))
    await pauses()
    expect(address()).toBe('?scope=documents&q=card')
  })

  it('still change after the same search is run again with its scope in the address', async () => {
    const { address, router } = await at('?q=paper')
    await openFilters()
    await act(() => router.navigate({ to: '/search', search: { scope: 'documents', q: 'paper' } }))
    await tick(/^PDF/)
    await waitFor(() => expect(address()).toBe('?scope=documents&q=paper&type=pdf'))
  })

  it.each(['emails', 'all'])('are offered and sent in the %s scope as among documents', async (scope) => {
    const { lists } = await at(`?scope=${scope}&q=paper&class=Invoice&p.supplier=A`)
    await waitFor(() => expect(lists()).toHaveLength(1))
    expect(lists()[0]).toMatchObject({ class: ['Invoice'], 'p.supplier': ['A'] })
    await openFilters()
    await waitFor(() => expect(names()).toEqual(expect.arrayContaining(['Region', 'Notes', 'Sent To'])))
    expect(row('Supplier')).toBeTruthy()
    await userEvent.click(row('Region'))
    await userEvent.click(await section().findByRole('checkbox', { name: /^North/ }))
    await waitFor(() => expect(lists().at(-1)).toMatchObject({ class: ['Invoice'], 'p.supplier': ['A'], 'p.region': ['North'] }))
  })

  it.each(['folders', 'matters', 'clients'])('are in the address alone in the %s scope: never sent, waited for or offered', async (scope) => {
    const { api, address } = await at(`?scope=${scope}&q=paper&p.supplier=A&p.supplier=B&p.notes.none=true`, { [SEARCH]: { items: [], offset: 0, limit: 100, total: 0 } })
    await waitFor(() => expect(api.callsTo(SEARCH)).toHaveLength(1))
    expect(Object.keys(api.callsTo(SEARCH)[0]!.query!).filter((key) => key.startsWith('p.'))).toEqual([])
    expect(api.callsTo(COLUMNS)).toEqual([])
    expect(screen.queryByRole('heading', { name: 'Properties' })).toBeNull()
    expect(address()).toBe(`?scope=${scope}&q=paper&p.supplier=A&p.supplier=B&p.notes.none=true`)
  })
})
