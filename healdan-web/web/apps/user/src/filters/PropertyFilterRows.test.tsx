// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { components } from '@healdan/api'
import { TYPING_DELAY_MS } from '@healdan/shell'
import { expectNoAxeViolations } from '../test/axe'
import { children, document, folder } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { FiltersPanel, type FiltersPanelProps } from './FiltersPanel'
import { summaryOf } from './PropertyFilterRows'
import { offeredFilters, type PropertyColumn, type PropertyFilterValue } from './propertyFilters'
import { noFilters, type Filters } from './useFilters'
import { useOpenRows } from './useOpenRows'

type S = components['schemas']

const supplier: PropertyColumn = { id: 'p.supplier', label: 'Supplier', type: 'string', list: true }
const approver: PropertyColumn = { id: 'p.approver', label: 'Approver', type: 'user', list: false }
const paid: PropertyColumn = { id: 'p.paid', label: 'Paid', type: 'boolean', list: false }
const notes: PropertyColumn = { id: 'p.notes', label: 'Notes', type: 'string', list: false }
const amount: PropertyColumn = { id: 'p.amount', label: 'Amount', type: 'decimal', list: false }
const due: PropertyColumn = { id: 'p.due', label: 'Due', type: 'date', list: false }
const columns = [supplier, approver, paid, notes, amount, due]

const facets: S['Facets'] = {
  type: [{ value: 'pdf', count: 3 }],
  properties: {
    'p.supplier': { options: [{ value: 'Northgate Paper', count: 18 }, { value: 'Calder Freight', count: 12 }], none: 3 },
    'p.approver': { options: [{ value: 'pnair', displayName: 'Priya Nair', count: 5 }] },
    'p.paid': { options: [{ value: 'no', count: 4 }, { value: 'yes', count: 2 }], none: 1 },
  },
}

type Given = Partial<Omit<FiltersPanelProps, 'filters'>> & { initial?: Record<string, PropertyFilterValue>; offered?: PropertyColumn[] }

/** The panel as a folder's view holds it, its filters kept as the address would keep them */
function Panel({ initial = {}, offered = columns, onChange = () => {}, ...rest }: Given) {
  const [filters, setFilters] = useState<Filters>({ ...noFilters, properties: initial })
  const [clears, setClears] = useState(0)
  const rows = useOpenRows(filters.properties, true)
  return (
    <>
      <FiltersPanel
        filters={filters}
        facets={facets}
        context="folder"
        properties={{ columns: offered, open: rows.open, onOpenChange: rows.change, clears }}
        onClose={() => {}}
        onChange={(patch) => {
          setFilters((prev) => ({ ...prev, ...patch, properties: offeredFilters({ ...prev.properties, ...patch.properties }, offered) }))
          onChange(patch)
        }}
        {...rest}
      />
      <button onClick={() => setFilters(noFilters)}>Clear</button>
      <button
        onClick={() => {
          setFilters(noFilters)
          setClears((count) => count + 1)
        }}
      >
        Clear All
      </button>
    </>
  )
}

const section = () => within(screen.getByRole('group', { name: 'Properties' }))
const row = (name: string) => section().getByRole('button', { name: new RegExp(`^${name}`) })
const checks = (name: string) => within(screen.getByRole('group', { name })).getAllByRole('checkbox').map((one) => one.getAttribute('aria-label'))

