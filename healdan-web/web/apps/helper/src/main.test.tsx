// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { start } from './main'

afterEach(() => {
  delete window.invokeCSharpAction
  delete window.healdanHelper
  document.body.replaceChildren()
})

/** Starts the pages inside the helper's web view, whose server never says the firm's word for a matter */
async function started(secure: boolean, path: string) {
  const invoke = vi.fn<(text: string) => void>()
  window.invokeCSharpAction = invoke
  vi.mocked(globalThis.fetch).mockImplementation(() => new Promise(() => {}))
  const root = document.body.appendChild(document.createElement('div'))
  // Not awaited: what start gives back comes only once the server answers, which it never does here
  await act(async () => {
    void start(root, secure, path)
  })
  return { invoke, sent: invoke.mock.calls.map(([text]) => JSON.parse(text)) }
}

describe('Starting the pages', () => {
  it("tells the helper the Save page is ready at once, without waiting for the server's word for a matter", async () => {
    const { sent } = await started(true, '/helper/save')
    expect(sent).toEqual([{ type: 'ready', version: 1 }])
  })

  it("tells the helper nothing at an address that isn't secure, or that isn't the Save page's, so it opens its own window", async () => {
    for (const [secure, path] of [
      [false, '/helper/save'],
      [true, '/helper/open'],
    ] as const) {
      const { invoke } = await started(secure, path)
      expect(invoke).not.toHaveBeenCalled()
      document.body.replaceChildren()
    }
  })
})
