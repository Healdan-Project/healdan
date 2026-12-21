// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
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

  it('moves the focused column down one place', async () => {
    const calls = draw()
    screen.getByRole('checkbox', { name: 'Doc #' }).focus()
    await userEvent.click(screen.getByRole('button', { name: 'Move Down' }))
    expect(calls.onMove).toHaveBeenCalledWith('docNumber', 2)
  })

  it('draws no title, For line or Reset of its own', () => {
    draw()
    expect(screen.queryByRole('heading')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Reset to Default' })).toBeNull()
  })
})
