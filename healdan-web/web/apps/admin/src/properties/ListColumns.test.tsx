// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { problem, propertiesClass, propertiesClasses, propertiesPage, propertiesRoutes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { slowAnswer } from '../test/slowAnswer'

type A = adminComponents['schemas']
type Sent = { query?: Record<string, unknown>; body?: unknown }

const main = () => screen.getByRole('main')
const panel = () => within(main()).getByRole('tabpanel', { name: 'List Columns' })
const classes = () => within(within(panel()).getByRole('table', { name: 'Class' })).getAllByRole('row').slice(1)
const marks = () => classes().map((row) => within(row).getAllByRole('cell').map((cell) => cell.textContent))
const group = (name: string) => within(panel()).getByRole('group', { name })
const shown = () => within(group('Shown')).getAllByRole('checkbox').map((box) => box.getAttribute('aria-label'))
const useStandard = () => within(panel()).getByRole('button', { name: 'Use Standard' }) as HTMLButtonElement

function recording(route: (request: Sent) => unknown) {
  const sent: Sent[] = []
  return {
    sent,
    route: (request: Sent) => {
      sent.push({ query: request.query, body: request.body })
      return route(request)
    },
  }
}

const withLayout = (over: Record<string, A['ListColumn'][]> = {}) =>
  propertiesPage({
    classes: [
      ...propertiesClasses.map((one) => (one.name === 'Pleadings' ? { ...one, columns: ['title', 'from', 'to', 'sent', 'docNumber'] as A['ListColumn'][] } : one)),
      ...Object.entries(over).map(([name, columns]) => propertiesClass(name, 0, [], { columns })),
    ],
  })

async function openColumns(page = withLayout(), routes: Record<string, unknown> = {}) {
  const server = propertiesRoutes(page)
  const rendered = await renderApp('/settings/properties?tab=columns', { ...server, ...routes })
  await within(main()).findByRole('tabpanel', { name: 'List Columns' })
  return { ...rendered, server }
}

