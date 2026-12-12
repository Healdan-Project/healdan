// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, render, screen, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { IconButton } from '@healdan/ui'
import { expectNoAxeViolations } from '../../../ui/src/test/axe'
import '../../../ui/src/tokens.css'
import { FrameLayout } from './FrameLayout'
import frameCss from './FrameLayout.module.css?raw'
import { NAVIGATION_BUTTON, TopBar, type BrandLinkProps } from './TopBar'
import barCss from './TopBar.module.css?raw'

const white = 'rgb(255, 255, 255)'
// A plain link, as an app gives its router's
const brand = (props: BrandLinkProps) => <a href="/start/" {...props} />
const bar = () => screen.getByRole('banner')

describe('TopBar', () => {
  it("names Healdan, and the app's tag, in a link to the app's start, with the search and the controls after it", async () => {
    const { container } = render(<TopBar brand={brand} tag="Admin" search={<input aria-label="Find" />} controls={<button>Help</button>} />)
    const link = within(bar()).getByRole('link', { name: 'Healdan Admin' })
    expect(link.getAttribute('href')).toBe('/start/')
    expect(link.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true')
    expect(within(bar()).getByRole('textbox', { name: 'Find' })).toBeTruthy()
    expect(within(bar()).getByRole('button', { name: 'Help' })).toBeTruthy()
    await expectNoAxeViolations(container)
  })

  it('names Healdan alone when the app has no tag', () => {
    render(<TopBar brand={brand} controls={null} />)
    expect(within(bar()).getByRole('link', { name: 'Healdan' })).toBeTruthy()
  })

  it('has the Navigation button first only when it is given one, saying whether the pane is open', () => {
    const onToggle = vi.fn()
    const { rerender } = render(<TopBar brand={brand} controls={null} />)
    expect(within(bar()).queryByRole('button', { name: 'Navigation' })).toBeNull()
    rerender(<TopBar brand={brand} controls={null} navigation={{ open: false, onToggle }} />)
    const button = within(bar()).getByRole('button', { name: 'Navigation' })
    expect(button.getAttribute('aria-expanded')).toBe('false')
    expect(button.hasAttribute(NAVIGATION_BUTTON)).toBe(true)
    fireEvent.click(button)
    expect(onToggle).toHaveBeenCalledOnce()
  })

  // Web polish spec 4.3: the bar in the mark's blue, its words and controls in white, the mark on a white tile, a tag in
  // white with a white edge and no face
  it('is the brand blue, with its name, tag and controls in white and the mark on a white tile', () => {
    render(<TopBar brand={brand} tag="Admin" controls={<IconButton icon="infoCircle" label="Help" onPress={() => {}} />} />)
    expect(getComputedStyle(bar()).backgroundColor).toBe('rgb(11, 93, 171)')
    const link = within(bar()).getByRole('link', { name: 'Healdan Admin' })
    expect(getComputedStyle(link).color).toBe(white)
    expect(getComputedStyle(within(bar()).getByRole('button', { name: 'Help' })).color).toBe(white)
    expect(getComputedStyle(link.querySelector('svg')!.parentElement!).backgroundColor).toBe(white)
    const tag = within(link).getByText('Admin')
    expect(getComputedStyle(tag).color).toBe(white)
    expect(['rgba(0, 0, 0, 0)', 'transparent', '']).toContain(getComputedStyle(tag).backgroundColor)
  })

  // The usual focus edge is 1.3:1 on the bar's blue: whatever takes the focus on the bar draws it in white. The outline
  // is a token made of the edge's on :root, so the bar sets both.
  it('draws the focus edge in white on the bar', () => {
    const rule = /\.topBar\s*\{([^}]*)\}/.exec(barCss)?.[1] ?? ''
    expect(rule).toMatch(/--hd-focus-edge:\s*var\(--hd-topbar-focus\)/)
    expect(rule).toMatch(/--hd-focus-outline:\s*2px solid var\(--hd-topbar-focus\)/)
  })

  // So the search starts where the main area does
  it("makes the brand as wide as the left pane, less the bar's padding and gap", () => {
    expect(barCss).toMatch(/\.topBarBrand\s*\{[^}]*width:\s*calc\(var\(--left-width, 248px\) - 2 \* var\(--hd-space-5\)\)/)
    expect(frameCss).toMatch(/grid-template-columns:\s*var\(--left-width, 248px\) minmax\(0, 1fr\)/)
  })
})

describe('FrameLayout', () => {
  it('draws the top bar, the left pane and the main area, with no Navigation button in a wide window', () => {
    const topBar = vi.fn(() => <header>Bar</header>)
    render(
      <FrameLayout pathname="/" topBar={topBar} pane={<nav aria-label="Navigation">Pane</nav>} paneId="the-pane" mainClassName="mine">
        <p>View</p>
      </FrameLayout>,
    )
    expect(topBar).toHaveBeenLastCalledWith(undefined)
    expect(screen.getByRole('navigation', { name: 'Navigation' }).parentElement!.id).toBe('the-pane')
    const main = screen.getByRole('main')
    expect(main.textContent).toBe('View')
    expect(main.className).toMatch(/\bframeMain\b.*\bmine\b/)
  })

  it("draws its parts in the app's own frame element, when given one", () => {
    render(
      <FrameLayout pathname="/" topBar={() => null} pane={null} root={(props) => <section data-testid="root" {...props} />} className="fixed">
        View
      </FrameLayout>,
    )
    const root = screen.getByTestId('root')
    expect(root.className).toMatch(/\bframeLayout\b.*\bfixed\b/)
    expect(within(root).getByRole('main').textContent).toBe('View')
  })
})
