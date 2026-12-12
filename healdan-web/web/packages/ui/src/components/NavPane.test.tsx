// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import '../tokens.css'
import paneCss from './NavPane.module.css?raw'
import { Icon } from '../icons'
import { IconButton } from './IconButton'
import { NavEntry, NavList, NavNote, NavPane, NavSection, type NavLinkProps } from './NavPane'

// A plain link, as an app gives its router's
const to = (href: string) => (props: NavLinkProps) => <a href={href} {...props} />

function Pane({ count = 0, tone }: { count?: number; tone?: 'attention' | 'count' }) {
  return (
    <NavPane
      foot={
        <NavEntry link={to('/trash')} icon={<Icon name="trash" />}>
          Trash
        </NavEntry>
      }
    >
      <NavList>
        <li>
          <NavEntry link={to('/')} icon={<Icon name="dashboard" />} current>
            Dashboard
          </NavEntry>
        </li>
      </NavList>
      <NavSection title="Monitoring" action={<IconButton variant="quiet" size="small" icon="plus" label="Add" onPress={() => {}} />}>
        <NavList>
          <li>
            <NavEntry link={to('/errors')} icon={<Icon name="alertTriangle" />} count={count} countLabel={`Errors, ${count} need attention`} tone={tone}>
              Errors
            </NavEntry>
          </li>
        </NavList>
      </NavSection>
      <NavSection title="Favorites">
        <NavNote>None</NavNote>
      </NavSection>
    </NavPane>
  )
}

const pane = () => screen.getByRole('navigation', { name: 'Navigation' })

describe('NavPane', () => {
  it('is a navigation landmark named Navigation, with each section a region under its heading, and its foot after them', async () => {
    const { container } = render(<Pane />)
    expect(within(pane()).getAllByRole('heading').map((heading) => heading.textContent)).toEqual(['Monitoring', 'Favorites'])
    expect(screen.getByRole('region', { name: 'Monitoring' })).toBeTruthy()
    expect(within(screen.getByRole('region', { name: 'Monitoring' })).getByRole('button', { name: 'Add' })).toBeTruthy()
    expect(within(screen.getByRole('region', { name: 'Favorites' })).getByText('None')).toBeTruthy()
    const links = within(pane()).getAllByRole('link').map((link) => link.textContent)
    expect(links).toEqual(['Dashboard', 'Errors', 'Trash'])
    await expectNoAxeViolations(container)
  })

  it("takes the app's name for the landmark", () => {
    render(
      <NavPane label="Walls">
        <NavList />
      </NavPane>,
    )
    expect(screen.getByRole('navigation', { name: 'Walls' })).toBeTruthy()
  })

  it("draws each entry through the app's link, marking the open one", () => {
    render(<Pane />)
    const open = within(pane()).getByRole('link', { name: 'Dashboard' })
    expect(open.getAttribute('href')).toBe('/')
    expect(open.getAttribute('aria-current')).toBe('page')
    expect(within(pane()).getByRole('link', { name: 'Errors' }).getAttribute('aria-current')).toBeNull()
  })

  it('names an entry with a count in one string, the badge and words hidden from assistive technology', async () => {
    const { container } = render(<Pane count={14} tone="attention" />)
    const entry = within(pane()).getByRole('link', { name: 'Errors, 14 need attention' })
    const badge = entry.querySelector('[data-count]')!
    expect(badge.textContent).toBe('14')
    expect(badge.getAttribute('aria-hidden')).toBe('true')
    await expectNoAxeViolations(container)
  })

  it('draws no badge for a count of 0', () => {
    render(<Pane count={0} />)
    expect(within(pane()).getByRole('link', { name: 'Errors' }).querySelector('[data-count]')).toBeNull()
  })

  // Web polish spec 4.3: what needs attention in the caution's words and edge; a plain number in the accent's fill
  it('draws an attention count in the caution colours, and a plain count in the accent', () => {
    const { unmount } = render(<Pane count={2} tone="attention" />)
    const attention = within(pane()).getByRole('link', { name: 'Errors, 2 need attention' }).querySelector('[data-count]')!
    expect(getComputedStyle(attention).color).toBe('rgb(154, 91, 0)')
    expect(getComputedStyle(attention).backgroundColor).toBe('rgb(237, 242, 248)')
    unmount()
    render(<Pane count={2} />)
    const plain = within(pane()).getByRole('link', { name: 'Errors, 2 need attention' }).querySelector('[data-count]')!
    expect(getComputedStyle(plain).backgroundColor).toBe('rgb(12, 105, 192)')
    expect(getComputedStyle(plain).color).toBe('rgb(255, 255, 255)')
  })

  // Web polish spec 4.3: a tinted pane, blue-grey headings, the open entry in the current colours with a bar at its start
  it('tints the pane and its headings, and marks the open entry in the current colours, with a bar', () => {
    render(<Pane />)
    expect(getComputedStyle(pane()).backgroundColor).toBe('rgb(237, 242, 248)')
    expect(getComputedStyle(within(pane()).getByRole('heading', { name: 'Monitoring' })).color).toBe('rgb(63, 95, 128)')
    const open = within(pane()).getByRole('link', { name: 'Dashboard' })
    expect(getComputedStyle(open).backgroundColor).toBe('rgb(211, 228, 246)')
    expect(getComputedStyle(open).color).toBe('rgb(10, 79, 148)')
    const bar = /\.navEntry\[aria-current='page'\]::before\s*\{([^}]*)\}/.exec(paneCss)?.[1] ?? ''
    expect(bar).toMatch(/width:\s*3px/)
    expect(bar).toMatch(/inset-block:\s*6px/)
    expect(bar).toMatch(/background:\s*var\(--hd-selection-edge\)/)
  })

  // Web polish spec 4.4
  it('draws a hovered entry with the hover fill and edge', () => {
    const hover = /\.navEntry:hover:not\(\[aria-current='page'\]\)\s*\{([^}]*)\}/.exec(paneCss)?.[1] ?? ''
    expect(hover).toMatch(/background:\s*var\(--hd-hover\)/)
    expect(hover).toMatch(/box-shadow:\s*inset 0 0 0 1px var\(--hd-hover-edge\)/)
  })

  // The hover's rule outweighs :focus-visible's, so a focused entry under the pointer keeps its ring only through its own
  it('keeps the focus ring on a focused entry that is pointed at', () => {
    const both = /\.navEntry:hover:not\(\[aria-current='page'\]\):focus-visible\s*\{([^}]*)\}/.exec(paneCss)?.[1] ?? ''
    expect(both).toMatch(/box-shadow:[^;]*inset 0 0 0 1px var\(--hd-hover-edge\)[^;]*0 0 0 5px var\(--hd-focus-ring\)/)
  })

  it("adds the app's own class to an entry's link", () => {
    render(
      <NavPane>
        <NavEntry link={to('/checked-out')} icon={<Icon name="pencil" />} className="spaced">
          Checked Out to Me
        </NavEntry>
      </NavPane>,
    )
    expect(within(pane()).getByRole('link', { name: 'Checked Out to Me' }).className).toMatch(/\bnavEntry\b.*\bspaced\b/)
  })
})
