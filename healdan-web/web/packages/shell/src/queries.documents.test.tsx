// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { describe, expect, it } from 'vitest'
import { fakeApiOf, type Routes } from '../../api/src/test/fakeApi'
import { createSignedOut } from './signedOut'
import { ServicesProvider } from './services'
import { shellKeys, useCheckouts, useDocument, useLookup, useRecentDocuments, useVersions } from './index'

function setup(routes: Routes) {
  const api = fakeApiOf(routes)
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <ServicesProvider api={api} signedOut={createSignedOut()}>
        {children}
      </ServicesProvider>
    </QueryClientProvider>
  )
  return { api, wrapper }
}

describe('document queries', () => {
  it('asks the recent documents, or only the emails', async () => {
    const { api, wrapper } = setup({ 'GET /v1/documents/recent': { items: [], total: 0 } })
    const all = renderHook(() => useRecentDocuments(), { wrapper })
    await waitFor(() => expect(all.result.current.data).toBeDefined())
    const emails = renderHook(() => useRecentDocuments('email'), { wrapper })
    await waitFor(() => expect(emails.result.current.data).toBeDefined())
    expect(api.callsTo('GET /v1/documents/recent').map((call) => call.query)).toEqual([undefined, { kind: 'email' }])
    expect(shellKeys.recentEmails).toEqual([...shellKeys.recentDocuments, 'email'])
  })

  it('asks what the person has checked out', async () => {
    const { api, wrapper } = setup({ 'GET /v1/me/checkouts': { items: [], total: 0 } })
    const { result } = renderHook(() => useCheckouts({ live: true }), { wrapper })
    await waitFor(() => expect(result.current.data).toBeDefined())
    expect(api.callsTo('GET /v1/me/checkouts')).toHaveLength(1)
  })

  it("asks a document's versions, a page at a time", async () => {
    const { api, wrapper } = setup({ 'GET /v1/documents/10377/versions': { items: [{ version: '1.0' }], total: 1, offset: 0 } })
    const { result } = renderHook(() => useVersions(10377), { wrapper })
    await waitFor(() => expect(result.current.items).toHaveLength(1))
    expect(api.callsTo('GET /v1/documents/10377/versions')[0]?.query).toMatchObject({ limit: 200, offset: 0 })
    expect(shellKeys.versions(10377)).toEqual(['documents', 10377, 'versions'])
  })

  it("asks nothing for a document, or its versions, without a doc #, as the helper's Open page has none while nothing is chosen", async () => {
    const { api, wrapper } = setup({})
    const document = renderHook(() => useDocument(undefined), { wrapper })
    const versions = renderHook(() => useVersions(undefined), { wrapper })
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(document.result.current.data).toBeUndefined()
    expect(document.result.current.fetchStatus).toBe('idle')
    expect(versions.result.current.items).toBeUndefined()
    expect(api.calls).toEqual([])
  })

  it('looks a typed # up', async () => {
    const { api, wrapper } = setup({ 'GET /v1/lookup': { docNumber: 10377 } })
    const { result } = renderHook(() => useLookup('10377'), { wrapper })
    await waitFor(() => expect(result.current.data).toBeDefined())
    expect(api.callsTo('GET /v1/lookup')[0]?.query).toEqual({ q: '#10377' })
    expect(shellKeys.lookup('10377')).toEqual(['lookup', '10377'])
  })
})