describe('Settings > Properties > List Columns', () => {
  it('lists every Class in order, Standard or its count, and chooses the first', async () => {
    const { view } = await openColumns()
    expect(marks().map((cells) => cells.slice(0, 2))).toEqual([
      ['Agreements', 'Standard'],
      ['Correspondence', 'Standard'],
      ['Docs', 'Standard'],
      ['Email', 'Standard'],
      ['Pleadings', '5 columns'],
      ['Research', 'Standard'],
    ])
    expect(within(panel()).getByRole('button', { name: 'Agreements' }).getAttribute('aria-pressed')).toBe('true')
    await expectNoAxeViolations(view.container)
  })

  it('shows the standard columns ticked for a Class on Standard, with Use Standard disabled', async () => {
    await openColumns()
    expect(shown()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date'])
    expect(useStandard().disabled).toBe(true)
    expect(within(panel()).getByText('The columns a folder of this Class starts with. Each person can still change their own.')).toBeTruthy()
  })

  it('sends the whole list on the first change, and draws the answered page', async () => {
    const server = propertiesRoutes(withLayout())
    const puts = recording(server['PUT /v1/admin/properties/classes/columns'] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, 'PUT /v1/admin/properties/classes/columns': puts.route })
    await userEvent.click(within(group('More Columns')).getByRole('checkbox', { name: 'From' }))
    await waitFor(() => expect(puts.sent).toEqual([{ query: { class: 'Agreements' }, body: { columns: ['title', 'docNumber', 'version', 'author', 'edited', 'from'] } }]))
    await waitFor(() => expect(shown()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date', 'From']))
    expect(marks()[0]!.slice(0, 2)).toEqual(['Agreements', '6 columns'])
    expect(useStandard().disabled).toBe(false)
  })

  it('sends the whole new list for an untick and for Move Down on a Class with a layout', async () => {
    const server = propertiesRoutes(withLayout())
    const puts = recording(server['PUT /v1/admin/properties/classes/columns'] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, 'PUT /v1/admin/properties/classes/columns': puts.route })
    await userEvent.click(within(panel()).getByRole('button', { name: 'Pleadings' }))
    expect(shown()).toEqual(['Title', 'From', 'To', 'Sent', 'Doc #'])
    await userEvent.click(within(group('Shown')).getByRole('checkbox', { name: 'To' }))
    await waitFor(() => expect(puts.sent.at(-1)).toEqual({ query: { class: 'Pleadings' }, body: { columns: ['title', 'from', 'sent', 'docNumber'] } }))
    await waitFor(() => expect(shown()).toEqual(['Title', 'From', 'Sent', 'Doc #']))
    within(group('Shown')).getByRole('checkbox', { name: 'From' }).focus()
    await userEvent.click(within(panel()).getByRole('button', { name: 'Move Down' }))
    await waitFor(() => expect(puts.sent.at(-1)).toEqual({ query: { class: 'Pleadings' }, body: { columns: ['title', 'sent', 'from', 'docNumber'] } }))
    await waitFor(() => expect(shown()).toEqual(['Title', 'Sent', 'From', 'Doc #']))
  })

  it('Use Standard sends DELETE with the Class, and the row then reads Standard', async () => {
    const server = propertiesRoutes(withLayout())
    const clears = recording(server['DELETE /v1/admin/properties/classes/columns'] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, 'DELETE /v1/admin/properties/classes/columns': clears.route })
    await userEvent.click(within(panel()).getByRole('button', { name: 'Pleadings' }))
    await userEvent.click(useStandard())
    await waitFor(() => expect(clears.sent).toEqual([{ query: { class: 'Pleadings' }, body: undefined }]))
    await waitFor(() => expect(marks()[4]!.slice(0, 2)).toEqual(['Pleadings', 'Standard']))
    expect(shown()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date'])
  })

  it("previews the shown columns' names in order", async () => {
    await openColumns()
    await userEvent.click(within(panel()).getByRole('button', { name: 'Pleadings' }))
    expect(within(panel()).getByText('Preview').closest('p, div')!.textContent).toContain('Title | From | To | Sent | Doc #')
  })

  it('says a refusal as the Class tab does, and keeps the lists as the server last answered', async () => {
    const filing = 'People are filing just now, so nothing was changed. Try again in a moment.'
    await openColumns(withLayout(), { 'PUT /v1/admin/properties/classes/columns': problem(409, 'busy', filing) })
    await userEvent.click(within(group('More Columns')).getByRole('checkbox', { name: 'From' }))
    expect(await within(panel()).findByText(filing)).toBeTruthy()
    expect(shown()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date'])
  })

  it('sends a Class whose name holds a slash, a percent sign and an ampersand whole, in the query', async () => {
    const page = withLayout()
    page.classes.unshift(propertiesClass('R&D / 50%', 0))
    const server = propertiesRoutes(page)
    const puts = recording(server['PUT /v1/admin/properties/classes/columns'] as (r: Sent) => unknown)
    await openColumns(page, { ...server, 'PUT /v1/admin/properties/classes/columns': puts.route })
    await userEvent.click(within(group('More Columns')).getByRole('checkbox', { name: 'Sent' }))
    await waitFor(() => expect(puts.sent[0]!.query).toEqual({ class: 'R&D / 50%' }))
  })

  it('loses no change made while an earlier one is on its way: each is built from the list last sent', async () => {
    const server = propertiesRoutes(withLayout())
    const slow = slowAnswer<void>()
    let first = true
    const puts = recording(async (request) => {
      if (first) {
        first = false
        await slow.answered
      }
      return (server['PUT /v1/admin/properties/classes/columns'] as (r: Sent) => unknown)(request)
    })
    await openColumns(withLayout(), { ...server, 'PUT /v1/admin/properties/classes/columns': puts.route })
    await userEvent.click(within(group('More Columns')).getByRole('checkbox', { name: 'From' }))
    await userEvent.click(within(group('More Columns')).getByRole('checkbox', { name: 'Sent' }))
    slow.answer()
    await waitFor(() => expect(puts.sent).toHaveLength(2))
    expect(puts.sent[1]!.body).toEqual({ columns: ['title', 'docNumber', 'version', 'author', 'edited', 'from', 'sent'] })
    await waitFor(() => expect(shown()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date', 'From', 'Sent']))
  })

  it("forgets a refusal when another Class is chosen, so it isn't there on coming back", async () => {
    const filing = 'People are filing just now, so nothing was changed. Try again in a moment.'
    await openColumns(withLayout(), { 'PUT /v1/admin/properties/classes/columns': problem(409, 'busy', filing) })
    await userEvent.click(within(group('More Columns')).getByRole('checkbox', { name: 'From' }))
    expect(await within(panel()).findByText(filing)).toBeTruthy()
    await userEvent.click(within(panel()).getByRole('button', { name: 'Docs' }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Agreements' }))
    expect(within(panel()).queryByText(filing)).toBeNull()
  })
})
