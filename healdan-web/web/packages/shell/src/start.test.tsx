// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Api } from '@healdan/api'
import { setLabels, t } from '@healdan/ui'
import { startApp } from './start'

// What each app's main.test.tsx checks through its own start: the insecure page's offer, and the wait for the firm's words.
// Here, which page startApp draws, and that it makes nothing of the app's before it draws the app.
describe('startApp', () => {
  let root: HTMLElement | undefined
  let unmount: (() => void) | undefined

  afterEach(() => {
    act(() => unmount?.())
    unmount = undefined
    root?.remove()
    vi.restoreAllMocks()
    setLabels({ matter: 'Matter', matters: 'Matters' })
  })

  function place(): HTMLElement {
    root = document.createElement('div')
    document.body.append(root)
    return root
  }

  /** An app whose client answers the server's labels at once with the firm's words */
  function app() {
    const get = vi.fn(async () => ({ labels: { matter: 'Case', matters: 'Cases' } }))
    const prepare = vi.fn(() => ({ api: { get } as unknown as Api, app: () => <p>{`The app, by ${t('filters.matter')}`}</p> }))
    return { get, prepare }
  }

  it("draws the app once the server has given the firm's words, asking them through the app's own client", async () => {
    const { get, prepare } = app()
    await act(async () => void (unmount = await startApp(place(), { secure: true, prepare })))
    expect(get).toHaveBeenCalledWith('/v1/server')
    expect(screen.getByText('The app, by Case')).toBeTruthy()
  })

  it("draws `before`'s page in place of the app, at a secure address or not, making none of the app", async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(() => new Promise<Response>(() => {}))
    for (const secure of [true, false]) {
      const { prepare } = app()
      await act(async () => void (unmount = await startApp(place(), { secure, before: () => <p>No access here</p>, prepare })))
      expect(screen.getByText('No access here')).toBeTruthy()
      expect(prepare).not.toHaveBeenCalled()
      act(() => unmount?.())
      root?.remove()
    }
    unmount = undefined
  })

  it("draws the app when `before` gives nothing", async () => {
    const { prepare } = app()
    await act(async () => void (unmount = await startApp(place(), { secure: true, before: () => undefined, prepare })))
    expect(screen.getByText('The app, by Case')).toBeTruthy()
  })

  it("says so at an address that isn't secure, making none of the app", async () => {
    // The page asks the public GET /v1/server for the secure address itself, with a plain fetch
    vi.spyOn(globalThis, 'fetch').mockImplementation(() => new Promise<Response>(() => {}))
    const { prepare } = app()
    await act(async () => void (unmount = await startApp(place(), { secure: false, prepare })))
    expect(screen.getByRole('heading', { level: 1 })).toBeTruthy()
    expect(screen.queryByText(/The app/)).toBeNull()
    expect(prepare).not.toHaveBeenCalled()
  })
})