describe("the panel's properties", () => {
  it('are a heading and a row for each, in order, only where there are some', () => {
    const { rerender } = render(<Panel />)
    expect(screen.getByRole('heading', { name: 'Properties' })).toBeTruthy()
    expect(section().getAllByRole('button').map((one) => one.textContent?.trim())).toEqual(['Supplier', 'Approver', 'Paid', 'Notes', 'Amount', 'Due'])
    rerender(<Panel offered={[]} />)
    expect(screen.queryByRole('heading', { name: 'Properties' })).toBeNull()
    rerender(<Panel context="search" />)
    expect(screen.getByRole('heading', { name: 'Properties' })).toBeTruthy()
    rerender(<Panel properties={undefined} />)
    expect(screen.queryByRole('heading', { name: 'Properties' })).toBeNull()
  })

  it('start open with a filter set, and say it in short once closed', async () => {
    render(<Panel initial={{ 'p.supplier': { values: ['Northgate Paper', 'Calder Freight'], none: true } }} />)
    expect(row('Supplier').getAttribute('aria-expanded')).toBe('true')
    expect(row('Notes').getAttribute('aria-expanded')).toBe('false')
    await userEvent.click(row('Supplier'))
    expect(row('Supplier').getAttribute('aria-expanded')).toBe('false')
    expect(section().getByRole('button', { name: 'Supplier Northgate Paper +2' })).toBeTruthy()
  })

  it('keep a row open when its last tick goes', async () => {
    render(<Panel initial={{ 'p.supplier': { values: ['Calder Freight'] } }} />)
    await userEvent.click(screen.getByRole('checkbox', { name: 'Calder Freight, 12' }))
    expect(row('Supplier').getAttribute('aria-expanded')).toBe('true')
  })

  it('tick a value and None, with their counts, naming the property once on the page', async () => {
    const onChange = vi.fn()
    render(<Panel onChange={onChange} />)
    await userEvent.click(row('Supplier'))
    expect(checks('Supplier')).toEqual(['Northgate Paper, 18', 'Calder Freight, 12', 'None, 3'])
    expect(screen.getAllByText('Supplier').filter((one) => one.className !== 'hidden')).toHaveLength(1)
    await userEvent.click(screen.getByRole('checkbox', { name: 'Northgate Paper, 18' }))
    expect(onChange).toHaveBeenLastCalledWith({ properties: { 'p.supplier': { values: ['Northgate Paper'] } } })
    await userEvent.click(screen.getByRole('checkbox', { name: 'None, 3' }))
    expect(onChange).toHaveBeenLastCalledWith({ properties: { 'p.supplier': { values: ['Northgate Paper'], none: true } } })
    await userEvent.click(screen.getByRole('checkbox', { name: 'Northgate Paper, 18' }))
    expect(onChange).toHaveBeenLastCalledWith({ properties: { 'p.supplier': { none: true } } })
    await userEvent.click(screen.getByRole('checkbox', { name: 'None, 3' }))
    expect(onChange).toHaveBeenLastCalledWith({ properties: { 'p.supplier': {} } })
  })

  it('show people by name, and a Yes or No by its words', async () => {
    const onChange = vi.fn()
    render(<Panel onChange={onChange} />)
    await userEvent.click(row('Approver'))
    expect(checks('Approver')).toEqual(['Priya Nair, 5'])
    await userEvent.click(row('Paid'))
    expect(checks('Paid')).toEqual(['Yes, 2', 'No, 4', 'None, 1'])
    await userEvent.click(screen.getByRole('checkbox', { name: 'Yes, 2' }))
    expect(onChange).toHaveBeenLastCalledWith({ properties: { 'p.paid': { values: ['yes'] } } })
  })

  it('show Yes, then No, then None, whatever their counts, a ticked Yes that none has among them', () => {
    const counted = (paid: NonNullable<S['Facets']['properties']>[string]) => ({ ...facets, properties: { 'p.paid': paid } })
    const initial = { 'p.paid': { values: ['yes'] } }
    const { rerender } = render(<Panel initial={initial} facets={counted({ options: [{ value: 'no', count: 4 }, { value: 'yes', count: 2 }], none: 9 })} />)
    expect(checks('Paid')).toEqual(['Yes, 2', 'No, 4', 'None, 9'])
    rerender(<Panel initial={initial} facets={counted({ options: [{ value: 'yes', count: 5 }, { value: 'no', count: 4 }] })} />)
    expect(checks('Paid')).toEqual(['Yes, 5', 'No, 4'])
    rerender(<Panel initial={initial} facets={counted({ options: [{ value: 'no', count: 4 }], none: 9 })} />)
    expect(checks('Paid')).toEqual(['Yes, 0', 'No, 4', 'None, 9'])
  })

  it("keep a ticked value, and None, that the counts don't offer", () => {
    render(<Panel initial={{ 'p.supplier': { values: ['Gone Ltd'] }, 'p.approver': { none: true } }} />)
    expect(checks('Supplier')).toEqual(['Northgate Paper, 18', 'Calder Freight, 12', 'Gone Ltd, 0', 'None, 3'])
    expect(checks('Approver')).toEqual(['Priya Nair, 5', 'None, 0'])
  })

  it("show a ticked value, and None, with no count when partial counts don't offer them, rather than an untrue 0", () => {
    const partial: S['Facets'] = { ...facets, partial: true }
    render(<Panel facets={partial} initial={{ 'p.supplier': { values: ['Gone Ltd'] }, 'p.approver': { none: true } }} />)
    // Named by its label alone, with no count in its name or beside it
    for (const [group, name] of [['Supplier', 'Gone Ltd'], ['Approver', 'None']] as const) {
      const choice = within(screen.getByRole('group', { name: group })).getByRole<HTMLInputElement>('checkbox', { name })
      expect(choice.checked).toBe(true)
    }
    expect(checks('Supplier')).toContain('None, 3')
  })

  it('say Loading… in a row whose counts are being asked for, and that there is nothing to tick when there is not', async () => {
    const { rerender } = render(<Panel facets={{ type: [] }} busy />)
    await userEvent.click(row('Supplier'))
    expect(section().getByText('Loading…')).toBeTruthy()
    rerender(<Panel facets={{ type: [], properties: { 'p.supplier': { options: [] } } }} />)
    expect(section().queryByText('Loading…')).toBeNull()
    expect(section().getByText('No values to choose from.')).toBeTruthy()
  })

  it('take a range of days, and send no reversed one', async () => {
    const onChange = vi.fn()
    render(<Panel onChange={onChange} initial={{ 'p.due': { from: '2026-03-05' } }} />)
    const days = within(screen.getByRole('group', { name: 'Due' }))
    await userEvent.click(within(days.getByRole('group', { name: 'To' })).getByRole('spinbutton', { name: /month/i }))
    await userEvent.keyboard('03012026')
    expect(days.getByText('The end date is before the start date.')).toBeTruthy()
    expect(onChange).not.toHaveBeenCalled()
    await userEvent.click(within(days.getByRole('group', { name: 'To' })).getByRole('spinbutton', { name: /day/i }))
    await userEvent.keyboard('09')
    expect(onChange).toHaveBeenLastCalledWith({ properties: { 'p.due': { from: '2026-03-05', to: '2026-03-09' } } })
    await userEvent.click(row('Due'))
    expect(row('Due').textContent).toContain('Mar 5, 2026 – Mar 9, 2026')
  })

  it('say when ten are set, and offer no control for an eleventh', async () => {
    const eleven = Array.from({ length: 11 }, (_, i): PropertyColumn => ({ id: `p.n${i}`, label: `Note ${i}.`, type: 'string', list: false }))
    const ten = Object.fromEntries(eleven.slice(0, 10).map(({ id }) => [id, { text: 'late' }]))
    render(<Panel offered={eleven} initial={ten} />)
    expect(section().getByText('Filters are set for 10 properties, the most at once.')).toBeTruthy()
    await userEvent.click(row('Note 10\\.'))
    expect(screen.queryByRole('textbox', { name: 'Note 10.' })).toBeNull()
    expect(section().getByText("Remove another property's filter to use this one.")).toBeTruthy()
    // One of the ten can still be changed, and dropping it makes room
    await userEvent.clear(screen.getByRole('textbox', { name: 'Note 0.' }))
    await waitFor(() => expect(screen.getByRole('textbox', { name: 'Note 10.' })).toBeTruthy())
    expect(section().queryByText('Filters are set for 10 properties, the most at once.')).toBeNull()
  })

  it('pass axe', async () => {
    const { container } = render(<Panel initial={{ 'p.supplier': { values: ['Calder Freight'] }, 'p.notes': { text: 'late' }, 'p.amount': { min: '5' }, 'p.due': { from: '2026-03-01' } }} />)
    await expectNoAxeViolations(container)
  })
})

