// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'

const main = () => screen.getByRole('main')

/** The list's funnel, however many filters it counts */
export const funnel = () => within(main()).getByRole('button', { name: /^Filters( \d+ in Use)?$/ })

/** The Filters pane beside the list, while it's open */
export const filtersPane = () => within(main()).getByRole('region', { name: 'Filters' })

/** Opens the Filters pane by its funnel */
export async function openFilters(): Promise<HTMLElement> {
  await userEvent.click(funnel())
  return filtersPane()
}

/** What the chips above the list say, in order; none while no filter is in use */
export function chips(): (string | null)[] {
  const group = within(main()).queryByRole('group', { name: 'Filters in Use' })
  return group ? Array.from(group.children).filter((one) => one.tagName === 'SPAN').map((chip) => chip.textContent) : []
}

/** Takes every filter off, by the chips' Clear All */
export const clearAll = () => userEvent.click(within(main()).getByRole('button', { name: 'Clear All' }))
