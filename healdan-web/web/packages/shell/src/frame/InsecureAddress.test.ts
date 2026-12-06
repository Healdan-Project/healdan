// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { pathUnder } from './InsecureAddress'

describe('pathUnder', () => {
  it("keeps the page's path under a secure address at the root", () => {
    expect(pathUnder('https://healdan.example', '/app/doc/5')).toBe('/app/doc/5')
  })

  it("adds the install's path once when the page is already under it", () => {
    expect(pathUnder('https://firm.example/healdan', '/healdan/app/doc/5')).toBe('/app/doc/5')
    expect(pathUnder('https://firm.example/healdan', '/healdan')).toBe('')
  })

  it("keeps a page that isn't under the install's path, as behind a proxy that adds it", () => {
    expect(pathUnder('https://firm.example/healdan', '/app/doc/5')).toBe('/app/doc/5')
    expect(pathUnder('https://firm.example/healdan', '/healdanx/app/')).toBe('/healdanx/app/')
  })
})
