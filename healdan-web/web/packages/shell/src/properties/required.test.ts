// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import type { components } from '@healdan/api'
import { missingRequired, withUntickedAsNo } from './required'

type Field = components['schemas']['ProfileField']

function field(over: Partial<Field> & Pick<Field, 'name' | 'label' | 'type'>): Field {
  return { required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, classes: null, ...over }
}

const documentType = field({ name: 'documentType', label: 'Document Type', type: 'string', required: true })
const privileged = field({ name: 'privileged', label: 'Privileged', type: 'boolean', required: true })

describe('required properties', () => {
  it('names the required field with no value', () => {
    expect(missingRequired([documentType], {}).map((f) => f.name)).toEqual(['documentType'])
    expect(missingRequired([documentType], { documentType: 'Memo' })).toEqual([])
  })

  it('gives an unticked required yes-or-no the value No', () => {
    expect(withUntickedAsNo([privileged], {})).toEqual({ privileged: false })
    expect(withUntickedAsNo([privileged], { privileged: true })).toEqual({ privileged: true })
    // One limited to Classes shows that nothing is chosen, so it isn't taken as No
    expect(withUntickedAsNo([{ ...privileged, classes: ['Pleading'] }], {})).toEqual({})
  })
})
