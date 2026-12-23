// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, waitFor } from '@testing-library/react'
import { createMemoryHistory, createRootRoute, createRouter, RouterProvider } from '@tanstack/react-router'
import { describe, expect, it } from 'vitest'
import { parseSearch, stringifySearch } from '@healdan/shell'
import type { PropertyColumn } from './propertyFilters'
import { multiFilters, useFilters, type UseFilters, type UseFiltersOptions } from './useFilters'

const columns: PropertyColumn[] = [
  { id: 'p.supplier', label: 'Supplier', type: 'string', list: true },
  { id: 'p.notes', label: 'Notes', type: 'string', list: false },
  { id: 'p.amount', label: 'Amount', type: 'decimal', list: false },
]

/** The hook at an address, in a folder that offers `offered`; undefined is one that hasn't answered yet */
async function at(search: string, offered: PropertyColumn[] | undefined = columns, answered = true, options?: UseFiltersOptions) {
  let latest: UseFilters | undefined
  const router = createRouter({
    routeTree: createRootRoute({
      component: function Probe() {
        latest = useFilters(answered ? offered : undefined, options)
        return null
      },
    }),
    history: createMemoryHistory({ initialEntries: ['/' + search] }),
    parseSearch: (text) => parseSearch(text, multiFilters, /^p\.[a-z0-9]+$/),
    stringifySearch,
  })
  await router.load()
  // The app's router is the registered type; this one has a route of its own
  render(<RouterProvider router={router as never} />)
  await waitFor(() => expect(latest).toBeDefined())
  return { now: () => latest!, address: () => decodeURIComponent(router.history.location.search) }
}

describe('useFilters with properties', () => {
  it("holds and counts the offered properties' filters", async () => {
    const { now } = await at('?type=pdf&p.supplier=A&p.gone=x')
    expect(now().filters.properties).toEqual({ 'p.supplier': { values: ['A'] } })
    expect(now().active).toBe(2)
    expect(now().waiting).toBe(false)
  })

  it('waits for the folder only while the address holds a property filter', async () => {
    const asked = await at('?type=pdf&p.supplier=A', undefined, false)
    expect(asked.now().waiting).toBe(true)
    expect(asked.now().filters.properties).toEqual({})
    expect((await at('?type=pdf', undefined, false)).now().waiting).toBe(false)
  })

  it('changes one property, keeping the others and the rest of the address, and drops one the folder does not offer', async () => {
    const { now, address } = await at('?sort=p.notes&p.supplier=A&p.gone=x&p.amount.min=1')
    act(() => now().change({ properties: { 'p.amount': { max: '9' } } }))
    await waitFor(() => expect(address()).toBe('?sort=p.notes&p.supplier=A&p.amount.max=9'))
    act(() => now().change({ properties: { 'p.supplier': {} } }))
    await waitFor(() => expect(address()).toBe('?sort=p.notes&p.amount.max=9'))
  })

  it('drops an unoffered one with any other change', async () => {
    const { now, address } = await at('?p.gone=x&p.notes=late')
    act(() => now().change({ type: ['pdf'] }))
    await waitFor(() => expect(address()).toBe('?p.notes=late&type=pdf'))
  })

  it('keeps both of two changes made at once', async () => {
    const { now, address } = await at('')
    act(() => {
      now().change({ properties: { 'p.supplier': { values: ['A'] } } })
      now().change({ properties: { 'p.notes': { text: 'late' } } })
    })
    await waitFor(() => expect(address()).toBe('?p.supplier=A&p.notes=late'))
  })

  it('leaves the properties in the address alone until the folder answers', async () => {
    const { now, address } = await at('?p.supplier=A', undefined, false)
    act(() => now().change({ type: ['pdf'] }))
    await waitFor(() => expect(address()).toBe('?p.supplier=A&type=pdf'))
  })

  it('removes one property by its column id, or a built-in filter by its name', async () => {
    const { now, address } = await at('?type=pdf&p.supplier=A&p.supplier.none=true&p.notes=late')
    act(() => now().remove('p.supplier'))
    await waitFor(() => expect(address()).toBe('?type=pdf&p.notes=late'))
    act(() => now().remove('type'))
    await waitFor(() => expect(address()).toBe('?p.notes=late'))
  })

  it('never puts one past the tenth in the place of one that goes', async () => {
    const eleven = Array.from({ length: 11 }, (_, i): PropertyColumn => ({ id: `p.n${i}`, label: `N${i}`, type: 'string', list: true }))
    const { now, address } = await at(`?${eleven.map(({ id }) => `${id}=x`).join('&')}`, eleven)
    expect(now().active).toBe(10)
    act(() => now().remove('p.n0'))
    await waitFor(() => expect(address()).toBe(`?${eleven.slice(1, 10).map(({ id }) => `${id}=x`).join('&')}`))
    expect(now().active).toBe(9)
  })

  it('clears them all', async () => {
    const { now, address } = await at('?sort=title&type=pdf&p.supplier=A&p.amount.min=1&p.gone=x')
    act(() => now().clear())
    await waitFor(() => expect(address()).toBe('?sort=title'))
  })

  it('draws what the last answer offered while the next is asked for, and gives none of it to send', async () => {
    const { now } = await at('?type=pdf&p.supplier=A&p.gone=x', undefined, false, { shown: columns })
    expect(now().waiting).toBe(true)
    expect(now().filters.properties).toEqual({})
    expect(now().drawn.properties).toEqual({ 'p.supplier': { values: ['A'] } })
    expect(now().active).toBe(2)
  })

  it("keeps the address's property filters at any change when what is offered couldn't be had, but for Clear All", async () => {
    const { now, address } = await at('?p.supplier=A&p.gone=x', [], true, { failed: true })
    expect(now().waiting).toBe(false)
    act(() => now().change({ type: ['pdf'] }))
    await waitFor(() => expect(address()).toBe('?p.supplier=A&p.gone=x&type=pdf'))
    act(() => now().remove('type'))
    await waitFor(() => expect(address()).toBe('?p.supplier=A&p.gone=x'))
    act(() => now().clear())
    await waitFor(() => expect(address()).toBe(''))
  })

  it('keeps an unoffered one at a change of Class where the Classes decide what is offered, and drops it at another', async () => {
    const { now, address } = await at('?p.gone=x&p.supplier=A', columns, true, { byClass: true })
    act(() => now().change({ class: ['Invoice'] }))
    await waitFor(() => expect(address()).toBe('?p.gone=x&p.supplier=A&class=Invoice'))
    act(() => now().change({ type: ['pdf'] }))
    await waitFor(() => expect(address()).toBe('?p.supplier=A&class=Invoice&type=pdf'))
  })
})
