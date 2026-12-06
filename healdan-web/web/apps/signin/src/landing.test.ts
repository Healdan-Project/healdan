// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { goTo } from '@healdan/shell'
import { describe, expect, it, vi } from 'vitest'
import { followLanding } from './landing'

vi.mock('@healdan/shell', () => ({ goTo: vi.fn() }))

describe('Following a landing', () => {
  it.each(['/app/', '/app/doc/12?x=1'])('follows the path %s', (landing) => {
    expect(followLanding(landing)).toBe(true)
    expect(goTo).toHaveBeenCalledWith(landing)
  })

  // A tab or a line break after the first slash is dropped by the browser's URL parser, which then reads `//host`
  it.each(['//evil.example/', '/\\evil.example', '/\t/evil.example/x', '/\r/evil.example/x', '/\n/evil.example/x', '/\t\\evil.example', 'https://evil.example/', 'javascript:alert(1)', '', undefined, 3])('refuses %j', (landing) => {
    vi.mocked(goTo).mockClear()
    expect(followLanding(landing)).toBe(false)
    expect(goTo).not.toHaveBeenCalled()
  })
})
