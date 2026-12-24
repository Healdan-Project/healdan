// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { filterKind, isDay, isFilterDay, isFilterNumber, isReversedNumbers, numberProblems, ungrouped, type PropertyColumn } from './filterValues'

const column = (id: string, type: PropertyColumn['type'], list = false): PropertyColumn => ({ id, label: id, type, list })
const every = [
  column('p.supplier', 'string', true),
  column('p.notes', 'string'),
  column('p.approver', 'user'),
  column('p.paid', 'boolean'),
  column('p.amount', 'decimal'),
  column('p.copies', 'integer'),
  column('p.due', 'date'),
]

it('filterKind says which control and parameters a property has', () => {
  expect(every.map(filterKind)).toEqual(['ticks', 'text', 'ticks', 'ticks', 'number', 'number', 'date'])
})

describe('isFilterNumber', () => {
  it.each(['5', '-0.5', '.5', '2000.', ' 7 ', '1'.repeat(30)])('takes %s', (value) => expect(isFilterNumber(value)).toBe(true))
  it.each(['', 'abc', '1e5', '+5', '1,000', '.', '-', '1'.repeat(31)])('refuses %s', (value) => expect(isFilterNumber(value)).toBe(false))
})

describe('isReversedNumbers', () => {
  it('compares exactly, past what a double holds', () => {
    expect(isReversedNumbers('10000000000000000001', '10000000000000000000')).toBe(true)
    expect(isReversedNumbers('9', '10')).toBe(false)
    expect(isReversedNumbers(' -1.5 ', '-2')).toBe(true)
    expect(isReversedNumbers('-1.5', '-1.50')).toBe(false)
  })

  it('is false while either end is missing or no number', () => {
    expect(isReversedNumbers('5', undefined)).toBe(false)
    expect(isReversedNumbers('5', '')).toBe(false)
    expect(isReversedNumbers('5', 'x')).toBe(false)
  })
})

it('ungrouped takes out the commas of a number grouped as Healdan shows it, alone', () => {
  expect(['2,000', '-1,234,567.8', '2,00', 'a,b', '5'].map(ungrouped)).toEqual(['2000', '-1234567.8', '2,00', 'a,b', '5'])
})

it("numberProblems says what is wrong with each end, a blank one being none", () => {
  expect(numberProblems()).toEqual({})
  expect(numberProblems(' ', '2,000')).toEqual({})
  expect(numberProblems('x', '1e5')).toEqual({ min: 'invalid', max: 'invalid' })
  expect(numberProblems('2,000', '1,999')).toEqual({ max: 'reversed' })
})

describe('days', () => {
  it.each(['2026-02-30', '2026-3-1', '12026-01-01', ''])('%s is none', (value) => {
    expect(isDay(value)).toBe(false)
    expect(isFilterDay(value)).toBe(false)
  })

  it('takes the years 0001 to 9999 for a property', () => {
    expect(['0000-01-01', '0001-01-01', '9999-12-31'].map(isFilterDay)).toEqual([false, true, true])
  })
})
