// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import { fireEvent } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, onTestFinished, vi } from 'vitest'
import '../tokens.css'
import { Icon } from '../icons'
import { expectNoAxeViolations } from '../test/axe'
import buttonCss from './Button.module.css?raw'
import { Button } from './Button'

describe('Button', () => {
  it('is reachable by Tab and works with Enter and Space', () => {
    const onPress = vi.fn()
    render(<Button onPress={onPress}>Save</Button>)
    const button = screen.getByRole('button', { name: 'Save' })
    button.focus()
    expect(document.activeElement).toBe(button)
    fireEvent.keyDown(button, { key: 'Enter' })
    fireEvent.keyUp(button, { key: 'Enter' })
    expect(onPress).toHaveBeenCalledTimes(1)
    fireEvent.keyDown(button, { key: ' ' })
    fireEvent.keyUp(button, { key: ' ' })
    expect(onPress).toHaveBeenCalledTimes(2)
  })

  it('does nothing when disabled', () => {
    const onPress = vi.fn()
    render(<Button isDisabled onPress={onPress}>Save</Button>)
    fireEvent.click(screen.getByRole('button'))
    expect(onPress).not.toHaveBeenCalled()
  })

  it('while pending keeps the focus and takes no press', () => {
    const onPress = vi.fn()
    render(<Button isPending onPress={onPress}>Save</Button>)
    const pending = screen.getByRole('button', { name: 'Save' })
    pending.focus()
    expect(document.activeElement).toBe(pending)
    fireEvent.keyDown(pending, { key: 'Enter' })
    fireEvent.keyUp(pending, { key: 'Enter' })
    expect(onPress).not.toHaveBeenCalled()
  })

  it('while pending looks as a disabled one does, in each face', () => {
    // The module's rules are in the page (vite.config.ts), so what jsdom applies to each state is compared, not their text.
    // Each colour token gets a value of its own, so a state that took another token would look different.
    const tokens = document.head.appendChild(document.createElement('style'))
    tokens.textContent = `:root { ${['text', 'text-muted', 'line', 'accent-fill', 'accent-on-fill', 'button-secondary', 'button-secondary-line', 'danger-fill', 'danger-on-fill'].map((name, i) => `--hd-${name}: rgb(${i + 1}, 0, 0);`).join(' ')} }`
    onTestFinished(() => tokens.remove())
    const look = (button: HTMLElement) => {
      const style = getComputedStyle(button)
      return { color: style.color, background: style.backgroundColor, border: style.borderColor }
    }
    for (const variant of ['default', 'secondary', 'quiet', 'danger'] as const) {
      const { unmount } = render(
        <>
          <Button variant={variant} aria-label="Enabled">Enabled</Button>
          <Button variant={variant} isDisabled aria-label="Disabled">Disabled</Button>
          <Button variant={variant} isPending aria-label="Pending">Pending</Button>
        </>,
      )
      const [enabled, disabled, pending] = screen.getAllByRole('button')
      expect(look(pending!), variant).toEqual(look(disabled!))
      expect(look(pending!), variant).not.toEqual(look(enabled!))
      unmount()
    }
  })

  it('while pending, with a label of its own, says it is working', async () => {
    const { container } = render(<Button variant="quiet" isPending aria-label="Add to Favorites">★</Button>)
    expect(screen.getByRole('button', { name: 'Add to Favorites Working…' })).toBeTruthy()
    await expectNoAxeViolations(container)
  })

  it('has a quiet face for an icon in a row, named by its label', () => {
    render(<Button variant="quiet" aria-label="Add to Favorites">★</Button>)
    const button = screen.getByRole('button', { name: 'Add to Favorites' })
    expect(button.className).toContain('quiet')
  })

  it('the danger button has its own face', () => {
    render(<Button variant="danger">Release</Button>)
    const button = screen.getByRole('button', { name: 'Release' })
    expect(button.className).toContain('danger')
    expect(button.className).not.toContain('default')
    expect(buttonCss).toMatch(/\.button:not\(\.default\):not\(\.danger\)\[aria-pressed='true'\]/)
  })

  it('the danger button takes its face and text from the danger tokens', () => {
    const tokens = document.head.appendChild(document.createElement('style'))
    tokens.textContent = ':root { --hd-danger-fill: rgb(196, 43, 28); --hd-danger-on-fill: rgb(255, 255, 255); }'
    onTestFinished(() => tokens.remove())
    render(<Button variant="danger">Remove</Button>)
    const button = screen.getByRole('button', { name: 'Remove' })
    expect(getComputedStyle(button).backgroundColor).toBe('rgb(196, 43, 28)')
    expect(getComputedStyle(button).color).toBe('rgb(255, 255, 255)')
  })

  // The edge is read from the stylesheet, as jsdom doesn't resolve a token inside a shadow
  it('gives a secondary and a quiet button the hover fill and edge, and the accent and red ones a darker face', async () => {
    render(
      <>
        <Button>Cancel</Button>
        <Button variant="quiet" aria-label="More">⋯</Button>
        <Button isPending aria-label="Saving">Saving</Button>
        <Button isDisabled>Later</Button>
      </>,
    )
    const face = (name: string) => getComputedStyle(screen.getByRole('button', { name })).backgroundColor
    await userEvent.hover(screen.getByRole('button', { name: 'Cancel' }))
    expect(face('Cancel')).toBe('rgb(245, 249, 253)')
    await userEvent.hover(screen.getByRole('button', { name: 'More' }))
    expect(face('More')).toBe('rgb(245, 249, 253)')
    // A pending or disabled button shows no hover
    await userEvent.hover(screen.getByRole('button', { name: 'Saving Working…' }))
    expect(face('Saving Working…')).toBe('rgb(255, 255, 255)')
    await userEvent.hover(screen.getByRole('button', { name: 'Later' }))
    expect(face('Later')).toBe('rgb(255, 255, 255)')
    const hover = /\.button:not\(\.default\):not\(\.danger\)[^{,]*\[data-hovered\][^{]*\{([^}]*)\}/.exec(buttonCss)?.[1] ?? ''
    expect(hover).toMatch(/background:\s*var\(--hd-hover\)/)
    expect(hover).toMatch(/inset 0 0 0 1px var\(--hd-hover-edge\)/)
    expect(buttonCss).toMatch(/\.button\.default\[data-hovered\][^{]*,\s*\.button\.danger\[data-hovered\][^{]*\{[^}]*filter:\s*brightness\(0\.95\)/)
    // Pressing still darkens more than the hover: a press is a hover too, and the hover's selector outweighs the press's,
    // so the hover leaves a pressed button alone (jsdom doesn't weigh selectors, so it's read from the stylesheet)
    expect(buttonCss).toMatch(/\[data-pressed\][^{]*\{[^}]*brightness\(0\.92\)/)
    for (const kind of ['default', 'danger']) {
      expect(buttonCss).toMatch(new RegExp(`\\.button\\.${kind}\\[data-hovered\\][^,{]*:not\\(\\[data-pressed\\]\\)[^,{]*[,{]`))
    }
  })

  it("draws a secondary button's icon in the accent and its label in the text colour", () => {
    render(
      <>
        <Button><Icon name="download" /> Download</Button>
        <Button isDisabled><Icon name="download" /> Later</Button>
        <Button><Icon name="filePdf" kind="pdf" /> Report</Button>
        <Button variant="quiet" aria-label="More"><Icon name="dots" /></Button>
      </>,
    )
    const icon = (name: string) => getComputedStyle(screen.getByRole('button', { name }).querySelector('svg')!).color
    expect(icon('Download')).toBe('rgb(12, 105, 192)')
    expect(getComputedStyle(screen.getByRole('button', { name: 'Download' })).color).toBe('rgb(29, 29, 31)')
    expect(icon('Later')).toBe('rgb(142, 142, 147)')
    // A kind's icon keeps its kind's colour, and a quiet button's icon the colour of what it sits on
    expect(icon('Report')).toBe('rgb(196, 22, 28)')
    expect(icon('More')).toBe(getComputedStyle(screen.getByRole('button', { name: 'More' })).color)
  })

  it('passes axe', async () => {
    const { container } = render(<><Button>Cancel</Button><Button variant="default">Save</Button><Button variant="danger">Remove</Button><Button variant="quiet" aria-label="More">⋯</Button></>)
    await expectNoAxeViolations(container)
  })
})
