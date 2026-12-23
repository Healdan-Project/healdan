// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it, vi } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { FilterRow } from './FilterRow'

function Row({ summary, summaryMore, onOpenChange = () => {} }: { summary?: string; summaryMore?: string; onOpenChange?: (open: boolean) => void }) {
  const [open, setOpen] = useState(false)
  return (
    <FilterRow
      label="Supplier"
      summary={summary}
      summaryMore={summaryMore}
      open={open}
      onOpenChange={(next) => {
        setOpen(next)
        onOpenChange(next)
      }}
    >
      <input aria-label="Contains" />
    </FilterRow>
  )
}

describe('FilterRow', () => {
  it('is a button that says whether it is open, and draws its control only then', async () => {
    const onOpenChange = vi.fn()
    render(<Row onOpenChange={onOpenChange} />)
    const row = screen.getByRole('button', { name: 'Supplier' })
    expect(row.getAttribute('aria-expanded')).toBe('false')
    expect(screen.queryByRole('textbox')).toBeNull()

    await userEvent.click(row)
    expect(onOpenChange).toHaveBeenLastCalledWith(true)
    expect(row.getAttribute('aria-expanded')).toBe('true')
    const control = screen.getByRole('textbox', { name: 'Contains' })
    expect(document.getElementById(row.getAttribute('aria-controls') ?? '')?.contains(control)).toBe(true)

    await userEvent.keyboard('{Enter}')
    expect(onOpenChange).toHaveBeenLastCalledWith(false)
    expect(row.getAttribute('aria-expanded')).toBe('false')
    expect(row.getAttribute('aria-controls')).toBeNull()
    expect(screen.queryByRole('textbox')).toBeNull()
  })

  it('says what is set beside its name while closed, and leaves that to the control while open', async () => {
    render(<Row summary="Northgate Paper +2" />)
    const row = screen.getByRole('button', { name: 'Supplier Northgate Paper +2' })
    expect(screen.getByText('Northgate Paper +2')).toBeTruthy()
    await userEvent.click(row)
    expect(screen.queryByText('Northgate Paper +2')).toBeNull()
    expect(screen.getByRole('button', { name: 'Supplier' })).toBe(row)
  })

  it('keeps "+2" apart from the words before it, so a long summary cut short still shows it', async () => {
    render(<Row summary="Northgate Paper and Packaging" summaryMore="+2" />)
    const row = screen.getByRole('button', { name: 'Supplier Northgate Paper and Packaging +2' })
    expect(screen.getByText('+2').className).toBe('filterRowMore')
    expect(screen.getByText('Northgate Paper and Packaging').className).toBe('filterRowSummary')
    await userEvent.click(row)
    expect(screen.queryByText('+2')).toBeNull()
  })

  it('gives the name the whole row unless a summary stands beside it', async () => {
    const { rerender } = render(<Row />)
    expect(screen.getByText('Supplier').className).toBe('filterRowLabel')
    rerender(<Row summary="At least 500" />)
    expect(screen.getByText('Supplier').className).toContain('filterRowLabelBeside')
    await userEvent.click(screen.getByRole('button'))
    expect(screen.getByText('Supplier').className).toBe('filterRowLabel')
  })

  it('has a quiet note beside its name, open or closed, apart from what is set', async () => {
    const { rerender } = render(
      <FilterRow label="Supplier" labelNote="Invoices, Letters" summary="Northgate Paper" summaryMore="+2" open={false} onOpenChange={() => {}}>
        <input aria-label="Contains" />
      </FilterRow>,
    )
    expect(screen.getByRole('button', { name: 'Supplier Invoices, Letters Northgate Paper +2' })).toBeTruthy()
    expect(screen.getByText('Invoices, Letters').className).toBe('filterRowLabelNote')
    expect(screen.getByText('Northgate Paper').className).toBe('filterRowSummary')
    expect(screen.getByText('+2').className).toBe('filterRowMore')
    rerender(
      <FilterRow label="Supplier" labelNote="Invoices, Letters" summary="Northgate Paper" open onOpenChange={() => {}}>
        <input aria-label="Contains" />
      </FilterRow>,
    )
    expect(screen.getByRole('button', { name: 'Supplier Invoices, Letters' })).toBeTruthy()
  })

  it('passes axe, closed and open', async () => {
    const { container } = render(<Row summary="At least 500" />)
    await expectNoAxeViolations(container)
    await userEvent.click(screen.getByRole('button'))
    await expectNoAxeViolations(container)
  })
})
