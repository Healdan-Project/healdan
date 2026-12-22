// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, renderHook, waitFor } from '@testing-library/react'
import { QueryClientProvider } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { describe, expect, it } from 'vitest'
import { createQueryClient } from '../queryClient'
import { ServicesProvider } from '../services'
import { createSignedOut } from '../signedOut'
import { fakeApi, matter } from '../test/fakeApi'
import { useClientMatters } from './useClientMatters'

const all = Array.from({ length: 130 }, (_, at) => matter({ id: at + 1, number: at + 1, display: `7.${at + 1} – Matter ${at + 1}` }))

describe('useClientMatters', () => {
  it('loads 100 matters, then the rest when asked, in their order', async () => {
    const api = fakeApi({
      'GET /v1/clients/7/matters': ({ query }: { query?: Record<string, unknown> }) => {
        const offset = Number(query?.offset)
        const limit = Number(query?.limit)
        return { items: all.slice(offset, offset + limit), offset, limit, total: all.length }
      },
    })
    const client = createQueryClient({ retry: false })
    const wrapper = ({ children }: { children: ReactNode }) => (
      <ServicesProvider api={api} signedOut={createSignedOut()}>
        <QueryClientProvider client={client}>{children}</QueryClientProvider>
      </ServicesProvider>
    )
    const { result } = renderHook(() => useClientMatters(7), { wrapper })
    await waitFor(() => expect(result.current.rows).toHaveLength(100))
    expect(result.current.total).toBe(130)
    act(() => result.current.loadMore?.())
    await waitFor(() => expect(result.current.rows).toHaveLength(130))
    expect(result.current.loadMore).toBeUndefined()
    expect(result.current.rows.map((row) => row.number)).toEqual(all.map((row) => row.number))
    expect(api.calls.map((call) => call.query?.offset)).toEqual([0, 100])
  })
})
