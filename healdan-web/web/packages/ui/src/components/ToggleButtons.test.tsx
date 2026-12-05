// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import '../tokens.css'
import { expectNoAxeViolations } from '../test/axe'
import { ToggleButtons } from './ToggleButtons'
import css from './ToggleButtons.module.css?raw'

const choices = [
  { value: 'mine', label: 'Mine' },
  { value: 'everyone', label: "Everyone's" },
  { value: 'removed', label: 'Removed' },
]

describe('ToggleButtons', () => {
  it('is a named group of radio buttons, the value pressed', async () => {
    const { container } = render(<ToggleButtons label="Show" choices={choices} value="mine" onChange={() => {}} />)
    const group = screen.getByRole('radiogroup', { name: 'Show' })
    expect(within(group).getAllByRole('radio').map((one) => [one.textContent, one.getAttribute('aria-checked')])).toEqual([
      ['Mine', 'true'],
      ["Everyone's", 'false'],
      ['Removed', 'false'],
    ])
    await expectNoAxeViolations(container)
  })

  it('says which was pressed, and nothing when the pressed one is pressed again', () => {
    const onChange = vi.fn()
    render(<ToggleButtons label="Show" choices={choices} value="mine" onChange={onChange} />)
    fireEvent.click(screen.getByRole('radio', { name: 'Removed' }))
    expect(onChange).toHaveBeenCalledWith('removed')
    fireEvent.click(screen.getByRole('radio', { name: 'Mine' }))
    expect(onChange).toHaveBeenCalledTimes(1)
  })

  it('moves between the buttons with the arrow keys, and Space presses one', async () => {
    const onChange = vi.fn()
    render(<ToggleButtons label="Show" choices={choices} value="mine" onChange={onChange} />)
    await userEvent.tab()
    expect(document.activeElement?.textContent).toBe('Mine')
    await userEvent.keyboard('{ArrowRight}')
    expect(document.activeElement?.textContent).toBe("Everyone's")
    await userEvent.keyboard(' ')
    expect(onChange).toHaveBeenCalledWith('everyone')
  })

  it('is one Tab stop, the pressed button, tabbed into from before it or from after it', async () => {
    render(
      <>
        <button type="button">Before</button>
        <ToggleButtons label="Show" choices={choices} value="everyone" onChange={() => {}} />
        <button type="button">After</button>
      </>,
    )
    screen.getByRole('button', { name: 'Before' }).focus()
    await userEvent.tab()
    expect(document.activeElement?.textContent).toBe("Everyone's")
    await userEvent.tab()
    expect(document.activeElement?.textContent).toBe('After')
    await userEvent.tab({ shift: true })
    expect(document.activeElement?.textContent).toBe("Everyone's")
    // The arrows still reach the others, which a click focuses too
    await userEvent.keyboard('{ArrowLeft}')
    expect(document.activeElement?.textContent).toBe('Mine')
    expect(screen.getAllByRole('radio').map((one) => one.tabIndex)).toEqual([-1, 0, -1])
  })

  it('names the selected one in the current text colour', () => {
    render(<ToggleButtons label="Show" choices={choices} value="mine" onChange={() => {}} />)
    expect(getComputedStyle(screen.getByRole('radio', { name: 'Mine' })).color).toBe('rgb(10, 79, 148)')
    expect(getComputedStyle(screen.getByRole('radio', { name: 'Removed' })).color).toBe('rgb(29, 29, 31)')
    const hover = /\.button\[data-hovered\]:not\(\[data-selected\]\)\s*\{([^}]*)\}/.exec(css)?.[1] ?? ''
    expect(hover).toMatch(/background:\s*var\(--hd-hover\)/)
    expect(hover).not.toMatch(/selection-inactive/)
  })
})
