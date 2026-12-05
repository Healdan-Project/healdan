// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { renderApp } from '../test/renderApp'
import barCss from './TopBar.module.css?raw'

const white = 'rgb(255, 255, 255)'

describe('the top bar', () => {
  it('shows the mark and name, the scope picker joined to the search box, Help and the person', async () => {
    await renderApp()
    const bar = screen.getByRole('banner')
    expect(bar.textContent).toContain('Healdan')
    expect(screen.getByRole('button', { name: /Search In/ })).toBeTruthy()
    expect(screen.getByRole('combobox', { name: 'Search' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Help' })).toBeTruthy()
    expect(await screen.findByRole('button', { name: 'Priya Nair' })).toBeTruthy()
    expect(bar.textContent).not.toContain('Helper')
  })

  it('jumps to the search box on /, but not while typing elsewhere', async () => {
    await renderApp()
    const box = screen.getByRole('combobox', { name: 'Search' })
    fireEvent.keyDown(document.body, { key: '/' })
    expect(document.activeElement).toBe(box)
    const other = document.createElement('input')
    document.body.append(other)
    other.focus()
    fireEvent.keyDown(other, { key: '/' })
    expect(document.activeElement).toBe(other)
    other.remove()
  })

  it('searches in the chosen scope at /search, with the words in the address', async () => {
    const { router } = await renderApp()
    const box = screen.getByRole('combobox', { name: 'Search' })
    fireEvent.change(box, { target: { value: 'charter 123' } })
    fireEvent.keyDown(box, { key: 'Enter' })
    await waitFor(() => expect(router.history.location.pathname).toBe('/app/search'))
    expect(new URLSearchParams(router.history.location.search).get('q')).toBe('charter 123')
    expect(new URLSearchParams(router.history.location.search).get('scope')).toBe('documents')
  })

  it('does nothing for a blank search, which the server refuses', async () => {
    const { router } = await renderApp()
    const box = screen.getByRole('combobox', { name: 'Search' })
    fireEvent.change(box, { target: { value: '   ' } })
    fireEvent.keyDown(box, { key: 'Enter' })
    expect(router.history.location.pathname).toBe('/app/')
  })

  it('takes its scope from the Recent entry that is open', async () => {
    await renderApp('/recent/emails')
    expect(screen.getByRole('button', { name: /Search In.*Emails/ })).toBeTruthy()
  })

  // Web polish spec 4.3: the bar in the mark's blue, its words and controls in white
  it('is the brand blue, with its name and controls in white', async () => {
    await renderApp()
    const bar = screen.getByRole('banner')
    expect(getComputedStyle(bar).backgroundColor).toBe('rgb(11, 93, 171)')
    expect(getComputedStyle(within(bar).getByRole('link', { name: 'Healdan' })).color).toBe(white)
    expect(getComputedStyle(within(bar).getByRole('button', { name: 'Help' })).color).toBe(white)
    expect(getComputedStyle(await within(bar).findByRole('button', { name: 'Priya Nair' })).color).toBe(white)
  })

  it('draws the mark on a white tile', async () => {
    await renderApp()
    const mark = within(screen.getByRole('banner')).getByRole('link', { name: 'Healdan' }).querySelector('svg')!
    expect(getComputedStyle(mark.parentElement!).backgroundColor).toBe(white)
  })

  it("names Help and the person's menu in tooltips", async () => {
    const user = userEvent.setup()
    await renderApp()
    await user.hover(screen.getByRole('button', { name: 'Help' }))
    expect((await screen.findByRole('tooltip', {}, { timeout: 2000 })).textContent).toBe('Help')
    await user.unhover(screen.getByRole('button', { name: 'Help' }))
    await user.hover(await screen.findByRole('button', { name: 'Priya Nair' }))
    await waitFor(() => expect(screen.getAllByRole('tooltip').map((one) => one.textContent)).toContain('Priya Nair'), { timeout: 2000 })
  })

  // The usual focus edge is 1.3:1 on the bar's blue: whatever takes the focus on the bar draws it in white. The outline
  // is a token made of the edge's on :root, so the bar sets both.
  it('draws the focus edge in white on the bar', () => {
    const bar = /\.bar\s*\{([^}]*)\}/.exec(barCss)?.[1] ?? ''
    expect(bar).toMatch(/--hd-focus-edge:\s*var\(--hd-topbar-focus\)/)
    expect(bar).toMatch(/--hd-focus-outline:\s*2px solid var\(--hd-topbar-focus\)/)
  })

  it("keeps the search box's own colours", async () => {
    await renderApp()
    const box = screen.getByRole('combobox', { name: 'Search' })
    expect(getComputedStyle(box).color).toBe('rgb(29, 29, 31)')
    expect(getComputedStyle(box.closest('form')!).backgroundColor).toBe(white)
  })

  it('passes axe', async () => {
    await renderApp()
    await screen.findByRole('button', { name: 'Priya Nair' })
    await expectNoAxeViolations(screen.getByRole('banner'))
  })
})
