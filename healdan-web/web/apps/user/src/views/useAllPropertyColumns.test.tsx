// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { QueryClientProvider } from '@tanstack/react-query'
import { renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { describe, expect, it } from 'vitest'
import { createQueryClient } from '../queryClient'
import { ServicesProvider } from '../services'
import { createSignedOut } from '../signedOut'
import { settle } from '../test/comeBack'
import { fakeApi, problem, type Routes } from '../test/fakeApi'
import { COLUMNS, everyProperty, propertyRoutes } from '../test/properties'
import { useAllPropertyColumns } from './useAllPropertyColumns'

function hook(routes: Routes, enabled?: boolean) {
  const api = fakeApi(routes)
  const client = createQueryClient({ retry: false })
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>
      <ServicesProvider api={api} signedOut={createSignedOut()}>
        {children}
      </ServicesProvider>
    </QueryClientProvider>
  )
  return { api, client, ...renderHook(({ enabled }) => useAllPropertyColumns(enabled), { wrapper, initialProps: { enabled } as { enabled?: boolean } }) }
}

describe('useAllPropertyColumns', () => {
  it('asks for every property, once', async () => {
    const { api, result, rerender } = hook(propertyRoutes)
    expect(result.current).toBeUndefined()
    await waitFor(() => expect(result.current).toEqual(everyProperty))
    const first = result.current
    rerender({})
    // The same array, so what is made from it is made once
    expect(result.current).toBe(first)
    expect(api.callsTo(COLUMNS).map((call) => call.query)).toEqual([{ all: true }])
  })

  it('is undefined when it failed', async () => {
    const { client, result } = hook({ [COLUMNS]: problem(500, 'internal') })
    await waitFor(() => expect(client.getQueryState(['propertyColumns', { all: true }])?.status).toBe('error'))
    expect(result.current).toBeUndefined()
  })

  it('asks nothing until enabled', async () => {
    const { api, result, rerender } = hook(propertyRoutes, false)
    await settle()
    expect(result.current).toBeUndefined()
    expect(api.callsTo(COLUMNS)).toEqual([])
    rerender({ enabled: true })
    await waitFor(() => expect(result.current).toEqual(everyProperty))
  })
})
