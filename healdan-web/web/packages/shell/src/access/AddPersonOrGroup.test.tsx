// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { AddPersonOrGroup, type AddPersonOrGroupProps, type Found } from './AddPersonOrGroup'
import { permissionsOf } from './levels'

const GROUPS: Found[] = [
  { id: 20, name: 'Partners' },
  { id: 21, name: 'Paralegals' },
]
const PEOPLE: Found[] = [
  { id: 7, name: 'Pat Doyle', username: 'pat' },
  { id: 8, name: 'Priya Nair', username: 'priya' },
]

function draw(props: Partial<AddPersonOrGroupProps> = {}) {
  const searchGroups = vi.fn(async (q: string) => GROUPS.filter((one) => one.name.toLowerCase().startsWith(q)))
  const searchPeople = vi.fn(async (q: string) => PEOPLE.filter((one) => one.name.toLowerCase().startsWith(q)))
  const onAdd = vi.fn()
  const onClose = vi.fn()
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <AddPersonOrGroup searchGroups={searchGroups} searchPeople={searchPeople} exclude={{ groups: new Set(), people: new Set() }} onAdd={onAdd} onClose={onClose} {...props} />
    </QueryClientProvider>,
  )
  const dialog = screen.getByRole('dialog', { name: 'Add Person or Group' })
  return { searchGroups, searchPeople, onAdd, onClose, dialog, find: within(dialog).getByRole('combobox', { name: 'Find a Person or Group' }) }
}

const section = (name: string) => within(screen.getByRole('listbox')).getByRole('group', { name })
const offered = (name: string) => within(section(name)).getAllByRole('option').map((one) => one.textContent)

describe('AddPersonOrGroup', () => {
  it('asks both searches it was given once the typing pauses, not at each key', async () => {
    const { searchGroups, searchPeople, find } = draw()
    await userEvent.type(find, 'pa')
    await screen.findByRole('listbox')
    // Each with the query's signal, so a search nobody waits for any more is called off
    expect(searchGroups.mock.calls).toEqual([['pa', expect.any(AbortSignal)]])
    expect(searchPeople.mock.calls).toEqual([['pa', expect.any(AbortSignal)]])
    expect(offered('Groups')).toEqual(['Partners', 'Paralegals'])
    expect(offered('People')).toEqual(['Pat Doylepat'])
  })

  it('asks nothing for blank text', async () => {
    const { searchGroups, searchPeople, find } = draw()
    await userEvent.type(find, '   ')
    await new Promise((resolve) => setTimeout(resolve, 300))
    expect(searchGroups).not.toHaveBeenCalled()
    expect(searchPeople).not.toHaveBeenCalled()
  })

  it("doesn't offer a group or a person it's told to leave out", async () => {
    const { find } = draw({ exclude: { groups: new Set([20]), people: new Set([7]) } })
    await userEvent.type(find, 'p')
    await screen.findByRole('listbox')
    expect(offered('Groups')).toEqual(['Paralegals'])
    expect(offered('People')).toEqual(['Priya Nairpriya'])
  })

  it('adds the one picked at Read Only and closes', async () => {
    const { find, onAdd, onClose } = draw()
    await userEvent.type(find, 'pr')
    await userEvent.click(await screen.findByRole('option', { name: /Priya Nair/ }))
    expect(onAdd).toHaveBeenCalledWith({ key: 'u8', groupId: null, userId: 8, person: true, name: 'Priya Nair', owner: false, permissions: permissionsOf('read-only', 'folder') })
    await waitFor(() => expect(onClose).toHaveBeenCalled())
  })

  it("greys out one that can't be added, with the reason, and adds nothing when it's picked", async () => {
    const { find, onAdd } = draw({ disabledReason: (one) => (one.kind === 'group' && one.id === 21 ? 'Not on 1002.1. Add them there first.' : undefined) })
    await userEvent.type(find, 'pa')
    const paralegals = await screen.findByRole('option', { name: /Paralegals/ })
    expect(paralegals.hasAttribute('data-unavailable')).toBe(true)
    expect(paralegals.getAttribute('aria-disabled')).toBe('true')
    expect(paralegals.textContent).toBe('ParalegalsNot on 1002.1. Add them there first.')
    // The arrow keys reach it, so a screen reader reads why, and Enter adds nothing
    await userEvent.keyboard('{ArrowDown}{ArrowDown}')
    expect(find.getAttribute('aria-activedescendant')).toBe(paralegals.id)
    await userEvent.keyboard('{Enter}')
    expect(onAdd).not.toHaveBeenCalled()
    await userEvent.click(paralegals)
    expect(onAdd).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('option', { name: 'Partners' }))
    expect(onAdd).toHaveBeenCalledWith(expect.objectContaining({ key: 'g20', groupId: 20, person: false }))
  })
})
