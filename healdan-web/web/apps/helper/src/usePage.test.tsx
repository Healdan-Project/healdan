// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { renderHook } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { RequestReader } from './bridge'
import { usePage } from './usePage'

afterEach(() => {
  delete window.invokeCSharpAction
  delete window.healdanHelper
})

/** A page's reader of its own, so no other test's page has connected with it */
const readerOf = (): RequestReader<{ n: number }> => ({ read: () => ({ n: 1 }), fromAddress: () => ({ n: 1 }) })

describe('usePage', () => {
  it("connects the page's own bridge once per page load, however often the page is drawn", () => {
    const invoke = vi.fn<(text: string) => void>()
    window.invokeCSharpAction = invoke
    const reader = readerOf()
    renderHook(() => usePage(reader, undefined)).unmount()
    renderHook(() => usePage(reader, undefined)).unmount()
    expect(invoke.mock.calls).toEqual([[JSON.stringify({ type: 'ready', version: 1 })]])
  })

  it('connects nothing of its own when main gave the page its bridge', () => {
    const invoke = vi.fn<(text: string) => void>()
    window.invokeCSharpAction = invoke
    const given = { request: new Promise<{ n: number }>(() => {}), send: vi.fn() }
    renderHook(() => usePage(readerOf(), given)).unmount()
    expect(invoke).not.toHaveBeenCalled()
  })
})
