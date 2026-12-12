// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import '../tokens.css'
import crumbsCss from './Breadcrumbs.module.css?raw'
import { Breadcrumbs, type CrumbLinkProps } from './Breadcrumbs'

// A plain link, as an app gives its router's
const link = (to: string, props: CrumbLinkProps) => <a href={to} {...props} />

const trail = () => screen.getByRole('navigation', { name: 'Breadcrumb' })
const rule = (selector: string) => new RegExp(`${selector.replace(/[.+()]/g, '\\$&')}\\s*\\{([^}]*)\\}`).exec(crumbsCss)?.[1] ?? ''

describe('Breadcrumbs', () => {
  it("is a navigation landmark holding a list, each crumb with somewhere to go the app's link, the last the page", async () => {
    const { container } = render(<Breadcrumbs crumbs={[{ text: 'Settings' }, { text: 'Email', to: '/settings/email' }, { text: 'Messages', to: '/settings/email/messages' }]} link={link} />)
    expect(within(trail()).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Settings', 'Email', 'Messages'])
    // The last crumb is the page you're on, never a link, though it has somewhere to go
    expect(within(trail()).getAllByRole('link').map((one) => [one.textContent, one.getAttribute('href')])).toEqual([['Email', '/settings/email']])
    const items = within(trail()).getAllByRole('listitem')
    expect(items.map((item) => item.getAttribute('aria-current'))).toEqual([null, null, 'page'])
    await expectNoAxeViolations(container)
  })

  it("takes the app's name for the landmark", () => {
    render(<Breadcrumbs label="Where This Is" crumbs={[{ text: 'Matters', to: '/matters' }, { text: '1001.1' }]} link={link} />)
    expect(screen.getByRole('navigation', { name: 'Where This Is' })).toBeTruthy()
  })

  // The Admin app's: a › between crumbs that a screen reader doesn't read, its links in the accent and medium weight
  it('draws a way back with a silent › between crumbs and accent links', () => {
    render(<Breadcrumbs crumbs={[{ text: 'Users', to: '/users' }, { text: 'Priya Nair' }]} link={link} />)
    expect(trail().textContent).toBe('UsersPriya Nair')
    expect(rule('.breadcrumbs li + li::before')).toContain("content: '\\203A' / '';")
    const back = getComputedStyle(within(trail()).getByRole('link', { name: 'Users' }))
    expect([back.color, back.fontWeight]).toEqual(['rgb(12, 105, 192)', '500'])
    expect(getComputedStyle(trail()).color).toBe('rgb(110, 110, 115)')
    expect(getComputedStyle(trail()).fontSize).toBe('12px')
    expect(getComputedStyle(trail()).marginBottom).toBe('8px')
  })

  // The User app's (web polish spec 4.3): a chevron between crumbs, the links underlined only when pointed at, the place
  // you're in on its words in the text's colour, so nothing blue is unclickable
  it('draws a path with chevrons, the place you are in marked on its words', async () => {
    const { container } = render(
      <Breadcrumbs kind="path" crumbs={[{ text: 'Saltmarsh Shipping Ltd' }, { text: '1001.1 – Charter Dispute', to: '/folders/110' }, { text: 'Drafts <b>', to: '/folders/8' }]} link={link} />,
    )
    expect(within(trail()).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Saltmarsh Shipping Ltd', '1001.1 – Charter Dispute', 'Drafts <b>'])
    expect(within(trail()).getAllByRole('listitem').map((item) => item.querySelectorAll('svg').length)).toEqual([0, 1, 1])
    const here = within(trail()).getByText('Drafts <b>')
    expect(here.tagName).toBe('SPAN')
    expect(here.getAttribute('aria-current')).toBe('page')
    expect([getComputedStyle(here).color, getComputedStyle(here).fontWeight]).toEqual(['rgb(29, 29, 31)', '500'])
    const matter = getComputedStyle(within(trail()).getByRole('link', { name: '1001.1 – Charter Dispute' }))
    expect([matter.color, matter.textDecorationLine, matter.fontWeight]).toEqual(['rgb(12, 105, 192)', 'none', '400'])
    expect(rule('.breadcrumbsPath .breadcrumbsLink:hover')).toMatch(/text-decoration:\s*underline/)
    expect(rule('.breadcrumbsPath li + li::before')).toMatch(/content:\s*none/)
    expect(getComputedStyle(trail()).marginBottom).toBe('4px')
    await expectNoAxeViolations(container)
  })
})
