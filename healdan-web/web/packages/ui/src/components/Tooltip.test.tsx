// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import '../tokens.css'
import { IconButton } from './IconButton'
import { Menu, MenuItem } from './Menu'

const shown = () => screen.queryAllByRole('tooltip', { hidden: true }).map((one) => one.textContent)

describe('Tooltip', () => {
  it("closes when its button's focus moves on, after a menu it opened gave the focus back", async () => {
    const user = userEvent.setup()
    render(
      <>
        <Menu icon="help" aria-label="Help" tooltip="Help">
          <MenuItem id="guide">User Guide</MenuItem>
        </Menu>
        <Menu icon="user" aria-label="Sam Okafor" tooltip="Sam Okafor">
          <MenuItem id="signOut">Sign Out</MenuItem>
        </Menu>
        <button type="button">Clients</button>
      </>,
    )
    await user.click(screen.getByRole('button', { name: 'Help' }))
    await screen.findByRole('menu')
    await user.keyboard('{Escape}')
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Help' })))
    await user.click(screen.getByRole('button', { name: 'Sam Okafor' }))
    await screen.findByRole('menu')
    await waitFor(() => expect(shown()).not.toContain('Help'))
    await user.keyboard('{Escape}')
    await user.click(screen.getByRole('button', { name: 'Clients' }))
    await waitFor(() => expect(shown()).toEqual([]), { timeout: 2000 })
  })

  it('shows after a click only while the pointer is on the button, and closes once it leaves', async () => {
    const user = userEvent.setup()
    render(
      <>
        <IconButton icon="download" label="Download" />
        <button type="button">Elsewhere</button>
      </>,
    )
    const download = screen.getByRole('button', { name: 'Download' })
    await user.click(download)
    // The click gave it the focus, but not the keyboard's: pointing at it again shows the tooltip, leaving closes it
    await user.unhover(download)
    await user.hover(download)
    await screen.findByRole('tooltip', {}, { timeout: 2000 })
    await user.hover(screen.getByRole('button', { name: 'Elsewhere' }))
    await waitFor(() => expect(shown()).toEqual([]), { timeout: 2000 })
  })
})
