// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import { createRef } from 'react'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import '../tokens.css'
import headCss from './PageHead.module.css?raw'
import { Button } from './Button'
import { PageHead } from './PageHead'

const title = () => screen.getByRole('heading', { level: 1 })
const row = () => title().parentElement!
const rule = (selector: string) => new RegExp(`${selector.replace(/\./g, '\\.')}\\s*\\{([^}]*)\\}`).exec(headCss)?.[1] ?? ''

describe('PageHead', () => {
  it('draws the title, the count, what the page puts beside them, then the actions, in that order', async () => {
    const { container } = render(
      <PageHead title="Matters" count="12 matters" actions={<Button>New Matter</Button>}>
        <span>Active</span>
      </PageHead>,
    )
    expect(title().textContent).toBe('Matters')
    expect([...row().children].map((child) => child.textContent)).toEqual(['Matters', '12 matters', 'Active', 'New Matter'])
    expect(screen.getByRole('button', { name: 'New Matter' })).toBeTruthy()
    await expectNoAxeViolations(container)
  })

  it('draws no count or actions for undefined, null or false', () => {
    render(<PageHead title="Errors" count={false} actions={null} />)
    expect([...row().children].map((child) => child.textContent)).toEqual(['Errors'])
  })

  it('gives the heading its id, and the focus when the page holds a ref to it', () => {
    const ref = createRef<HTMLHeadingElement>()
    const { unmount } = render(<PageHead title="Users" titleId="users-heading" titleRef={ref} titleClassName="focusable" />)
    expect(title().id).toBe('users-heading')
    expect(ref.current).toBe(title())
    expect(title().getAttribute('tabindex')).toBe('-1')
    expect(title().className).toMatch(/\bpageHeadTitle\b.*\bfocusable\b/)
    unmount()
    render(<PageHead title="Users" />)
    expect(title().hasAttribute('tabindex')).toBe(false)
  })

  it('draws a 20-pixel bold title, a secondary count and its actions at the end of the line', () => {
    render(<PageHead title="Clients" count="3 clients" actions={<Button>New Client</Button>} />)
    expect([getComputedStyle(title()).fontSize, getComputedStyle(title()).fontWeight, getComputedStyle(title()).marginTop]).toEqual(['20px', '600', '0px'])
    expect(getComputedStyle(screen.getByText('3 clients')).color).toBe('rgb(110, 110, 115)')
    expect(rule('.pageHeadActions')).toMatch(/margin-inline-start:\s*auto/)
    expect(rule('.pageHeadActions')).toMatch(/align-self:\s*center/)
  })

  it("keeps a list's row by default: on the title's baseline, small gaps and small space below", () => {
    render(<PageHead title="Clients" />)
    const style = getComputedStyle(row())
    expect([style.display, style.flexWrap, style.alignItems, style.rowGap, style.columnGap, style.marginBottom]).toEqual(['flex', 'wrap', 'baseline', '4px', '12px', '4px'])
  })

  it("takes a settings page's space below, the Dashboard's gaps and the Search Index's centred row", () => {
    const { unmount } = render(<PageHead title="Firm" below="large" />)
    expect(getComputedStyle(row()).marginBottom).toBe('12px')
    unmount()
    const dashboard = render(<PageHead title="Dashboard" gap="large" below="large" />)
    expect([getComputedStyle(row()).rowGap, getComputedStyle(row()).columnGap]).toEqual(['12px', '12px'])
    dashboard.unmount()
    render(<PageHead title="Search Index" align="center" gap="medium" below="large" />)
    const style = getComputedStyle(row())
    expect([style.alignItems, style.rowGap, style.columnGap, style.marginBottom]).toEqual(['center', '8px', '12px', '12px'])
  })
})
