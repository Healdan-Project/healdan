// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { QueryClientProvider } from '@tanstack/react-query'
import { renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { expect, it } from 'vitest'
import { createQueryClient } from '../queryClient'
import { ServicesProvider } from '../services'
import { createSignedOut } from '../signedOut'
import { children, fakeApi, zone } from '../test/fakeApi'
import { useFacets } from './useFacets'
import { noFilters } from './useFilters'

it("useFacets asks for the open properties' counts beside the built-in ones, in one request", async () => {
  const api = fakeApi({ 'GET /v1/folders/7/children': { ...children([]), facets: {} } })
  const signedOut = createSignedOut()
  const queryClient = createQueryClient({ retry: false })
  const wrapper = ({ children: inner }: { children: ReactNode }) => (
    <ServicesProvider api={api} signedOut={signedOut}>
      <QueryClientProvider client={queryClient}>{inner}</QueryClientProvider>
    </ServicesProvider>
  )
  const filters = { ...noFilters, properties: { 'p.supplier': { values: ['A'] } } }
  const { rerender } = renderHook((openProperties: string[]) => useFacets({ folderId: 7, filters, openProperties, enabled: true }), { wrapper, initialProps: [] as string[] })
  await waitFor(() => expect(api.calls).toHaveLength(1))
  rerender(['p.supplier', 'p.approver'])
  await waitFor(() => expect(api.calls).toHaveLength(2))
  expect(api.calls.map((call) => call.query)).toEqual([
    { 'p.supplier': ['A'], zone, facets: 'type,author,class', limit: 1 },
    { 'p.supplier': ['A'], zone, facets: 'type,author,class,p.supplier,p.approver', limit: 1 },
  ])
})
