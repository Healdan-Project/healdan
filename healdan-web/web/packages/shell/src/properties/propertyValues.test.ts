// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { field } from '../test/details'
import { appliesTo, formClass } from './propertyValues'

describe('appliesTo', () => {
  it('shows a field with no Classes whatever the Class', () => {
    expect(appliesTo(field({ classes: null }), 'Invoice')).toBe(true)
  })

  it("shows a field only when its Classes hold the form's Class", () => {
    expect(appliesTo(field({ classes: ['Invoice', 'Letters'] }), 'Invoice')).toBe(true)
    expect(appliesTo(field({ classes: ['Letters'] }), 'Invoice')).toBe(false)
    // A property left with no Class applies to none
    expect(appliesTo(field({ classes: [] }), 'Invoice')).toBe(false)
  })
})

describe('formClass', () => {
  it("is the Class field's draft, or classWhenBlank while that is blank", () => {
    expect(formClass('Invoice', 'Letters')).toBe('Invoice')
    expect(formClass('', 'Letters')).toBe('Letters')
  })
})
