// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { parseSearch, stringifySearch } from '@healdan/shell'
import { filterKind, offeredFilters, propertyParams, propertySearch, readPropertyFilters, type PropertyColumn } from './propertyFilters'

const column = (id: string, type: PropertyColumn['type'], list = false): PropertyColumn => ({ id, label: id, type, list })
const SUPPLIER = column('p.supplier', 'string', true)
const NOTES = column('p.notes', 'string')
const APPROVER = column('p.approver', 'user')
const PAID = column('p.paid', 'boolean')
const AMOUNT = column('p.amount', 'decimal')
const COPIES = column('p.copies', 'integer')
const DUE = column('p.due', 'date')
const every = [SUPPLIER, NOTES, APPROVER, PAID, AMOUNT, COPIES, DUE]

/** What is sent for an address, in a folder that offers every one of them */
const sent = (search: Record<string, unknown>, columns = every) => propertyParams(offeredFilters(readPropertyFilters(search), columns))

it('filterKind says which control and parameters a property has', () => {
  expect(every.map(filterKind)).toEqual(['ticks', 'text', 'ticks', 'ticks', 'number', 'number', 'date'])
})

describe('the round trip of an address', () => {
  it.each([
    ['?p.supplier=Northgate+Paper&p.supplier=Calder+Freight&p.supplier.none=true', { 'p.supplier': { values: ['Northgate Paper', 'Calder Freight'], none: true } }],
    ['?p.approver=clerk', { 'p.approver': { values: ['clerk'] } }],
    ['?p.approver.none=true', { 'p.approver': { none: true } }],
    ['?p.paid=yes&p.paid=no', { 'p.paid': { values: ['yes', 'no'] } }],
    ['?p.notes=50%25', { 'p.notes': { text: '50%' } }],
    ['?p.amount.min=-.5&p.amount.max=2000.', { 'p.amount': { min: '-.5', max: '2000.' } }],
    ['?p.due.from=2026-03-01&p.due.to=2026-03-31', { 'p.due': { from: '2026-03-01', to: '2026-03-31' } }],
  ])('%s', (address, filters) => {
    const read = offeredFilters(readPropertyFilters(parseSearch(address, [], /^p\.[a-z0-9]+$/)), every)
    expect(read).toEqual(filters)
    expect(stringifySearch(propertyParams(read))).toBe(address)
    // Reading what was read changes nothing
    expect(offeredFilters(read, every)).toEqual(read)
  })
})

describe('readPropertyFilters', () => {
  it("reads only keys of a property's form", () => {
    expect(readPropertyFilters({ 'p.a': 'x', 'p.Not-One': 'x', 'p.': 'x', 'p.a.colour': 'x', 'p.a.min.max': '1', pa: 'x', sort: 'p.a' })).toEqual({ 'p.a': { values: ['x'] } })
  })

  it('trims, and leaves out blanks and repeats', () => {
    expect(readPropertyFilters({ 'p.a': [' x ', 'x', ' ', ''], 'p.b': ' ', 'p.c.min': ' 5 ', 'p.d.none': 'yes' })).toEqual({ 'p.a': { values: ['x'] }, 'p.c': { min: '5' } })
  })

  it("leaves out characters Healdan can't keep, and what the server would strip to nothing", () => {
    expect(readPropertyFilters({ 'p.a': ['\u0000x', '\ud800', '\u001c', 'fine \u{1f600}'] })).toEqual({ 'p.a': { values: ['fine \u{1f600}'] } })
  })
})

describe('offeredFilters', () => {
  it("drops a property the folder doesn't offer", () => {
    expect(sent({ 'p.gone': 'x', 'p.supplier': 'A' })).toEqual({ 'p.supplier': ['A'] })
    expect(sent({ 'p.supplier': 'A' }, [])).toEqual({})
  })

  it('drops the forms the kind does not take', () => {
    expect(sent({ 'p.notes.none': 'true', 'p.supplier.min': '1', 'p.amount': '5', 'p.amount.from': '2026-01-01', 'p.due.max': '5', 'p.due.none': 'true' })).toEqual({})
  })

  it('keeps the first of a Text given twice', () => {
    expect(sent({ 'p.notes': ['one', 'two'] })).toEqual({ 'p.notes': 'one' })
  })

  it('drops a Text over 200 characters, counted as the server does', () => {
    expect(sent({ 'p.notes': 'a'.repeat(201) })).toEqual({})
    expect(sent({ 'p.notes': '\u{1f600}'.repeat(200) })).toEqual({ 'p.notes': '\u{1f600}'.repeat(200) })
  })

  it('takes only yes and no for a Yes or No', () => {
    expect(sent({ 'p.paid': ['yes', 'Yes', 'true', 'no'] })).toEqual({ 'p.paid': ['yes', 'no'] })
  })

  it.each(['abc', '1e5', '+5', '1,000', '.', '-', '1'.repeat(31)])('drops the number %s', (min) => {
    expect(sent({ 'p.amount.min': min })).toEqual({})
  })

  it.each(['2026-02-30', '0000-01-01', '2026-3-1', '12026-01-01'])('drops the day %s', (from) => {
    expect(sent({ 'p.due.from': from })).toEqual({})
  })

  it('drops the end of a range that comes before its start', () => {
    expect(sent({ 'p.amount.min': '9', 'p.amount.max': '10' })).toEqual({ 'p.amount.min': '9', 'p.amount.max': '10' })
    expect(sent({ 'p.amount.min': '10', 'p.amount.max': '9' })).toEqual({ 'p.amount.min': '10' })
    expect(sent({ 'p.amount.min': '-1.5', 'p.amount.max': '-1.50' })).toEqual({ 'p.amount.min': '-1.5', 'p.amount.max': '-1.50' })
    expect(sent({ 'p.amount.min': '-1.5', 'p.amount.max': '-2' })).toEqual({ 'p.amount.min': '-1.5' })
    // One apart, past what a double holds
    expect(sent({ 'p.copies.min': '10000000000000000001', 'p.copies.max': '10000000000000000000' })).toEqual({ 'p.copies.min': '10000000000000000001' })
    expect(sent({ 'p.due.from': '2026-03-31', 'p.due.to': '2026-03-01' })).toEqual({ 'p.due.from': '2026-03-31' })
  })

  it('takes ten properties, not counting those left out', () => {
    const columns = Array.from({ length: 11 }, (_, i) => column(`p.n${i}`, 'string', true))
    const search = Object.fromEntries([['p.gone', 'x'], ...columns.map(({ id }) => [id, 'x'])])
    expect(Object.keys(sent(search, columns))).toEqual(columns.slice(0, 10).map(({ id }) => id))
  })
})

it('propertySearch writes the good keys again and unsets the rest, leaving other names alone', () => {
  expect(propertySearch({ 'p.a': [' x '], 'p.b.min': '5', 'p.Not-One': 'x', 'p.a.colour': 'x', sort: 'p.a' })).toEqual({
    'p.a': ['x'],
    'p.b.min': '5',
    'p.Not-One': undefined,
    'p.a.colour': undefined,
  })
})
