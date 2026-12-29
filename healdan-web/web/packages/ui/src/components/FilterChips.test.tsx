// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { FilterChips } from './FilterChips'
import { FiltersGroup, FiltersPane } from './FiltersPane'

const CHIPS = [{ id: 'store', name: 'Store', text: 'Archive' }, { id: 'open', name: 'Unresolved Only' }, { id: 'client', name: 'Client', text: 'Saltmarsh' }]

function List({ onEmpty }: { onEmpty: () => void }) {
  const [chips, setChips] = useState(CHIPS)
  return <FilterChips chips={chips} onRemove={(id) => setChips(chips.filter((one) => one.id !== id))} onClear={() => setChips([])} onEmpty={onEmpty} />
}

const remove = (name: string) => screen.getByRole('button', { name: `Remove ${name} Filter` })

describe('FilterChips', () => {
  it('says each filter and what it is set to, or its name alone when that says it all', () => {
    render(<List onEmpty={() => {}} />)
    const group = screen.getByRole('group', { name: 'Filters in Use' })
    expect(Array.from(group.querySelectorAll('.filterChip'), (chip) => chip.textContent)).toEqual(['Store: Archive', 'Unresolved Only', 'Client: Saltmarsh'])
  })

  it('gives the focus to the next chip as one goes, else to the one before, else to what onEmpty chooses', async () => {
    const onEmpty = vi.fn()
    render(<List onEmpty={onEmpty} />)
    await userEvent.click(remove('Unresolved Only'))
    expect(document.activeElement).toBe(remove('Client'))
    await userEvent.click(remove('Client'))
    expect(document.activeElement).toBe(remove('Store'))
    expect(onEmpty).not.toHaveBeenCalled()
    await userEvent.click(remove('Store'))
    expect(onEmpty).toHaveBeenCalledOnce()
    expect(screen.queryByRole('group')).toBeNull()
  })

  it('takes them all off with Clear All', async () => {
    const onEmpty = vi.fn()
    render(<List onEmpty={onEmpty} />)
    await userEvent.click(screen.getByRole('button', { name: 'Clear All' }))
    expect(onEmpty).toHaveBeenCalledOnce()
    expect(screen.queryByRole('group')).toBeNull()
  })
})

describe('FiltersPane', () => {
  it('has its heading, the controls given, and a button that closes it', async () => {
    const onClose = vi.fn()
    render(
      <FiltersPane onClose={onClose}>
        <FiltersGroup>Store</FiltersGroup>
      </FiltersPane>,
    )
    expect(screen.getByRole('heading', { level: 2, name: 'Filters' })).toBeTruthy()
    expect(screen.getByText('Store')).toBeTruthy()
    await userEvent.click(screen.getByRole('button', { name: 'Close Filters' }))
    expect(onClose).toHaveBeenCalledOnce()
  })
})
