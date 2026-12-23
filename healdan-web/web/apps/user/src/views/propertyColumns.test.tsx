// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { formatDay } from '@healdan/ui'
import { document, folder } from '../test/fakeApi'
import { rowOf, type ListRow } from './listColumns'
import { propertyColumn, type PropertyColumn } from './propertyColumns'
import { isPropertySort } from './useListing'

const invoiceNo: PropertyColumn = { id: 'p.invoiceno', label: 'Invoice No', type: 'string', list: false }
const amount: PropertyColumn = { id: 'p.amount', label: 'Amount', type: 'decimal', list: false }
const copies: PropertyColumn = { id: 'p.copies', label: 'Copies', type: 'integer', list: false }
const paid: PropertyColumn = { id: 'p.paid', label: 'Paid', type: 'boolean', list: false }
const due: PropertyColumn = { id: 'p.due', label: 'Due', type: 'date', list: false }
const approver: PropertyColumn = { id: 'p.approver', label: 'Approver', type: 'user', list: false }
const every = [invoiceNo, amount, copies, paid, due, approver]

const cellOf = (column: PropertyColumn, row: ListRow) => render(<div>{propertyColumn(column).cell(row)}</div>).container.firstElementChild!
const invoice = rowOf(
  document({
    properties: {
      invoiceno: 'INV-0042',
      amount: 1250.5,
      copies: 0,
      paid: false,
      due: '2026-03-04T00:00:00Z',
      approver: { username: 'pnair', displayName: 'Priya Nair' },
    },
  }),
)

describe('propertyColumn', () => {
  it('is named by the label and sorts, a date newest first, a number at the end of its cell', () => {
    expect(propertyColumn(invoiceNo)).toMatchObject({ id: 'p.invoiceno', name: 'Invoice No', allowsSorting: true })
    for (const column of every) {
      const made = propertyColumn(column)
      expect(made.allowsSorting, column.id).toBe(true)
      expect(Boolean(made.newestFirst), column.id).toBe(column === due)
      expect(made.align === 'end', column.id).toBe(column === amount || column === copies)
    }
  })

  it('draws text on one line, the whole of it its tooltip', () => {
    const cell = cellOf(invoiceNo, invoice)
    expect(cell.textContent).toBe('INV-0042')
    expect(cell.firstElementChild?.getAttribute('title')).toBe('INV-0042')
  })

  it('draws a number plain, 0 too', () => {
    expect(cellOf(amount, invoice).textContent).toBe('1250.5')
    expect(cellOf(copies, invoice).textContent).toBe('0')
  })

  it('draws a yes or no as Yes or No', () => {
    expect(cellOf(paid, invoice).textContent).toBe('No')
    expect(cellOf(paid, rowOf(document({ properties: { paid: true } }))).textContent).toBe('Yes')
  })

  it('draws a date as the day it is kept as, whatever the time zone and though it is today', () => {
    expect(cellOf(due, invoice).textContent).toBe(formatDay('2026-03-04'))
    const today = new Date().toISOString().slice(0, 10)
    expect(cellOf(due, rowOf(document({ properties: { due: `${today}T00:00:00Z` } }))).textContent).toBe(formatDay(today))
  })

  it('draws a person by name', () => {
    const cell = cellOf(approver, invoice)
    expect(cell.textContent).toBe('Priya Nair')
    expect(cell.firstElementChild?.getAttribute('title')).toBe('Priya Nair')
  })

  it('is empty for a person sent as null, which the contract does not allow', () => {
    const nobody = document({ properties: JSON.parse('{ "approver": null }') as Record<string, string> })
    expect(cellOf(approver, rowOf(nobody)).textContent).toBe('')
  })

  it('is empty on a folder row, and on a document with no value or no properties', () => {
    for (const column of every) {
      expect(cellOf(column, rowOf(folder())).textContent, column.id).toBe('')
      expect(cellOf(column, rowOf(document({ properties: {} }))).textContent, column.id).toBe('')
      expect(cellOf(column, rowOf(document())).textContent, column.id).toBe('')
    }
    // A property named as something every object has is no value either
    expect(cellOf({ id: 'p.constructor', label: 'Constructor', type: 'string', list: false }, invoice).textContent).toBe('')
  })
})

describe('isPropertySort', () => {
  it("takes a property column's id alone", () => {
    for (const id of ['p.invoiceno', 'p.a1']) expect(isPropertySort(id), id).toBe(true)
    for (const id of ['title', 'p.', 'p.Invoice', 'p.a b', 'p.a.b', 'xp.a', 'p.a\n', '', undefined, null, 7, ['p.a']]) expect(isPropertySort(id), String(id)).toBe(false)
  })
})
