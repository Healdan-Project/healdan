// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { FiltersButton } from './FiltersButton'

describe('FiltersButton', () => {
  it('is named Filters, and unpressed, with none in use', () => {
    render(<FiltersButton open={false} active={0} onPress={() => {}} />)
    const button = screen.getByRole('button', { name: 'Filters' })
    expect(button.getAttribute('aria-pressed')).toBe('false')
    // A funnel, its name in its tooltip (web polish spec 5.2)
    expect(button.textContent).toBe('')
    expect(button.querySelector('.tabler-icon-filter')).toBeTruthy()
  })

  it('shows how many are in use, in its badge and its name', () => {
    render(<FiltersButton open active={2} onPress={() => {}} />)
    const button = screen.getByRole('button', { name: 'Filters 2 in Use' })
    expect(button.getAttribute('aria-pressed')).toBe('true')
    expect(button.textContent).toBe('2')
  })

  it('is a funnel named "Filters", its badge counting the filters in use', async () => {
    const user = userEvent.setup()
    render(<FiltersButton open={false} active={3} onPress={() => {}} />)
    const button = screen.getByRole('button', { name: 'Filters 3 in Use' })
    expect(within(button).getByText('3')).toBeTruthy()
    await user.hover(button)
    expect((await screen.findByRole('tooltip', {}, { timeout: 2000 })).textContent).toBe('Filters')
  })

  it('is pressed to open or close the panel', async () => {
    const onPress = vi.fn()
    render(<FiltersButton open={false} active={0} onPress={onPress} />)
    await userEvent.click(screen.getByRole('button', { name: 'Filters' }))
    expect(onPress).toHaveBeenCalledOnce()
  })
})
