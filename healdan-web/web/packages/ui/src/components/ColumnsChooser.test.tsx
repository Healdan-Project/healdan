// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { ColumnsChooser } from './ColumnsChooser'
import css from './ColumnsPanel.module.css?raw'

const offered = [
  { id: 'title', name: 'Title' },
  { id: 'docNumber', name: 'Doc #' },
  { id: 'version', name: 'Version' },
  { id: 'author', name: 'Author' },
]

function draw(shown = ['title', 'docNumber', 'version']) {
  const calls = { onShow: vi.fn(), onHide: vi.fn(), onMove: vi.fn() }
  render(<ColumnsChooser offered={offered} shown={shown} {...calls} />)
  return calls
}

describe('ColumnsChooser', () => {
  it('shows a column that is ticked under More Columns', async () => {
    const calls = draw()
    await userEvent.click(screen.getByRole('checkbox', { name: 'Author' }))
    expect(calls.onShow).toHaveBeenCalledWith('author')
  })

  it('hides a shown column that is unticked', async () => {
    const calls = draw()
    await userEvent.click(screen.getByRole('checkbox', { name: 'Doc #' }))
    expect(calls.onHide).toHaveBeenCalledWith('docNumber')
  })

  it("keeps Title's box from changing", async () => {
    const calls = draw()
    await userEvent.click(screen.getByRole('checkbox', { name: 'Title' }))
    expect(calls.onHide).not.toHaveBeenCalled()
    expect(screen.getByRole('checkbox', { name: 'Title' }).getAttribute('aria-readonly')).toBe('true')
  })

  it('moves the focused column down one place, by the Move Down on its row', async () => {
    const calls = draw()
    act(() => screen.getByRole('checkbox', { name: 'Doc #' }).focus())
    const row = screen.getByRole('checkbox', { name: 'Doc #' }).closest('[data-column]') as HTMLElement
    await userEvent.click(within(row).getByRole('button', { name: 'Move Down' }))
    expect(calls.onMove).toHaveBeenCalledWith('docNumber', 2)
  })

  it("chooses a shown column at a click on its name, hiding nothing, and shows one under More Columns (#434)", async () => {
    const calls = draw()
    await userEvent.click(screen.getByText('Version'))
    expect(calls.onHide).not.toHaveBeenCalled()
    expect(document.activeElement).toBe(screen.getByRole('checkbox', { name: 'Version' }))
    expect(screen.getByRole('checkbox', { name: 'Version' }).closest('[data-column]')?.hasAttribute('data-chosen')).toBe(true)
    await userEvent.click(screen.getByText('Author'))
    expect(calls.onShow).toHaveBeenCalledWith('author')
  })

  it('keeps the focus on a column the caller draws in the other section, and takes none it did not have', () => {
    const calls = { onShow: vi.fn(), onHide: vi.fn(), onMove: vi.fn() }
    const chooser = (shown: string[]) => (
      <>
        <button type="button">Elsewhere</button>
        <ColumnsChooser offered={offered} shown={shown} {...calls} />
      </>
    )
    const { rerender } = render(chooser(['title', 'version']))
    act(() => screen.getByRole('checkbox', { name: 'Version' }).focus())
    rerender(chooser(['title']))
    expect(document.activeElement).toBe(screen.getByRole('checkbox', { name: 'Version' }))
    act(() => screen.getByRole('button', { name: 'Elsewhere' }).focus())
    rerender(chooser(['title', 'version']))
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Elsewhere' }))
    act(() => (document.activeElement as HTMLElement).blur())
    rerender(chooser(['title']))
    expect(document.activeElement).toBe(document.body)
  })

  it('names a group in More Columns', async () => {
    const grouped = [...offered, { id: 'p.invoiceno', name: 'Invoice No', group: 'Properties' }, { id: 'p.amount', name: 'Amount', group: 'Properties' }]
    const calls = { onShow: vi.fn(), onHide: vi.fn(), onMove: vi.fn() }
    const { rerender } = render(<ColumnsChooser offered={grouped} shown={['title', 'version']} {...calls} />)
    const more = screen.getByRole('group', { name: 'More Columns' })
    const names = (within_: HTMLElement) => within(within_).getAllByRole('checkbox').map((box) => box.getAttribute('aria-label'))
    expect(names(more)).toEqual(['Doc #', 'Author', 'Invoice No', 'Amount'])
    // One heading, above the group's first column
    expect(within(more).getAllByText('Properties')).toHaveLength(1)
    const group = within(more).getByRole('group', { name: 'Properties' })
    expect(names(group)).toEqual(['Invoice No', 'Amount'])
    expect(group.firstElementChild?.textContent).toBe('Properties')
    // The keys move through the groups as through one list, and a tick shows a column
    act(() => screen.getByRole('checkbox', { name: 'Author' }).focus())
    await userEvent.keyboard('{ArrowDown}')
    expect(document.activeElement).toBe(screen.getByRole('checkbox', { name: 'Invoice No' }))
    await userEvent.keyboard(' ')
    expect(calls.onShow).toHaveBeenCalledWith('p.invoiceno')
    // A shown column is under Shown alone, and a group with none left has no heading
    rerender(<ColumnsChooser offered={grouped} shown={['title', 'p.invoiceno', 'p.amount']} {...calls} />)
    expect(names(screen.getByRole('group', { name: 'Shown' }))).toEqual(['Title', 'Invoice No', 'Amount'])
    expect(screen.queryByText('Properties')).toBeNull()
  })

  it("gathers a group's columns under one heading when they don't follow each other", () => {
    const warnings = vi.spyOn(console, 'error').mockImplementation(() => {})
    const mixed = [
      { id: 'title', name: 'Title' },
      { id: 'p.invoiceno', name: 'Invoice No', group: 'Properties' },
      { id: 'version', name: 'Version' },
      { id: 'p.amount', name: 'Amount', group: 'Properties' },
      { id: 'author', name: 'Author' },
    ]
    render(<ColumnsChooser offered={mixed} shown={['title']} onShow={vi.fn()} onHide={vi.fn()} onMove={vi.fn()} />)
    const more = screen.getByRole('group', { name: 'More Columns' })
    const names = (within_: HTMLElement) => within(within_).getAllByRole('checkbox').map((box) => box.getAttribute('aria-label'))
    expect(names(more)).toEqual(['Invoice No', 'Amount', 'Version', 'Author'])
    expect(within(more).getAllByText('Properties')).toHaveLength(1)
    expect(names(within(more).getByRole('group', { name: 'Properties' }))).toEqual(['Invoice No', 'Amount'])
    // React says so when two runs share a key
    expect(warnings).not.toHaveBeenCalled()
    warnings.mockRestore()
  })

  it("draws a column's note beside its name, describing its tick box and not naming it", async () => {
    const noted = [...offered, { id: 'p.region', name: 'Region' }, { id: 'p.amount', name: 'Amount', note: 'Invoice, Credit Note' }]
    const chooser = (shown: string[]) => <ColumnsChooser offered={noted} shown={shown} onShow={vi.fn()} onHide={vi.fn()} onMove={vi.fn()} />
    const { container, rerender } = render(chooser(['title', 'version']))
    const row = () => screen.getByRole('checkbox', { name: 'Amount' }).closest('[data-column]') as HTMLElement
    expect(within(row()).getByText('Invoice, Credit Note')).toBeTruthy()
    expect(screen.getByRole('checkbox', { name: 'Amount', description: 'Invoice, Credit Note' })).toBeTruthy()
    expect(screen.getByRole('checkbox', { name: 'Region' }).getAttribute('aria-describedby')).toBeNull()
    await expectNoAxeViolations(container)
    // Shown, it is read before the column's place
    rerender(chooser(['title', 'version', 'p.amount']))
    expect(within(row()).getByText('Invoice, Credit Note')).toBeTruthy()
    expect(screen.getByRole('checkbox', { name: 'Amount', description: 'Invoice, Credit Note 3 of 3' })).toBeTruthy()
  })

  // The same tick boxes with other faces, so everything the keys and a screen reader do in the panel holds on a page
  it('on a page names its lists Shown, in This Order and Available, and draws what each tick box does', async () => {
    const calls = { onShow: vi.fn(), onHide: vi.fn(), onMove: vi.fn() }
    const { container } = render(<ColumnsChooser layout="page" offered={offered} shown={['title', 'docNumber', 'version']} {...calls} />)
    const names = (group: string) => within(screen.getByRole('group', { name: group })).getAllByRole('checkbox').map((box) => box.getAttribute('aria-label'))
    expect(names('Shown, in This Order')).toEqual(['Title', 'Doc #', 'Version'])
    expect(names('Available')).toEqual(['Author'])
    expect(screen.queryByRole('group', { name: 'Shown' })).toBeNull()
    // Title can't be hidden, so its lock has no tooltip that says it can
    const titles = [...container.querySelectorAll('[data-column] label span[title]')].map((face) => face.getAttribute('title')).filter(Boolean)
    expect(titles).toEqual(['Hide Doc #', 'Hide Version', 'Show Author'])
    await userEvent.click(screen.getByTitle('Hide Version'))
    expect(calls.onHide).toHaveBeenCalledWith('version')
    await userEvent.click(screen.getByTitle('Show Author'))
    expect(calls.onShow).toHaveBeenCalledWith('author')
    act(() => screen.getByRole('checkbox', { name: 'Doc #' }).focus())
    await userEvent.click(screen.getByRole('button', { name: 'Move Down' }))
    expect(calls.onMove).toHaveBeenCalledWith('docNumber', 2)
    await expectNoAxeViolations(container)
  })

  it('on a page has no box of its own to scroll, and shows every grip', () => {
    expect(css).toMatch(/\.page \.columns \{[^}]*max-height: none;[^}]*overflow: visible;/)
    expect(css).toMatch(/\.page \.row\[draggable='true'\] \.grip \{\s*visibility: visible;/)
  })

  it('draws no title, For line or Reset of its own', () => {
    draw()
    expect(screen.queryByRole('heading')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Reset to Default' })).toBeNull()
  })
})
