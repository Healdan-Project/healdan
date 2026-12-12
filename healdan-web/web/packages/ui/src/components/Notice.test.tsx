// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import '../tokens.css'
import { Button } from './Button'
import { DialogButtons } from './DialogButtons'
import buttonsCss from './DialogButtons.module.css?raw'
import { Notice } from './Notice'

describe('Notice', () => {
  // The danger text's red in every app (owner, 2026-12-12): #9b1c11 in the light theme
  it('says a refusal in the danger text, as an alert', async () => {
    const { container } = render(<Notice>Delete is refused: the matter has documents on hold.</Notice>)
    const line = screen.getByRole('alert')
    expect(line.textContent).toBe('Delete is refused: the matter has documents on hold.')
    expect(getComputedStyle(line).color).toBe('rgb(155, 28, 17)')
    expect(line.querySelector('svg')).toBeNull()
    await expectNoAxeViolations(container)
  })

  it('draws the warning sign before the words when asked, hidden from assistive technology', () => {
    render(<Notice icon>Couldn't save the people who can use it.</Notice>)
    const line = screen.getByRole('alert')
    expect(line.textContent).toBe("Couldn't save the people who can use it.")
    expect(line.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true')
  })

  it("draws caution and information in their own colours, and neither is an alert", () => {
    render(
      <>
        <Notice tone="caution">Two documents are on hold.</Notice>
        <Notice tone="info" icon>
          Everyone in the group can use it.
        </Notice>
      </>,
    )
    expect(screen.queryByRole('alert')).toBeNull()
    expect(getComputedStyle(screen.getByText('Two documents are on hold.')).color).toBe('rgb(154, 91, 0)')
    expect(getComputedStyle(screen.getByText('Everyone in the group can use it.').parentElement!).color).toBe('rgb(110, 110, 115)')
  })

  it('takes a role of its own, an id, and the space its caller gives it', () => {
    render(
      <Notice tone="info" role="status" id="said" className="spaced">
        Saved.
      </Notice>,
    )
    const line = screen.getByRole('status')
    expect(line.id).toBe('said')
    expect(line.className).toMatch(/\bnoticeLine\b.*\bspaced\b/)
  })
})

describe('DialogButtons', () => {
  // Cancel first and the action last, at the right, in every app (owner, 2026-12-12)
  it('lays the buttons out at the end, in the order given', () => {
    render(
      <DialogButtons>
        <Button>Cancel</Button>
        <Button variant="default">Delete</Button>
      </DialogButtons>,
    )
    expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual(['Cancel', 'Delete'])
    const row = /\.dialogButtons\s*\{([^}]*)\}/.exec(buttonsCss)?.[1] ?? ''
    expect(row).toMatch(/justify-content:\s*flex-end/)
    expect(row).toMatch(/flex-wrap:\s*wrap/)
  })
})
