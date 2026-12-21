// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { ColumnsChooser } from './ColumnsChooser'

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

  it('draws no title, For line or Reset of its own', () => {
    draw()
    expect(screen.queryByRole('heading')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Reset to Default' })).toBeNull()
  })
})
