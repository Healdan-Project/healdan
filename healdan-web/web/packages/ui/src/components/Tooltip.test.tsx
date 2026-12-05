// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, onTestFinished } from 'vitest'
import '../tokens.css'
import { useEffect, useRef, useState } from 'react'
import { Button } from './Button'
import { IconButton } from './IconButton'
import { Menu, MenuItem } from './Menu'
import { Tooltip } from './Tooltip'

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

  // Chrome moves the focus off a button disabled while it has it with no blur, as Edit Properties is when it opens its form
  it("shows nothing for the keyboard once its button has lost the focus without a blur", async () => {
    const user = userEvent.setup()
    function Form() {
      const [editing, setEditing] = useState(false)
      return (
        <>
          <IconButton icon="adjustments" label="Edit Properties" isDisabled={editing} onPress={() => setEditing(true)} />
          <input aria-label="Author" />
          <input aria-label="Typist" />
        </>
      )
    }
    render(<Form />)
    const edit = screen.getByRole('button', { name: 'Edit Properties' })
    // The blur Chrome doesn't send
    const noBlur = (event: FocusEvent) => event.target === edit && event.stopImmediatePropagation()
    window.addEventListener('focusout', noBlur, true)
    window.addEventListener('blur', noBlur, true)
    onTestFinished(() => {
      window.removeEventListener('focusout', noBlur, true)
      window.removeEventListener('blur', noBlur, true)
    })
    await user.click(edit)
    act(() => screen.getByRole('textbox', { name: 'Author' }).focus())
    await user.keyboard('{Tab}')
    expect(document.activeElement).toBe(screen.getByRole('textbox', { name: 'Typist' }))
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(shown()).toEqual([])
  })

  // The key turns React Aria's modality to the keyboard's while the click's focus stays on the button
  it('shows nothing when a key is pressed on a button a click focused', async () => {
    const user = userEvent.setup()
    render(
      <>
        <IconButton icon="download" label="Download" />
        <button type="button">Elsewhere</button>
      </>,
    )
    for (const key of ['{Enter}', '{Escape}']) {
      await user.click(screen.getByRole('button', { name: 'Download' }))
      await user.hover(screen.getByRole('button', { name: 'Elsewhere' }))
      await waitFor(() => expect(shown()).toEqual([]), { timeout: 2000 })
      await user.keyboard(key)
      await new Promise((resolve) => setTimeout(resolve, 100))
      expect(shown()).toEqual([])
    }
  })

  it('shows for the keyboard when the focus comes back to a button that lost it without a blur', async () => {
    const user = userEvent.setup()
    function Form() {
      const [editing, setEditing] = useState(false)
      const edit = useRef<HTMLButtonElement>(null)
      const back = useRef(false)
      useEffect(() => {
        if (editing || !back.current) return
        back.current = false
        edit.current?.focus()
      }, [editing])
      return (
        <>
          <IconButton ref={edit} icon="adjustments" label="Edit Properties" isDisabled={editing} onPress={() => setEditing(true)} />
          <input aria-label="Author" />
          <button
            type="button"
            onClick={() => {
              back.current = true
              setEditing(false)
            }}
          >
            Save
          </button>
        </>
      )
    }
    render(<Form />)
    const edit = screen.getByRole('button', { name: 'Edit Properties' })
    // The blur Chrome doesn't send
    const noBlur = (event: FocusEvent) => event.target === edit && event.stopImmediatePropagation()
    window.addEventListener('focusout', noBlur, true)
    window.addEventListener('blur', noBlur, true)
    onTestFinished(() => {
      window.removeEventListener('focusout', noBlur, true)
      window.removeEventListener('blur', noBlur, true)
    })
    await user.tab()
    await waitFor(() => expect(shown()).toEqual(['Edit Properties']))
    await user.keyboard('{Enter}')
    act(() => screen.getByRole('textbox', { name: 'Author' }).focus())
    await user.tab()
    await user.keyboard('{Enter}')
    expect(document.activeElement).toBe(edit)
    await waitFor(() => expect(shown()).toEqual(['Edit Properties']))
  })

  it('describes its button by the tooltip while it shows keys', async () => {
    const user = userEvent.setup()
    render(
      <Tooltip label="Help" keys="F1">
        <Button aria-label="Help" aria-describedby="why">
          ?
        </Button>
      </Tooltip>,
    )
    const help = screen.getByRole('button', { name: 'Help' })
    await user.tab()
    const tooltip = await screen.findByRole('tooltip')
    expect(help.getAttribute('aria-describedby')).toBe(`why ${tooltip.id}`)
  })
})
