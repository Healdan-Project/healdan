// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { comparePropertyValues, propertyKey } from './comparePropertyValues'
import type { PropertyColumn } from './propertyColumns'

const of = (type: PropertyColumn['type']): PropertyColumn => ({ id: 'p.one', label: 'One', type, list: false })
const person = (username: string, displayName: string) => ({ username, displayName })

// The type, the smaller value, then the larger
const ascending: [PropertyColumn['type'], unknown, unknown][] = [
  ['string', 'apple', 'Banana'],
  ['string', 'Apple', 'banana'],
  // Text, not a number
  ['string', '10', '9'],
  ['integer', 9, 10],
  ['integer', -1, 0],
  ['decimal', 9.5, 10.25],
  ['date', '2026-02-01T00:00:00Z', '2026-10-01T00:00:00Z'],
  // The same moment is a tie however it is written, so the earlier moment is smaller though its text isn't
  ['date', '2026-02-01T01:00:00+02:00', '2026-02-01T00:00:00Z'],
  ['boolean', false, true],
  ['user', person('zed', 'ann Archer'), person('abe', 'Bob Baker')],
  ['user', person('abe', ''), person('zed', 'Bob Baker')],
]

describe('comparePropertyValues', () => {
  it.each(ascending)('%s: %j before %j', (type, small, large) => {
    expect(comparePropertyValues(of(type), small, large)).toBeLessThan(0)
    expect(comparePropertyValues(of(type), large, small)).toBeGreaterThan(0)
    expect(comparePropertyValues(of(type), small, small)).toBe(0)
  })

  it('takes text and people the same but for case as equal', () => {
    expect(comparePropertyValues(of('string'), 'North', 'NORTH')).toBe(0)
    expect(comparePropertyValues(of('user'), person('a', 'Ann'), person('b', 'ANN'))).toBe(0)
  })

  it('gives a value of a type the app does not know no key, so it sorts with the empty ones', () => {
    expect(propertyKey(of('colour' as PropertyColumn['type']), 'red')).toBeNull()
  })
})
