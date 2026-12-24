// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { isScopeSort, recentKinds, scopeIcons, scopeOf, searchScopes } from './scopes'

describe('scopeOf', () => {
  it('is the scope an address names, and Documents for one it names that the API doesn\'t know, or none', () => {
    expect(scopeOf('matters')).toBe('matters')
    expect(scopeOf('emails')).toBe('emails')
    expect(scopeOf('nope')).toBe('documents')
    expect(scopeOf(undefined)).toBe('documents')
  })
})

describe('scopeIcons', () => {
  it('gives each scope, and so each Recent entry, its kind\'s icon; Documents and All take in every kind and have none', () => {
    expect(Object.keys(scopeIcons).sort()).toEqual([...searchScopes].sort())
    expect(scopeIcons).toEqual({
      documents: { name: 'document' },
      emails: { name: 'email', kind: 'email' },
      all: { name: 'search' },
      folders: { name: 'folder', kind: 'folder' },
      matters: { name: 'briefcase', kind: 'matter' },
      clients: { name: 'building', kind: 'client' },
    })
    for (const kind of recentKinds) expect(scopeIcons).toHaveProperty([kind])
  })
})

describe('isScopeSort', () => {
  it('takes a property in the scopes that search documents, whichever it is, and in no other', () => {
    for (const scope of searchScopes) {
      expect(isScopeSort(scope, 'p.region'), scope).toBe(['documents', 'emails', 'all'].includes(scope))
      expect(isScopeSort(scope, 'p.Not-One'), scope).toBe(false)
    }
    expect(isScopeSort('documents', 'title')).toBe(true)
    expect(isScopeSort('clients', 'title')).toBe(false)
  })
})
