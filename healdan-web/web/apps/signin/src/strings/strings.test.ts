// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { signinEnUS, signinPlurals } from './en-US'

// The app's code as text: every .ts and .tsx file but the tests, their helpers and the catalogue itself
const code = Object.entries(import.meta.glob('../**/*.{ts,tsx}', { query: '?raw', import: 'default', eager: true }))
  .filter(([path]) => !/\.test\.tsx?$/.test(path) && !path.includes('/test/') && !path.endsWith('/en-US.ts'))
  .map(([, text]) => text as string)
  .join('\n')

describe("The sign-in page's strings", () => {
  it('are all its own, under signin.', () => {
    expect(Object.keys(signinEnUS).filter((key) => !key.startsWith('signin.'))).toEqual([])
    expect(Object.keys(signinPlurals)).toEqual([])
  })

  it('are all used', () => {
    // The provider sentences are looked up by the code the address gives, so each is named in a case of SignInPage
    expect(Object.keys(signinEnUS).filter((key) => !code.includes(`'${key}'`)).sort()).toEqual([])
  })

  it('never say Ask an administrator, which became Contact an administrator', () => {
    expect(Object.values(signinEnUS).filter((text) => text.includes('Ask an administrator') || text.includes('ask an administrator'))).toEqual([])
  })
})
