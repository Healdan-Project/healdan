// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, screen, within } from '@testing-library/react'
import type { components } from '@healdan/api'
import type { Routes } from './fakeApi'

type S = components['schemas']

/** The request for the custom properties a search (by its Classes) or a mixed list (every one) offers */
export const COLUMNS = 'GET /v1/properties/columns'

/** A firm's custom properties, one of each type, some limited to Classes */
export const everyProperty: S['PropertyColumn'][] = [
  { id: 'p.region', label: 'Region', type: 'string', list: true },
  { id: 'p.amount', label: 'Amount', type: 'decimal', list: false, classes: ['Invoice', 'Credit Note'] },
  { id: 'p.due', label: 'Due', type: 'date', list: false, classes: ['Invoice'] },
  { id: 'p.paid', label: 'Paid', type: 'boolean', list: false, classes: ['Invoice'] },
  { id: 'p.approver', label: 'Approver', type: 'user', list: false },
]

/** Answers every property to a mixed list's request, and to a search's by Class those of every Class alone */
export const propertyRoutes: Routes = {
  [COLUMNS]: ({ query }: { query?: Record<string, unknown> }): S['OfferedPropertyColumns'] =>
    query?.all === true ? { columns: everyProperty, limited: false } : { columns: everyProperty.filter((one) => !one.classes), limited: true },
}

/** Keeps a layout that shows these columns, for the list's kind */
export function keepShown(kind: string, shown: string[]) {
  window.localStorage.setItem(`healdan.columns.${kind}`, JSON.stringify({ v: 1, shown, widths: {} }))
}

const grid = () => within(screen.getByRole('main')).getByRole('grid')
export const headingOf = (name: string) => within(grid()).getByRole('columnheader', { name: new RegExp(`^${name}`) })
export const headingNames = () => within(grid()).getAllByRole('columnheader').map((one) => one.textContent)
/** The headings whose arrow shows, each with its direction */
export const arrows = () =>
  within(grid())
    .getAllByRole('columnheader')
    .filter((one) => ['ascending', 'descending'].includes(one.getAttribute('aria-sort') ?? ''))
    .map((one) => [one.textContent, one.getAttribute('aria-sort')])
export const sortBy = (name: string) => fireEvent.click(headingOf(name))
/** What each row says in its last column */
export const lastCells = () =>
  within(grid())
    .getAllByRole('row')
    .slice(1)
    .map((row) => within(row).getAllByRole('gridcell').at(-1)!.textContent)
