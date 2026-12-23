// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it, vi } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { NumberRange } from './NumberRange'

function Range({ error, minError, onEnter, onChange = () => {} }: { error?: string; minError?: string; onEnter?: () => void; onChange?: (range: { min: string; max: string }) => void }) {
  const [range, setRange] = useState({ min: '', max: '' })
  return (
    <NumberRange
      label="Amount"
      minLabel="At Least"
      maxLabel="At Most"
      min={range.min}
      max={range.max}
      error={error}
      minError={minError}
      onEnter={onEnter}
      onChange={(next) => {
        setRange(next)
        onChange(next)
      }}
    />
  )
}

describe('NumberRange', () => {
  it('is a named group of two decimal fields, and reports each edit with both ends', async () => {
    const onChange = vi.fn()
    render(<Range onChange={onChange} />)
    expect(screen.getByRole('group', { name: 'Amount' })).toBeTruthy()
    const min = screen.getByRole('textbox', { name: 'At Least' }) as HTMLInputElement
    const max = screen.getByRole('textbox', { name: 'At Most' }) as HTMLInputElement
    expect(min.getAttribute('inputmode')).toBe('decimal')
    expect(max.getAttribute('inputmode')).toBe('decimal')

    await userEvent.type(min, '5.')
    expect(onChange.mock.calls).toEqual([[{ min: '5', max: '' }], [{ min: '5.', max: '' }]])
    await userEvent.type(max, '9')
    expect(onChange).toHaveBeenLastCalledWith({ min: '5.', max: '9' })
  })

  it('shows its error under the At Most field, tied to it', () => {
    render(<Range error="At Most is below At Least." />)
    const max = screen.getByRole('textbox', { name: 'At Most' })
    expect(screen.getByText('At Most is below At Least.')).toBeTruthy()
    expect(max.getAttribute('aria-invalid')).toBe('true')
    const described = (max.getAttribute('aria-describedby') ?? '').split(' ').map((id) => document.getElementById(id)?.textContent)
    expect(described.join(' ')).toContain('At Most is below At Least.')
    expect(screen.getByRole('textbox', { name: 'At Least' }).getAttribute('aria-invalid')).toBeNull()
  })

  it('says when Enter is pressed in either field', async () => {
    const onEnter = vi.fn()
    render(<Range onEnter={onEnter} />)
    await userEvent.type(screen.getByRole('textbox', { name: 'At Least' }), '5{Enter}')
    expect(onEnter).toHaveBeenCalledOnce()
    await userEvent.type(screen.getByRole('textbox', { name: 'At Most' }), '9{Enter}')
    expect(onEnter).toHaveBeenCalledTimes(2)
  })

  it('shows what is wrong with the least under its own field', () => {
    render(<Range minError="Enter a number." />)
    expect(screen.getByRole('textbox', { name: 'At Least' }).getAttribute('aria-invalid')).toBe('true')
    expect(screen.getByRole('textbox', { name: 'At Most' }).getAttribute('aria-invalid')).toBeNull()
  })

  it('passes axe', async () => {
    const { container } = render(<Range error="At Most is below At Least." />)
    await expectNoAxeViolations(container)
  })
})
