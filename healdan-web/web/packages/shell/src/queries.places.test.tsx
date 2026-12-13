// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { renderHook, waitFor, act } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { describe, expect, it } from 'vitest'
import { fakeApiOf, type Routes } from '../../api/src/test/fakeApi'
import { createSignedOut } from './signedOut'
import { ServicesProvider } from './services'
import { createFolder, useFavorite, useFolderContents, useFolderForm } from './index'

const field = { name: 'client', label: 'Client', type: 'string', required: false, editable: false, value: 'Smoke Client', source: null, inheritedFrom: null, overrides: null, options: null }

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

describe('place queries', () => {
  it('asks a folder form once and gives its fields', async () => {
    const { api, wrapper } = setup({ 'GET /v1/folders/11/form': { items: [field], total: 1 } })
    const { result } = renderHook(() => useFolderForm(11), { wrapper })
    await waitFor(() => expect(result.current.data?.items[0]?.label).toBe('Client'))
    expect(api.callsTo('GET /v1/folders/11/form')).toHaveLength(1)
  })

  it('asks no form without a folder', async () => {
    const { api, wrapper } = setup({})
    renderHook(() => useFolderForm(undefined), { wrapper })
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(api.calls).toHaveLength(0)
  })

  it('reads every page of a folder, in the server order', async () => {
    const rows = Array.from({ length: 250 }, (_, i) => (i < 5 ? { type: 'folder', id: i, name: `Folder ${i}` } : { type: 'document', docNumber: i, title: `Doc ${i}` }))
    const { api, wrapper } = setup({
      'GET /v1/folders/11/children': ({ query }: { query?: Record<string, unknown> }) => {
        const offset = Number(query?.offset ?? 0)
        return { items: rows.slice(offset, offset + 200), total: 250, offset }
      },
    })
    const { result } = renderHook(() => useFolderContents(11), { wrapper })
    await waitFor(() => expect(result.current.data).toHaveLength(250))
    expect(api.callsTo('GET /v1/folders/11/children')).toHaveLength(2)
    // Each page carries the browser's time zone, as every list does
    expect(api.callsTo('GET /v1/folders/11/children').every((call) => typeof call.query?.zone === 'string')).toBe(true)
    expect(result.current.data?.[0]).toMatchObject({ type: 'folder', name: 'Folder 0' })
    expect(result.current.data?.[249]).toMatchObject({ type: 'document', title: 'Doc 249' })
  })

  it("stops reading a folder's pages once nothing shows it", async () => {
    let answer: (page: unknown) => void = () => {}
    const { api, wrapper } = setup({
      'GET /v1/folders/11/children': () =>
        new Promise((resolve) => {
          answer = resolve
        }),
    })
    const { unmount } = renderHook(() => useFolderContents(11), { wrapper })
    await waitFor(() => expect(api.callsTo('GET /v1/folders/11/children')).toHaveLength(1))
    unmount()
    answer({ items: Array.from({ length: 200 }, (_, i) => ({ type: 'folder', id: i, name: `Folder ${i}` })), total: 400, offset: 0 })
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(api.callsTo('GET /v1/folders/11/children')).toHaveLength(1)
  })

  it('makes a folder with a post of its parent and name', async () => {
    const { api } = setup({ 'POST /v1/folders': { id: 12, name: 'Drafts' } })
    const made = await createFolder(api, 11, 'Drafts')
    expect(made.name).toBe('Drafts')
    expect(api.callsTo('POST /v1/folders')[0]?.body).toEqual({ parentId: 11, name: 'Drafts' })
  })

  it('stars with a post, then unstars with a delete', async () => {
    let list: unknown[] = []
    const { api, wrapper } = setup({
      'GET /v1/me/favorites': () => ({ items: list, total: list.length }),
      'POST /v1/me/favorites': () => {
        list = [{ id: 5, item: { type: 'folder', id: 11 } }]
        return {}
      },
      'DELETE /v1/me/favorites/5': () => {
        list = []
        return {}
      },
    })
    const { result } = renderHook(() => useFavorite({ folderId: 11 }), { wrapper })
    await waitFor(() => expect(result.current.isUnknown).toBe(false))
    await act(() => result.current.toggle())
    expect(api.callsTo('POST /v1/me/favorites')[0]?.body).toEqual({ folderId: 11 })
    await waitFor(() => expect(result.current.favorite?.id).toBe(5))
    await act(() => result.current.toggle())
    expect(api.callsTo('DELETE /v1/me/favorites/5')).toHaveLength(1)
  })
})
