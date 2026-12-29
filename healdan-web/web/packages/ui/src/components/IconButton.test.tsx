// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import '../tokens.css'
import { ButtonGroup } from './ButtonGroup'
import groupCss from './ButtonGroup.module.css?raw'
import { Dialog } from './Dialog'
import { IconButton } from './IconButton'
import { IconLink } from './IconLink'
import tooltipCss from './Tooltip.module.css?raw'

// A tooltip waits 500 ms for the pointer; once one has shown, the next shows at once (React Aria's warm-up), so the first
// test, which waits, comes first, and the others find the tooltip by waiting for it.
const shown = () => screen.findByRole('tooltip', {}, { timeout: 2000 })

describe('IconButton', () => {
  it('is named by its label and shows it in a tooltip on hover', async () => {
    const user = userEvent.setup()
    render(<IconButton icon="download" label="Download" />)
    const button = screen.getByRole('button', { name: 'Download' })
    expect(button.querySelector('svg')).toBeTruthy()
    expect(button.textContent).toBe('')
    await user.hover(button)
    expect(screen.queryByRole('tooltip')).toBeNull()
    expect((await shown()).textContent).toBe('Download')
  })

  it('shows the tooltip at once on keyboard focus, with its keys', async () => {
    const user = userEvent.setup()
    render(<IconButton icon="eye" label="Preview" keys="Space" />)
    await user.tab()
    const button = screen.getByRole('button', { name: 'Preview' })
    expect(document.activeElement).toBe(button)
    const tooltip = screen.getByRole('tooltip')
    expect(tooltip.textContent).toBe('Preview Space')
    expect(within(tooltip).getByText('Space').tagName).toBe('KBD')
    // The keys reach a screen reader too, as the button's description
    expect(button.getAttribute('aria-describedby')).toBe(tooltip.id)
  })

  it("shows a disabled button's tooltip when pointed at", async () => {
    const user = userEvent.setup()
    render(<IconButton icon="external" label="Open" isDisabled />)
    const button = screen.getByRole('button', { name: 'Open' })
    // A disabled button takes no pointer in some browsers, so the box round it does
    expect(tooltipCss).toMatch(/\.target > button\[data-disabled\]\s*\{[^}]*pointer-events:\s*none/)
    await user.hover(button.parentElement!)
    expect((await shown()).textContent).toBe('Open')
    // Still disabled, and so out of the Tab order
    expect(button.hasAttribute('disabled')).toBe(true)
    act(() => button.focus())
    expect(document.activeElement).not.toBe(button)
  })

  it('takes a name that differs from its label', async () => {
    const user = userEvent.setup()
    render(<IconButton icon="filter" label="Filters" name="Filters 2 in Use" badge={<span>2</span>} />)
    const button = screen.getByRole('button', { name: 'Filters 2 in Use' })
    expect(button.textContent).toBe('2')
    await user.hover(button)
    expect((await shown()).textContent).toBe('Filters')
  })

  it('closes the tooltip and the dialog around it with one Esc', async () => {
    const user = userEvent.setup()
    const onOpenChange = vi.fn()
    render(
      <Dialog title="Correspondence" isOpen onOpenChange={onOpenChange}>
        <button type="button">First</button>
        <IconButton icon="download" label="Download" />
      </Dialog>,
    )
    const button = screen.getByRole('button', { name: 'Download' })
    act(() => screen.getByRole('button', { name: 'First' }).focus())
    await user.tab()
    expect(document.activeElement).toBe(button)
    // The modal hides what's outside it from a screen reader, the tooltip too, as React Aria's own does: its words are the
    // button's name
    expect(await screen.findByRole('tooltip', { hidden: true })).toBeTruthy()
    await user.keyboard('{Escape}')
    expect(onOpenChange).toHaveBeenCalledTimes(1)
    expect(onOpenChange).toHaveBeenCalledWith(false)
    await waitFor(() => expect(screen.queryByRole('tooltip', { hidden: true })).toBeNull())
  })

  it('is 30 by 28 with a 16-pixel icon, or 26 by 24 with a 15-pixel one when small', () => {
    render(
      <>
        <IconButton icon="download" label="Download" />
        <IconButton icon="close" label="Close" variant="quiet" />
        <IconButton icon="download" label="Download Version" size="small" variant="quiet" />
      </>,
    )
    const regular = screen.getByRole('button', { name: 'Download' })
    const small = screen.getByRole('button', { name: 'Download Version' })
    expect(getComputedStyle(regular).minWidth).toBe('30px')
    expect(getComputedStyle(regular).height).toBe('28px')
    // A quiet one too, though Button's quiet face sets a width of its own
    const quiet = screen.getByRole('button', { name: 'Close' })
    expect(getComputedStyle(quiet).minWidth).toBe('30px')
    expect(getComputedStyle(quiet).paddingLeft).toBe('6px')
    expect(regular.querySelector('svg')!.getAttribute('width')).toBe('16')
    expect(getComputedStyle(small).minWidth).toBe('26px')
    expect(getComputedStyle(small).height).toBe('24px')
    expect(small.querySelector('svg')!.getAttribute('width')).toBe('15')
    expect(small.className).toContain('quiet')
  })

  it("keeps a description it's given, beside its tooltip's", async () => {
    const user = userEvent.setup()
    render(
      <>
        <IconButton icon="download" label="Retry" aria-describedby="why" />
        <IconButton icon="external" label="Open" keys="Enter" aria-describedby="why" />
      </>,
    )
    expect(screen.getByRole('button', { name: 'Retry' }).getAttribute('aria-describedby')).toBe('why')
    await user.tab()
    await user.tab()
    const tooltip = await shown()
    expect(screen.getByRole('button', { name: 'Open' }).getAttribute('aria-describedby')).toBe(`why ${tooltip.id}`)
  })

  it('draws its tooltip in the tooltip colours, below it, with an arrow', async () => {
    const user = userEvent.setup()
    render(<IconButton icon="download" label="Download" />)
    await user.hover(screen.getByRole('button', { name: 'Download' }))
    const tooltip = await shown()
    expect(getComputedStyle(tooltip).backgroundColor).toBe('rgb(29, 29, 31)')
    expect(getComputedStyle(tooltip).color).toBe('rgb(255, 255, 255)')
    expect(tooltip.getAttribute('data-placement')).toBe('bottom')
    expect(tooltip.querySelector('svg')).toBeTruthy()
  })

  it('closes its tooltip when pressed, and keeps it closed while the pointer stays', async () => {
    const user = userEvent.setup()
    const onPress = vi.fn()
    render(<IconButton icon="dock" label="Navigation" onPress={onPress} />)
    const button = screen.getByRole('button', { name: 'Navigation' })
    await user.hover(button)
    await shown()
    await user.click(button)
    expect(onPress).toHaveBeenCalledOnce()
    await waitFor(() => expect(screen.queryByRole('tooltip')).toBeNull())
    await new Promise((resolve) => setTimeout(resolve, 600))
    expect(screen.queryByRole('tooltip')).toBeNull()
  })

  it('passes axe', async () => {
    const user = userEvent.setup()
    const { container } = render(<IconButton icon="eye" label="Preview" keys="Space" />)
    await user.tab()
    expect(screen.getByRole('tooltip')).toBeTruthy()
    await expectNoAxeViolations(container)
  })
})

