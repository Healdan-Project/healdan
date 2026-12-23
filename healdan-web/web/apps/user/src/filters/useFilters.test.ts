// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createMemoryHistory } from '@tanstack/react-router'
import { describe, expect, it } from 'vitest'
import { createAppRouter } from '../router'
import { zone } from '../test/fakeApi'
import type { PropertyColumn } from './propertyFilters'
import { activeCount, filterParams, filterSearch, noFilters, readFilters } from './useFilters'

const SUPPLIER: PropertyColumn = { id: 'p.supplier', label: 'Supplier', type: 'string', list: true }
const AMOUNT: PropertyColumn = { id: 'p.amount', label: 'Amount', type: 'decimal', list: false }

describe('readFilters', () => {
  it('reads each filter from the address, the repeated ones as lists', () => {
    expect(readFilters({ type: ['pdf', 'word'], author: ['pnair'], class: ['Docs'], client: ['998'], matter: ['998.1'], edited: '7d' })).toEqual({
      ...noFilters,
      type: ['pdf', 'word'],
      author: ['pnair'],
      class: ['Docs'],
      client: ['998'],
      matter: ['998.1'],
      edited: '7d',
    })
  })

  it('takes one value as a list of one, and each value once', () => {
    expect(readFilters({ type: 'pdf', author: ['a', 'a', ''] })).toMatchObject({ type: ['pdf'], author: ['a'] })
  })

  it('leaves out what the API would refuse, so a pasted address never turns a list into an error', () => {
    const read = readFilters({ type: ['pdf', 'folder', 'zip'], client: ['x', '998'], matter: ['998', '998.1'], edited: 'last-week', from: '2026-02-31' })
    expect(read).toEqual({ ...noFilters, type: ['pdf'], client: ['998'], matter: ['998.1'] })
  })

  it('trims each value as the API does, and leaves out a blank one, which it refuses', () => {
    expect(readFilters({ author: [' ', ' pnair '], class: '  ' })).toEqual({ ...noFilters, author: ['pnair'] })
  })

  it('lets a range win over a preset, and drops an end that comes before the start', () => {
    const both = readFilters({ edited: 'today', from: '2026-11-01', to: '2026-11-09' })
    expect(both.edited).toBeUndefined()
    expect(both).toMatchObject({ from: '2026-11-01', to: '2026-11-09' })
    const backwards = readFilters({ from: '2026-11-09', to: '2026-11-01' })
    expect(backwards.from).toBe('2026-11-09')
    expect(backwards.to).toBeUndefined()
  })
})

describe('activeCount and filterParams', () => {
  it('counts each kind of filter once, however many values it has, and the edit date once', () => {
    expect(activeCount(noFilters, [])).toBe(0)
    expect(activeCount({ ...noFilters, type: ['pdf', 'word'], author: ['pnair'], from: '2026-11-01', to: '2026-11-09' }, [])).toBe(3)
  })

  it('counts each property the folder offers once, and none it does not', () => {
    const properties = { 'p.supplier': { values: ['A', 'B'], none: true }, 'p.amount': { min: '1', max: '2' }, 'p.gone': { values: ['x'] } }
    expect(activeCount({ ...noFilters, type: ['pdf'], properties }, [SUPPLIER, AMOUNT])).toBe(3)
  })

  it("sends the properties' filters, which are read only for a folder that offers them", () => {
    const search = { 'p.supplier': ['A', 'B'], 'p.amount.min': '500', 'p.gone': ['x'] }
    expect(filterParams(readFilters(search, [SUPPLIER, AMOUNT]))).toEqual({ 'p.supplier': ['A', 'B'], 'p.amount.min': '500', zone })
    expect(readFilters(search).properties).toEqual({})
  })

  it("gives the API's query, with repeated values as lists and nothing for what is unset", () => {
    expect(filterParams(noFilters)).toEqual({ zone })
    expect(filterParams({ ...noFilters, type: ['pdf', 'word'], from: '2026-11-01' })).toEqual({ type: ['pdf', 'word'], from: '2026-11-01', zone })
    expect(filterSearch({ type: 'pdf', q: 'x' })).toEqual({ type: ['pdf'] })
  })
})

describe('the address', () => {
  async function at(path: string) {
    const router = createAppRouter(createMemoryHistory({ initialEntries: ['/app' + path] }))
    await router.load()
    return router
  }

  it('keeps repeated filters, the selection and the sort through a round trip', async () => {
    const router = await at('/folders/7?type=pdf&type=word&author=pnair&sel=10388&sort=author&order=desc')
    expect(router.state.location.search).toMatchObject({ type: ['pdf', 'word'], author: ['pnair'], sel: '10388', sort: 'author', order: 'desc' })
    // As a filter changes it, where it is: the Trash's sorts aren't a folder's, so a search kept whole is typed for any route
    await router.navigate({ to: '.', search: (prev) => ({ ...prev, from: '2026-11-01' }) })
    expect(router.history.location.search).toBe('?type=pdf&type=word&author=pnair&sel=10388&sort=author&order=desc&from=2026-11-01')
  })

  it("keeps the properties' filters and a sort by a property together, and drops a p. key of no property's form", async () => {
    const router = await at('/folders/7?p.supplier=A&p.supplier=B&p.amount.min=500&p.supplier.none=true&p.Not-One=x&p.amount.colour=red&sort=p.due&order=desc')
    await router.navigate({ to: '.', search: (prev) => ({ ...prev, sel: '10388' }) })
    expect([...new URLSearchParams(router.history.location.search)].sort()).toEqual(
      [['p.supplier', 'A'], ['p.supplier', 'B'], ['p.amount.min', '500'], ['p.supplier.none', 'true'], ['sort', 'p.due'], ['order', 'desc'], ['sel', '10388']].sort(),
    )
  })
})
