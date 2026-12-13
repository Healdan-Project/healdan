// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { helperEnUS, helperPlurals } from './en-US'

// The app's code as text: every .ts and .tsx file but the tests, their helpers and the catalogue itself
const code = Object.entries(import.meta.glob('../**/*.{ts,tsx}', { query: '?raw', import: 'default', eager: true }))
  .filter(([path]) => !/\.test\.tsx?$/.test(path) && !path.includes('/test/') && !path.endsWith('/en-US.ts'))
  .map(([, text]) => text as string)
  .join('\n')

describe("The helper pages' strings", () => {
  it('are all their own, under helper.', () => {
    expect(Object.keys(helperEnUS).filter((key) => !key.startsWith('helper.'))).toEqual([])
    expect(Object.keys(helperPlurals).filter((key) => !key.startsWith('helper.'))).toEqual([])
  })

  it('are all used', () => {
    expect(Object.keys(helperEnUS).filter((key) => !code.includes(`'${key}'`)).sort()).toEqual([])
    expect(Object.keys(helperPlurals).filter((key) => !code.includes(`'${key}'`)).sort()).toEqual([])
  })
})
