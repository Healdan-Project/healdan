// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { setLabels, t } from '@healdan/ui'
import { expectNoAxeViolations } from './test/axe'
import { start } from './main'

describe('Starting the app', () => {
  let root: HTMLElement | undefined
  let unmount: (() => void) | undefined

  afterEach(() => {
    act(() => unmount?.())
    unmount = undefined
    root?.remove()
    vi.restoreAllMocks()
    vi.useRealTimers()
    setLabels({ matter: 'Matter', matters: 'Matters' })
  })

  /**
   * A server whose GET /v1/server answers after `ms` with the firm's words, or never; every other request never ends but by
   * an abort, as with a real fetch
   */
  function slowServer(ms?: number) {
    vi.spyOn(globalThis, 'fetch').mockImplementation((input, init) => {
      const signal = init?.signal ?? undefined
      if (ms !== undefined && String(input).endsWith('/api/v1/server')) {
        const info = { labels: { matter: 'Case', matters: 'Cases' } }
        return new Promise<Response>((resolve) => setTimeout(() => resolve(new Response(JSON.stringify(info), { headers: { 'Content-Type': 'application/json' } })), ms))
      }
      return new Promise<Response>((_resolve, reject) => signal?.addEventListener('abort', () => reject(new DOMException('Aborted', 'AbortError'))))
    })
  }

  function startNow(on: HTMLElement): () => boolean {
    let drawn = false
    void start(on, true).then((done) => {
      drawn = true
      unmount = done
    })
    return () => drawn
  }

  it("draws the app with the default words once the server hasn't said what a matter is called within five seconds", async () => {
    vi.useFakeTimers()
    slowServer()
    root = document.body.appendChild(document.createElement('div'))
    const drawn = startNow(root)

    await act(() => vi.advanceTimersByTimeAsync(4_999))
    expect(drawn()).toBe(false)
    await act(() => vi.advanceTimersByTimeAsync(1))
    await act(() => vi.waitFor(() => expect(drawn()).toBe(true)))
    expect(t('matters.title')).toBe('Matters')
    expect(screen.getByRole('banner')).toBeTruthy()
  })

  it('takes the firm\'s words when the server says them after the app was drawn, and draws it again', async () => {
    vi.useFakeTimers()
    slowServer(6_000)
    root = document.body.appendChild(document.createElement('div'))
    const drawn = startNow(root)
    await act(() => vi.advanceTimersByTimeAsync(5_000))
    await act(() => vi.waitFor(() => expect(drawn()).toBe(true)))
    expect(t('matters.title')).toBe('Matters')

    await act(() => vi.advanceTimersByTimeAsync(1_000))
    await act(() => vi.waitFor(() => expect(t('matters.title')).toBe('Cases')))
    expect(screen.getByRole('banner')).toBeTruthy()
  })

  it('draws nothing again when the words come after the app was taken away', async () => {
    vi.useFakeTimers()
    slowServer(6_000)
    root = document.body.appendChild(document.createElement('div'))
    const drawn = startNow(root)
    await act(() => vi.advanceTimersByTimeAsync(5_000))
    await act(() => vi.waitFor(() => expect(drawn()).toBe(true)))
    act(() => unmount?.())
    unmount = undefined

    await act(() => vi.advanceTimersByTimeAsync(1_000))
    await act(() => vi.waitFor(() => expect(t('matters.title')).toBe('Cases')))
    expect(root.childElementCount).toBe(0)
  })

  // At an address that isn't secure (R91), the page offers the same page at the server's secure address (#345)
  describe("at an address that isn't secure", () => {
    const HERE = '/app/doc/48?sel=48#versions'
    beforeEach(() => window.history.pushState({}, '', HERE))
    afterEach(() => window.history.pushState({}, '', '/'))

    /** Answers GET /api/v1/server with `answer`, and fails anything else, which the page mustn't ask */
    const server = (answer: () => Promise<Response>) =>
      vi.spyOn(globalThis, 'fetch').mockImplementation((input) => (String(input) === '/api/v1/server' ? answer() : Promise.reject(new Error(`Asked ${String(input)}`))))
    const info = (secureAddress: unknown) => () => Promise.resolve(new Response(JSON.stringify({ labels: {}, secureAddress }), { headers: { 'Content-Type': 'application/json' } }))

    async function startInsecure() {
      root = document.body.appendChild(document.createElement('div'))
      await act(async () => {
        unmount = await start(root!, false)
      })
    }

    const classic = () => screen.getByRole('link', { name: 'Classic Interface (for administrators)' })

    it('offers the same page at the secure address, which it shows, asking only the public GET /v1/server, without the session', async () => {
      const fetch = server(info('https://healdan.example'))
      await startInsecure()
      expect(screen.getByRole('heading', { level: 1, name: 'Healdan needs a secure address.' })).toBeTruthy()
      expect(screen.getByText("This address starts with http://, which browsers don't protect, so Healdan can't open here.")).toBeTruthy()
      const open = await screen.findByRole('link', { name: 'Open the Secure Address' })
      expect(open.getAttribute('href')).toBe('https://healdan.example/app/doc/48?sel=48#versions')
      expect(screen.getByText('https://healdan.example/app/doc/48?sel=48#versions')).toBeTruthy()
      expect(screen.queryByText(/Contact your administrator/)).toBeNull()
      expect(classic().getAttribute('href')).toBe('/frontend.jsp')
      expect(screen.queryByRole('banner')).toBeNull()
      expect(fetch).toHaveBeenCalled()
      for (const [input, init] of fetch.mock.calls) {
        expect(input).toBe('/api/v1/server')
        expect(init?.credentials).toBe('omit')
      }
      await expectNoAxeViolations(root!)
    })

    it('leaves out a slash at the end of the secure address', async () => {
      server(info('https://healdan.example/'))
      await startInsecure()
      expect((await screen.findByRole('link', { name: 'Open the Secure Address' })).getAttribute('href')).toBe('https://healdan.example/app/doc/48?sel=48#versions')
    })

    for (const [what, answer] of [
      ['has none', info(null)],
      ['gives an http:// one', info('http://healdan.example')],
      ['gives something that is no address', info('healdan.example')],
      ['answers with an error', () => Promise.resolve(new Response('', { status: 500 }))],
      ['cannot be reached', () => Promise.reject(new TypeError('Failed to fetch'))],
    ] as const) {
      it(`asks the person to get it from their administrator when the server ${what}`, async () => {
        server(answer)
        await startInsecure()
        expect(await screen.findByText("Contact your administrator for Healdan's secure address, which starts with https://.")).toBeTruthy()
        expect(screen.queryByRole('link', { name: 'Open the Secure Address' })).toBeNull()
        expect(classic().getAttribute('href')).toBe('/frontend.jsp')
        await expectNoAxeViolations(root!)
      })
    }

    it('shows the message alone until the server answers', async () => {
      server(() => new Promise<Response>(() => {}))
      await startInsecure()
      expect(screen.getByRole('heading', { level: 1, name: 'Healdan needs a secure address.' })).toBeTruthy()
      expect(screen.queryByRole('link', { name: 'Open the Secure Address' })).toBeNull()
      expect(screen.queryByText(/Contact your administrator/)).toBeNull()
      expect(classic()).toBeTruthy()
    })
  })
})
