// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { describe, expect, it, vi } from 'vitest'
import { createQueryClient } from '../queryClient'
import { ServicesProvider } from '../services'
import { createSignedOut } from '../signedOut'
import { fakeApi, problem, type Routes } from '../test/fakeApi'
import type { PropertyColumn } from './propertyFilters'
import { usePropertyColumns } from './usePropertyColumns'

const COLUMNS = 'GET /v1/properties/columns'
const region: PropertyColumn = { id: 'p.region', label: 'Region', type: 'string', list: true }
const supplier: PropertyColumn = { id: 'p.supplier', label: 'Supplier', type: 'string', list: true, classes: ['Invoice'] }

function hook(initial: string[], answer: unknown, enabled = true) {
  const routes: Routes = { [COLUMNS]: answer }
  const api = fakeApi(routes)
  const client = createQueryClient({ retry: false })
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>
      <ServicesProvider api={api} signedOut={createSignedOut()}>
        {children}
      </ServicesProvider>
    </QueryClientProvider>
  )
  const { result, rerender } = renderHook(({ classes }) => usePropertyColumns(classes, enabled), { wrapper, initialProps: { classes: initial } })
  return { api, client, result, tick: (classes: string[]) => rerender({ classes }) }
}

describe('usePropertyColumns', () => {
  it('asks with the Classes in one order, and once for each set of them', async () => {
    const { api, result, tick } = hook([], { columns: [region], limited: true })
    expect(result.current).toEqual({ offered: undefined, shown: [], limited: false, failed: false })
    await waitFor(() => expect(result.current).toEqual({ offered: [region], shown: [region], limited: true, failed: false }))
    for (const classes of [['Letter', 'Invoice'], ['Invoice', 'Letter'], [], ['Letter', 'Invoice']]) {
      tick(classes)
      await waitFor(() => expect(result.current.offered).toBeDefined())
    }
    expect(api.callsTo(COLUMNS).map((call) => call.query)).toEqual([{}, { class: ['Invoice', 'Letter'] }])
  })

  it('asks again for an answer older than 30 seconds, and offers what the server offers now', async () => {
    let columns = [region, supplier]
    const { api, result, tick } = hook(['Invoice'], () => ({ columns, limited: true }))
    await waitFor(() => expect(result.current.offered).toEqual([region, supplier]))
    tick([])
    await waitFor(() => expect(api.callsTo(COLUMNS)).toHaveLength(2))
    // An administrator takes Supplier off the Class
    columns = [region]
    const later = Date.now() + 31_000
    const clock = vi.spyOn(Date, 'now').mockImplementation(() => later)
    try {
      tick(['Invoice'])
      await waitFor(() => expect(result.current.offered).toEqual([region]))
      expect(api.callsTo(COLUMNS)).toHaveLength(3)
    } finally {
      clock.mockRestore()
    }
  })

  it('shows the last answer while the next is asked for, and offers nothing by it', async () => {
    let release: () => void = () => {}
    const gate = new Promise<void>((resolve) => (release = resolve))
    const { result, tick } = hook([], async ({ query }: { query?: Record<string, unknown> }) => {
      if (!query?.class) return { columns: [region], limited: true }
      await gate
      return { columns: [region, supplier], limited: true }
    })
    await waitFor(() => expect(result.current.offered).toEqual([region]))
    tick(['Invoice'])
    expect(result.current).toEqual({ offered: undefined, shown: [region], limited: true, failed: false })
    release()
    await waitFor(() => expect(result.current.offered).toEqual([region, supplier]))
    expect(result.current.shown).toEqual([region, supplier])
  })

  it('offers and shows nothing when the answer cannot be had, and says so', async () => {
    const { result, tick } = hook([], ({ query }: { query?: Record<string, unknown> }) => (query?.class ? problem(500, 'internal') : { columns: [region], limited: true }))
    await waitFor(() => expect(result.current.offered).toEqual([region]))
    tick(['Invoice'])
    await waitFor(() => expect(result.current).toEqual({ offered: [], shown: [], limited: false, failed: true }))
  })

  it('still says so while it is asked for again, until an answer comes', async () => {
    let release: () => void = () => {}
    let gate = Promise.resolve()
    let broken = true
    const hold = () => (gate = new Promise<void>((resolve) => (release = resolve)))
    const { api, client, result, tick } = hook([], async ({ query }: { query?: Record<string, unknown> }) => {
      if (!query?.class) return { columns: [region], limited: true }
      await gate
      if (broken) throw problem(500, 'internal')
      return { columns: [region, supplier], limited: true }
    })
    const none = { offered: [], shown: [], limited: false, failed: true }
    const again = () => act(() => void client.refetchQueries({ queryKey: ['propertyColumns', ['Invoice']] }))
    await waitFor(() => expect(result.current.offered).toEqual([region]))
    tick(['Invoice'])
    await waitFor(() => expect(result.current).toEqual(none))

    for (const next of [true, false]) {
      hold()
      const asked = api.callsTo(COLUMNS).length
      again()
      await waitFor(() => expect(api.callsTo(COLUMNS)).toHaveLength(asked + 1))
      await waitFor(() => expect(client.isFetching()).toBe(1))
      expect(result.current).toEqual(none)
      broken = next
      await act(async () => release())
      await waitFor(() => expect(client.isFetching()).toBe(0))
    }
    await waitFor(() => expect(result.current).toEqual({ offered: [region, supplier], shown: [region, supplier], limited: true, failed: false }))
  })

  it('asks nothing, and waits for nothing, where a search takes no filters', () => {
    const { api, result } = hook([], { columns: [region], limited: true }, false)
    expect(result.current).toEqual({ offered: [], shown: [], limited: false, failed: false })
    expect(api.callsTo(COLUMNS)).toEqual([])
  })
})
