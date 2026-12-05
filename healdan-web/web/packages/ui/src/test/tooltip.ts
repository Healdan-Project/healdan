// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect } from 'vitest'

/**
 * Points at a button (or, while it is disabled, at the box round it, which takes the pointer for it) and gives the words
 * of its tooltip once it shows, then takes the pointer away and waits for it to go. A modal hides what is outside it from
 * a screen reader, a tooltip too, so it is looked for hidden or not.
 */
export async function tooltipOf(button: HTMLElement): Promise<string> {
  const user = userEvent.setup()
  const target = button.hasAttribute('disabled') ? button.parentElement! : button
  await user.hover(target)
  const text = (await screen.findByRole('tooltip', { hidden: true }, { timeout: 2000 })).textContent ?? ''
  await user.unhover(target)
  await waitFor(() => expect(screen.queryByRole('tooltip', { hidden: true })).toBeNull(), { timeout: 2000 })
  return text
}
