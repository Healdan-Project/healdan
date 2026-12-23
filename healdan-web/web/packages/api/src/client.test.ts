// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, apiPath, createApi } from './index'

const fetchMock = vi.fn()

function json(body: unknown, status = 200, type = 'application/json'): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': type } })
}

function headersOf(call: number): Headers {
  const init = fetchMock.mock.calls[call]?.[1] as RequestInit
  return new Headers(init.headers)
}

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
})
afterEach(() => vi.unstubAllGlobals())

describe('createApi', () => {
  it('gets from /api with the session and no client header', async () => {
    fetchMock.mockResolvedValue(json({ id: 1 }))
    const result = await createApi().get('/v1/me')
    expect(result).toEqual({ id: 1 })
    expect(fetchMock.mock.calls[0]?.[0]).toBe('/api/v1/me')
    const init = fetchMock.mock.calls[0]?.[1] as RequestInit
    expect(init.credentials).toBe('same-origin')
    expect(init.method ?? 'GET').toBe('GET')
    expect(headersOf(0).has('X-Healdan-Client')).toBe(false)
  })

  it('hands a signal to fetch, so a request nobody waits for any more can be cancelled', async () => {
    fetchMock.mockImplementation(() => Promise.resolve(json({ matters: [], documents: [] })))
    const controller = new AbortController()
    await createApi().get('/v1/suggest', { q: 'ch' }, { signal: controller.signal })
    expect((fetchMock.mock.calls[0]?.[1] as RequestInit).signal).toBe(controller.signal)
    await createApi().get('/v1/me')
    expect((fetchMock.mock.calls[1]?.[1] as RequestInit).signal).toBeUndefined()
  })

  it('sends JSON with the client header', async () => {
    fetchMock.mockResolvedValue(json({ ok: true }))
    await createApi().send('POST', '/v1/me/favorites', { folderId: 5 })
    const init = fetchMock.mock.calls[0]?.[1] as RequestInit
    expect(init.method).toBe('POST')
    expect(init.credentials).toBe('same-origin')
    expect(init.body).toBe('{"folderId":5}')
    expect(headersOf(0).get('X-Healdan-Client')).toBe('web')
    expect(headersOf(0).get('Content-Type')).toBe('application/json')
  })

  it('send carries a query', async () => {
    fetchMock.mockResolvedValue(json({ docNumber: 5 }))
    await createApi().send('DELETE', '/v1/documents/5/checkout', undefined, { elsewhere: 'mac-1' })
    expect(fetchMock.mock.calls[0]?.[0]).toBe('/api/v1/documents/5/checkout?elsewhere=mac-1')
    expect((fetchMock.mock.calls[0]?.[1] as RequestInit).method).toBe('DELETE')
    expect(headersOf(0).get('X-Healdan-Client')).toBe('web')
  })

  it('sends FormData without a Content-Type of its own', async () => {
    fetchMock.mockResolvedValue(json({}))
    const form = new FormData()
    form.append('file', new Blob(['x']), 'a.txt')
    await createApi().send('POST', '/v1/documents', form)
    const init = fetchMock.mock.calls[0]?.[1] as RequestInit
    expect(init.body).toBe(form)
    expect(headersOf(0).has('Content-Type')).toBe(false)
    expect(headersOf(0).get('X-Healdan-Client')).toBe('web')
  })

  it('repeats array names and leaves undefined out', async () => {
    fetchMock.mockResolvedValue(json([]))
    await createApi().get('/v1/search', { q: 'a b', type: ['pdf', 'docx'], skip: undefined, max: 5 })
    expect(fetchMock.mock.calls[0]?.[0]).toBe('/api/v1/search?q=a+b&type=pdf&type=docx&max=5')
  })

  it('writes a boolean in a query as true or false', async () => {
    fetchMock.mockImplementation(() => Promise.resolve(json([])))
    await createApi().get('/v1/properties/columns', { all: true })
    expect(fetchMock.mock.calls[0]?.[0]).toBe('/api/v1/properties/columns?all=true')
    await createApi().get('/v1/properties/columns', { all: false })
    expect(fetchMock.mock.calls[1]?.[0]).toBe('/api/v1/properties/columns?all=false')
  })

  it('throws ApiError from a problem+json answer', async () => {
    fetchMock.mockResolvedValue(
      json({ type: 'x', title: 'Gone', status: 404, detail: 'No such folder', code: 'not-found' }, 404, 'application/problem+json'),
    )
    const error = await createApi().get('/v1/folders/9').catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 404, code: 'not-found', detail: 'No such folder' })
  })

  it('throws server-error for a non-JSON failure', async () => {
    fetchMock.mockResolvedValue(new Response('<html>Bad gateway</html>', { status: 502, headers: { 'Content-Type': 'text/html' } }))
    const error = await createApi().get('/v1/me').catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 502, code: 'server-error' })
  })

  // The app's signed-out state takes the first, so the client needn't count them
  it('calls onSignedOut on every 401, from reads and changes, and on nothing else', async () => {
    const onSignedOut = vi.fn()
    const api = createApi({ onSignedOut })
    const problem = (status: number, code: string) =>
      json({ status, code, detail: 'x' }, status, 'application/problem+json')
    fetchMock.mockImplementation(() => Promise.resolve(problem(401, 'unauthenticated')))
    const results = await Promise.allSettled([api.get('/v1/a'), api.get('/v1/b'), api.send('DELETE', '/v1/session')])
    expect(results.every((r) => r.status === 'rejected')).toBe(true)
    expect(onSignedOut).toHaveBeenCalledTimes(3)
    fetchMock.mockImplementation(() => Promise.resolve(problem(403, 'web-session-refused')))
    await api.send('POST', '/v1/me/favorites', {}).catch(() => undefined)
    expect(onSignedOut).toHaveBeenCalledTimes(3)
  })

  it('resolves undefined for 204', async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 204 }))
    expect(await createApi().send('DELETE', '/v1/me/favorites/5')).toBeUndefined()
  })

  it('resolves undefined for a successful answer with no body, such as an empty 202', async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 202, headers: { 'Retry-After': '5' } }))
    expect(await createApi().get('/v1/documents/1/preview')).toBeUndefined()
    fetchMock.mockResolvedValue(new Response('', { status: 200, headers: { 'Content-Type': 'application/json' } }))
    expect(await createApi().get('/v1/me')).toBeUndefined()
  })

  it('throws ApiError for a successful answer that is not JSON', async () => {
    fetchMock.mockResolvedValue(new Response('<html>Welcome</html>', { status: 200, headers: { 'Content-Type': 'text/html' } }))
    const error = await createApi().get('/v1/me').catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 200, code: 'server-error' })
  })

  it('hands back the response itself for a binary answer, with the same sign-out and problem handling', async () => {
    const onSignedOut = vi.fn()
    const api = createApi({ onSignedOut })
    fetchMock.mockResolvedValue(new Response('%PDF', { status: 200, headers: { 'Content-Type': 'application/pdf' } }))
    const pdf = await api.getResponse('/v1/documents/1/preview', { version: '1.0' })
    expect(await pdf.text()).toBe('%PDF')
    expect(fetchMock.mock.calls[0]?.[0]).toBe('/api/v1/documents/1/preview?version=1.0')

    // A 202 has no body and says when to ask again
    fetchMock.mockResolvedValue(new Response(null, { status: 202, headers: { 'Retry-After': '5' } }))
    const pending = await api.getResponse('/v1/documents/1/preview')
    expect(pending.status).toBe(202)
    expect(pending.headers.get('Retry-After')).toBe('5')

    fetchMock.mockResolvedValue(json({ status: 404, code: 'no-preview', detail: 'No preview' }, 404, 'application/problem+json'))
    expect(await api.getResponse('/v1/documents/1/preview').catch((e: unknown) => e)).toMatchObject({ status: 404, code: 'no-preview' })

    fetchMock.mockResolvedValue(json({ status: 401, code: 'unauthorized', detail: 'Sign in' }, 401, 'application/problem+json'))
    await api.getResponse('/v1/documents/1/preview').catch(() => undefined)
    expect(onSignedOut).toHaveBeenCalledTimes(1)
  })

  it('hands a signal to fetch for a binary answer too', async () => {
    fetchMock.mockResolvedValue(new Response('x'))
    const controller = new AbortController()
    await createApi().getResponse('/v1/documents/1/content', undefined, { signal: controller.signal })
    expect((fetchMock.mock.calls[0]?.[1] as RequestInit).signal).toBe(controller.signal)
  })

  it('builds URLs for links and images', () => {
    expect(createApi().url('/v1/documents/1/content', { version: '1.0' })).toBe('/api/v1/documents/1/content?version=1.0')
    expect(createApi().url('/v1/me')).toBe('/api/v1/me')
    expect(createApi({ base: '/x' }).url('/v1/me')).toBe('/x/v1/me')
  })
})

describe('apiPath', () => {
  it('encodes each value it puts in a path, so data can never add a segment or a query', () => {
    expect(apiPath`/v1/folders/${7}/children`).toBe('/v1/folders/7/children')
    expect(apiPath`/v1/folders/${'1/../2?x=1#y'}/children`).toBe('/v1/folders/1%2F..%2F2%3Fx%3D1%23y/children')
    expect(apiPath`/v1/me/matters/${110}`).toBe('/v1/me/matters/110')
  })
})
