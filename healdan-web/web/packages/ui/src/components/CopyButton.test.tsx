// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { CopyButton } from './CopyButton'
import { clearToasts, ToastRegion } from './Toast'

const words = { label: 'Copy', copied: 'Copied the key', refused: "Couldn't copy the key. Select it and copy it yourself." }

describe('CopyButton', () => {
  afterEach(() => {
    act(clearToasts)
    vi.unstubAllGlobals()
  })

  it('can be an icon alone, named by its tooltip, which copies as the one in words does', async () => {
    const writeText = vi.fn(() => Promise.resolve())
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    const { container } = render(<CopyButton text="ABCD EFGH" {...words} label="Copy Details" iconOnly />)
    const button = screen.getByRole('button', { name: 'Copy Details' })
    expect(button.textContent).toBe('')
    await userEvent.click(button)
    expect(writeText).toHaveBeenCalledWith('ABCD EFGH')
    await expectNoAxeViolations(container)
  })

  it('puts the text on the clipboard and says so in a toast', async () => {
    const writeText = vi.fn(() => Promise.resolve())
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    const { container } = render(
      <>
        <CopyButton text="ABCD EFGH" {...words} />
        <ToastRegion />
      </>,
    )
    await userEvent.click(screen.getByRole('button', { name: 'Copy' }))
    expect(writeText).toHaveBeenCalledWith('ABCD EFGH')
    expect((await screen.findByRole('status')).textContent).toBe('Copied the key')
    expect(screen.queryByText(words.refused)).toBeNull()
    await expectNoAxeViolations(container)
  })

  it('reads the text at the press, when it is given as a function', async () => {
    const writeText = vi.fn(() => Promise.resolve())
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    let text = 'first'
    render(<CopyButton text={() => text} {...words} />)
    text = 'second'
    await userEvent.click(screen.getByRole('button', { name: 'Copy' }))
    expect(writeText).toHaveBeenCalledWith('second')
  })

  it('says beside the button when the browser refuses, and stops saying it once a copy works', async () => {
    const writeText = vi.fn<(text: string) => Promise<void>>().mockRejectedValueOnce(new DOMException('Write permission denied.', 'NotAllowedError')).mockResolvedValue(undefined)
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    const { container } = render(<CopyButton text="ABCD" {...words} />)
    await userEvent.click(screen.getByRole('button', { name: 'Copy' }))
    expect((await screen.findByRole('alert')).textContent).toBe(words.refused)
    await expectNoAxeViolations(container)
    await userEvent.click(screen.getByRole('button', { name: 'Copy' }))
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('takes a name of its own, where its words alone say less, and the focus when asked', () => {
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText: () => Promise.resolve() } })
    render(<CopyButton text="x" {...words} name="Copy the Redirect Address" autoFocus />)
    const button = screen.getByRole('button', { name: 'Copy the Redirect Address' })
    expect(button.textContent).toContain('Copy')
    expect(document.activeElement).toBe(button)
  })

  it("isn't drawn where the browser has no clipboard, as on a page that isn't secure", () => {
    vi.stubGlobal('navigator', { ...navigator, clipboard: undefined })
    const { container } = render(<CopyButton text="x" {...words} />)
    expect(container.textContent).toBe('')
  })
})