describe('IconLink', () => {
  it('is a link, named by its label and shown in a tooltip on keyboard focus', async () => {
    const user = userEvent.setup()
    const { container } = render(<IconLink icon="external" label="Open in Healdan" link={(link) => <a href="/app/" {...link} />} />)
    const link = screen.getByRole('link', { name: 'Open in Healdan' })
    expect(link.getAttribute('href')).toBe('/app/')
    expect(link.querySelector('svg')).toBeTruthy()
    expect(link.textContent).toBe('')
    expect(screen.queryByRole('button')).toBeNull()
    await user.tab()
    expect(document.activeElement).toBe(link)
    expect(screen.getByRole('tooltip').textContent).toBe('Open in Healdan')
    await expectNoAxeViolations(container)
  })

  it('shows its tooltip when pointed at, and joins a group with buttons', async () => {
    const user = userEvent.setup()
    render(
      <ButtonGroup label="Actions">
        <IconButton icon="edit" label="Rename" />
        <IconLink icon="fileSearch" label="Reindex" link={(link) => <a href="/admin/search" {...link} />} />
      </ButtonGroup>,
    )
    const group = screen.getByRole('group', { name: 'Actions' })
    const link = within(group).getByRole('link', { name: 'Reindex' })
    await user.hover(link)
    expect((await shown()).textContent).toBe('Reindex')
    // The group's joined edges are a link's as well as a button's
    expect(groupCss).toMatch(/> \* > a/)
  })
})

describe('ButtonGroup', () => {
  it('joins its buttons into one group, each a Tab stop', async () => {
    const user = userEvent.setup()
    render(
      <ButtonGroup label="Document">
        <IconButton icon="eye" label="Preview" />
        <IconButton icon="external" label="Open" />
        <IconButton icon="download" label="Download" />
      </ButtonGroup>,
    )
    const group = screen.getByRole('group', { name: 'Document' })
    expect(within(group).getAllByRole('button').map((one) => one.getAttribute('aria-label'))).toEqual(['Preview', 'Open', 'Download'])
    await user.tab()
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Preview' }))
    await user.tab()
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Open' }))
    await user.tab()
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Download' }))
    // One outlined bar: square inner corners, rounded ends, and each edge after the first over the one before it
    expect(groupCss).toMatch(/border-radius:\s*0/)
    expect(groupCss).toMatch(/:first-child[^{]*button[^{]*\{[^}]*border-start-start-radius:\s*var\(--hd-radius\)/)
    expect(groupCss).toMatch(/:last-child[^{]*button[^{]*\{[^}]*border-end-end-radius:\s*var\(--hd-radius\)/)
    expect(groupCss).toMatch(/margin-inline-start:\s*-1px/)
  })

  it('passes axe', async () => {
    const { container } = render(
      <ButtonGroup label="Document">
        <IconButton icon="eye" label="Preview" />
        <IconButton icon="external" label="Open" isDisabled />
      </ButtonGroup>,
    )
    await expectNoAxeViolations(container)
  })
})