describe('typed filters', () => {
  beforeEach(() => void vi.useFakeTimers())
  afterEach(() => void vi.useRealTimers())

  const field = (name: string) => screen.getByRole<HTMLInputElement>('textbox', { name })
  const type = (name: string, value: string) => fireEvent.change(field(name), { target: { value } })
  const enter = (name: string) => fireEvent.keyDown(field(name), { key: 'Enter' })
  const wait = (ms = TYPING_DELAY_MS) => act(() => vi.advanceTimersByTime(ms))

  it('apply a text once the typing pauses, not at each key', () => {
    const onChange = vi.fn()
    render(<Panel onChange={onChange} />)
    fireEvent.click(row('Notes'))
    expect(field('Notes').getAttribute('placeholder')).toBe('Contains')
    type('Notes', 'l')
    wait(TYPING_DELAY_MS - 1)
    type('Notes', 'late ')
    wait(TYPING_DELAY_MS - 1)
    expect(onChange).not.toHaveBeenCalled()
    wait(1)
    expect(onChange.mock.calls).toEqual([[{ properties: { 'p.notes': { text: 'late' } } }]])
    // What is typed stays as typed
    expect(field('Notes').value).toBe('late ')
    type('Notes', '')
    wait()
    expect(onChange).toHaveBeenLastCalledWith({ properties: { 'p.notes': {} } })
  })

  it('apply at once at Enter, and not again after the pause', () => {
    const onChange = vi.fn()
    render(<Panel onChange={onChange} />)
    fireEvent.click(row('Notes'))
    type('Notes', 'late')
    enter('Notes')
    expect(onChange).toHaveBeenCalledOnce()
    wait()
    fireEvent.click(row('Amount'))
    type('At Least', '500')
    enter('At Least')
    expect(onChange).toHaveBeenLastCalledWith({ properties: { 'p.amount': { min: '500' } } })
    wait()
    expect(onChange).toHaveBeenCalledTimes(2)
  })

  it('apply what was typed just before the row closed', () => {
    const onChange = vi.fn()
    render(<Panel onChange={onChange} />)
    fireEvent.click(row('Notes'))
    type('Notes', 'late')
    fireEvent.click(row('Notes'))
    wait()
    expect(onChange).toHaveBeenLastCalledWith({ properties: { 'p.notes': { text: 'late' } } })
    expect(row('Notes').textContent).toContain('late')
  })

  it('apply what was typed just before the panel closed, once', () => {
    const onChange = vi.fn()
    const { unmount } = render(<Panel onChange={onChange} initial={{ 'p.notes': { text: 'early' }, 'p.amount': { min: '500' } }} />)
    type('Notes', 'late')
    type('At Most', '2,000')
    unmount()
    expect(onChange.mock.calls).toEqual([[{ properties: { 'p.notes': { text: 'late' } } }], [{ properties: { 'p.amount': { min: '500', max: '2000' } } }]])
    wait()
    expect(onChange).toHaveBeenCalledTimes(2)
  })

  it.each([
    ['nothing new', undefined],
    ['no number', 'lots'],
    ['a reversed range', '20'],
  ])('send nothing as the panel closes on %s', (_, max) => {
    const onChange = vi.fn()
    const { unmount } = render(<Panel onChange={onChange} initial={{ 'p.amount': { min: '500' } }} />)
    if (max) type('At Most', max)
    unmount()
    wait()
    expect(onChange).not.toHaveBeenCalled()
  })

  it('show an At Most below At Least as an error, and send nothing until it is put right', () => {
    const onChange = vi.fn()
    render(<Panel onChange={onChange} initial={{ 'p.amount': { min: '500' } }} />)
    type('At Most', '20')
    // Not while it is still being typed
    expect(screen.queryByText('At Most is below At Least.')).toBeNull()
    wait()
    expect(screen.getByText('At Most is below At Least.')).toBeTruthy()
    expect(field('At Most').getAttribute('aria-invalid')).toBe('true')
    expect(onChange).not.toHaveBeenCalled()
    type('At Most', '2,000')
    expect(screen.queryByText('At Most is below At Least.')).toBeNull()
    wait()
    expect(onChange.mock.calls).toEqual([[{ properties: { 'p.amount': { min: '500', max: '2000' } } }]])
  })

  it('say so of what is no number, and send nothing', () => {
    const onChange = vi.fn()
    render(<Panel onChange={onChange} initial={{ 'p.amount': { min: '500' } }} />)
    type('At Least', 'lots')
    wait()
    expect(screen.getByText('Enter a number.')).toBeTruthy()
    expect(field('At Least').getAttribute('aria-invalid')).toBe('true')
    expect(onChange).not.toHaveBeenCalled()
  })

  it('follow the filter when it goes from outside, and what was waiting to be sent goes with it', () => {
    const onChange = vi.fn()
    render(<Panel onChange={onChange} initial={{ 'p.notes': { text: 'late' } }} />)
    type('Notes', 'later')
    fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
    expect(field('Notes').value).toBe('')
    wait()
    expect(onChange).not.toHaveBeenCalled()
  })

  it('go at Clear All with no filter set, a problem and what was waiting to be sent too', () => {
    const onChange = vi.fn()
    const { unmount } = render(<Panel onChange={onChange} />)
    fireEvent.click(row('Amount'))
    type('At Least', 'abc')
    wait()
    expect(screen.getByText('Enter a number.')).toBeTruthy()
    fireEvent.click(row('Notes'))
    type('Notes', 'late')
    fireEvent.click(screen.getByRole('button', { name: 'Clear All' }))
    expect(field('At Least').value).toBe('')
    expect(screen.queryByText('Enter a number.')).toBeNull()
    expect(field('Notes').value).toBe('')
    wait()
    expect(onChange).not.toHaveBeenCalled()
    // The same text again is a new filter
    type('Notes', 'late')
    wait()
    expect(onChange.mock.calls).toEqual([[{ properties: { 'p.notes': { text: 'late' } } }]])
    unmount()
    expect(onChange).toHaveBeenCalledOnce()
  })
})

