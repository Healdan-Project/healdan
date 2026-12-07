// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { compareKeys } from '@healdan/shell'
import { resourceKey } from './stuckColumns'

describe('resourceKey', () => {
  it('sorts a document\'s files as their versions do, not as text', () => {
    const resources = ['1.10', '1.10-thumb.png', '1.2', '10.0', '1.9', '2.0']
    const sorted = [...resources].sort((a, b) => compareKeys(resourceKey(a)!, resourceKey(b)!))
    expect(sorted).toEqual(['1.2', '1.9', '1.10', '1.10-thumb.png', '2.0', '10.0'])
  })
})
