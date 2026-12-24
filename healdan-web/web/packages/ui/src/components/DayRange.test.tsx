// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, renderHook, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { DayRange, useDayRange, type Days } from './DayRange'

describe('useDayRange', () => {
  it('sends a good range, and keeps one that ends before it starts to itself', () => {
    const send = vi.fn()
    const { result } = renderHook(() => useDayRange({ from: '2026-03-10' }, send))
    act(() => result.current.change({ from: '2026-03-10', to: '2026-03-01' }))
    expect(result.current.draft).toEqual({ from: '2026-03-10', to: '2026-03-01' })
    expect(send).not.toHaveBeenCalled()
    act(() => result.current.change({ from: '2026-03-10', to: '2026-03-31' }))
    expect(send.mock.calls).toEqual([[{ from: '2026-03-10', to: '2026-03-31' }]])
  })

  it('follows a change from outside, and says when that clears it', () => {
    const onCleared = vi.fn()
    const { result, rerender } = renderHook(({ days }: { days: Days }) => useDayRange(days, () => {}, onCleared), { initialProps: { days: { from: '2026-03-10' } as Days } })
    rerender({ days: { from: '2026-04-01' } })
    expect(result.current.draft).toEqual({ from: '2026-04-01', to: undefined })
    expect(onCleared).not.toHaveBeenCalled()
    rerender({ days: {} })
    expect(result.current.draft).toEqual({ from: undefined, to: undefined })
    expect(onCleared).toHaveBeenCalledTimes(1)
  })
})

it('DayRange says under To that the range ends before it starts', () => {
  const { rerender } = render(<DayRange draft={{ from: '2026-03-10', to: '2026-03-31' }} change={() => {}} />)
  expect(screen.getByRole('group', { name: /^From/ })).toBeTruthy()
  expect(screen.queryByText('The end date is before the start date.')).toBeNull()
  rerender(<DayRange draft={{ from: '2026-03-10', to: '2026-03-01' }} change={() => {}} />)
  expect(screen.getByText('The end date is before the start date.')).toBeTruthy()
  // Greyed out, as where something else stands in for the range, it takes nothing and says nothing of it
  rerender(<DayRange draft={{ from: '2026-03-10', to: '2026-03-01' }} change={() => {}} isDisabled />)
  expect(screen.queryByText('The end date is before the start date.')).toBeNull()
  expect(screen.getAllByRole('spinbutton').every((one) => one.getAttribute('aria-disabled') === 'true')).toBe(true)
})