describe('summaryOf', () => {
  const names = new Map([['pnair', 'Priya Nair']])
  it.each<[PropertyColumn, PropertyFilterValue | undefined, string | undefined]>([
    [supplier, { values: ['Northgate Paper'] }, 'Northgate Paper'],
    [supplier, { values: ['Northgate Paper', 'Calder Freight', 'Gone Ltd'] }, 'Northgate Paper +2'],
    [supplier, { values: ['Northgate Paper'], none: true }, 'Northgate Paper +1'],
    [supplier, { none: true }, 'None'],
    [supplier, {}, undefined],
    [supplier, undefined, undefined],
    [approver, { values: ['pnair'] }, 'Priya Nair'],
    [approver, { values: ['gone'] }, 'gone'],
    [paid, { values: ['yes', 'no'] }, 'Yes +1'],
    [notes, { text: 'late' }, 'late'],
    [amount, { min: '500' }, 'At least 500'],
    [amount, { max: '2000' }, 'At most 2,000'],
    [amount, { min: '500', max: '2000' }, '500 to 2,000'],
    [due, { from: '2026-03-01' }, 'From Mar 1, 2026'],
    [due, { to: '2026-03-09' }, 'Until Mar 9, 2026'],
    [due, { from: '2026-03-01', to: '2026-03-09' }, 'Mar 1, 2026 – Mar 9, 2026'],
  ])('%o %o is %s', (column, value, text) => expect(summaryOf(column, value, names)).toBe(text))
})

describe("a folder's properties", () => {
  const CHILDREN = 'GET /v1/folders/7/children'
  const main = () => within(screen.getByRole('main'))

  /** The folder's page, its list always the one document, with Filters opened */
  async function open(path: string) {
    const rendered = await renderApp(path, {
      'GET /v1/folders/7': folder({ id: 7, name: 'Invoices', propertyColumns: columns }),
      'GET /v1/folders/8': folder({ id: 8, name: 'Receipts', propertyColumns: columns }),
      'GET /v1/folders/8/children': children([]),
      [CHILDREN]: ({ query }: { query?: Record<string, unknown> }) => ({
        ...children([document({ docNumber: 10388, name: 'Invoice.pdf', properties: { approver: { username: 'pnair', displayName: 'Priya Nair' } } })]),
        ...(query?.facets ? { facets } : {}),
      }),
    })
    await userEvent.click(await main().findByRole('button', { name: /^Filters/ }))
    await screen.findByRole('region', { name: 'Filters' })
    const asked = () => rendered.api.callsTo(CHILDREN).map((call) => call.query?.facets).filter(Boolean)
    return { ...rendered, asked }
  }

  it("ask for the open tick lists' counts, and for none of a text's", async () => {
    const { asked } = await open('/folders/7')
    await waitFor(() => expect(asked()).toEqual(['type,author,class']))
    await userEvent.click(row('Notes'))
    await userEvent.click(row('Supplier'))
    expect(await screen.findByRole('checkbox', { name: 'Northgate Paper, 18' })).toBeTruthy()
    expect(asked()).toEqual(['type,author,class', 'type,author,class,p.supplier'])
  })

  it('open those with a filter at once, in one request', async () => {
    const { asked } = await open('/folders/7?p.supplier=Calder%20Freight&p.notes=late')
    await waitFor(() => expect(asked()).toEqual(['type,author,class,p.supplier']))
    expect(row('Supplier').getAttribute('aria-expanded')).toBe('true')
    expect(row('Notes').getAttribute('aria-expanded')).toBe('true')
  })

  it('are chips, counted once each, dropped by their × or all by Clear All', async () => {
    const { router } = await open('/folders/7?p.supplier=Calder%20Freight&p.supplier.none=true&p.approver=pnair')
    expect(await main().findByText('Supplier: Calder Freight +1')).toBeTruthy()
    expect(await main().findByText('Approver: Priya Nair')).toBeTruthy()
    expect(main().getByRole('button', { name: 'Filters 2 in Use' })).toBeTruthy()
    await userEvent.click(main().getByRole('button', { name: 'Remove Supplier Filter' }))
    await waitFor(() => expect(router.history.location.search).toBe('?p.approver=pnair'))
    await userEvent.click(main().getByRole('button', { name: 'Clear All' }))
    await waitFor(() => expect(router.history.location.search).toBe(''))
    expect(main().getByRole('button', { name: 'Filters' })).toBeTruthy()
  })

  it("empty a number's field that was never sent at Clear All", async () => {
    const { router } = await open('/folders/7?type=pdf')
    await userEvent.click(row('Amount'))
    await userEvent.type(screen.getByRole('textbox', { name: 'At Least' }), 'abc')
    expect(await screen.findByText('Enter a number.')).toBeTruthy()
    await userEvent.click(main().getByRole('button', { name: 'Clear All' }))
    await waitFor(() => expect(router.history.location.search).toBe(''))
    expect(screen.getByRole<HTMLInputElement>('textbox', { name: 'At Least' }).value).toBe('')
    expect(screen.queryByText('Enter a number.')).toBeNull()
  })

  it('put a text typed just before the panel closed in the address', async () => {
    const { router } = await open('/folders/7')
    await userEvent.click(row('Notes'))
    fireEvent.change(screen.getByRole('textbox', { name: 'Notes' }), { target: { value: 'late' } })
    fireEvent.click(screen.getByRole('button', { name: 'Close Filters' }))
    await waitFor(() => expect(router.history.location.search).toBe('?p.notes=late'))
  })

  it("leave another folder's address alone when a text was typed just before going to it", async () => {
    const { router } = await open('/folders/7')
    await userEvent.click(row('Notes'))
    fireEvent.change(screen.getByRole('textbox', { name: 'Notes' }), { target: { value: 'late' } })
    await act(() => router.navigate({ to: '/folders/$id', params: { id: '8' } }))
    await main().findByRole('heading', { name: 'Receipts' })
    await act(() => new Promise((resolve) => setTimeout(resolve, 2 * TYPING_DELAY_MS)))
    expect(router.history.location.href).toBe('/app/folders/8')
  })

  it('change one after another at an address that ends in a slash', async () => {
    const { router } = await open('/folders/7/')
    await userEvent.click(row('Supplier'))
    await userEvent.click(await screen.findByRole('checkbox', { name: 'None, 3' }))
    await waitFor(() => expect(router.history.location.search).toBe('?p.supplier.none=true'))
    await userEvent.click(await screen.findByRole('checkbox', { name: 'Calder Freight, 12' }))
    await waitFor(() => expect(router.history.location.search).toBe('?p.supplier.none=true&p.supplier=Calder+Freight'))
  })

  it('put a tick and a typed text in the address', async () => {
    const { router } = await open('/folders/7')
    await userEvent.click(row('Supplier'))
    await userEvent.click(await screen.findByRole('checkbox', { name: 'None, 3' }))
    await userEvent.click(row('Notes'))
    await userEvent.type(screen.getByRole('textbox', { name: 'Notes' }), 'late{Enter}')
    await waitFor(() => expect(router.history.location.search).toBe('?p.supplier.none=true&p.notes=late'))
    expect(await main().findByText('Notes: late')).toBeTruthy()
  })
})
