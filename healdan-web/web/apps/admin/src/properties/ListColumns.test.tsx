// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { FOLDER_COLUMN_IDS } from '@healdan/shell'
import { expectNoAxeViolations } from '../test/axe'
import { problem, propertiesClass, propertiesClasses, propertiesPage, propertiesRoutes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { slowAnswer } from '../test/slowAnswer'
import { propertiesKeys } from './queries'

type A = adminComponents['schemas']
type Sent = { query?: Record<string, unknown>; body?: unknown }

const main = () => screen.getByRole('main')
const panel = () => within(main()).getByRole('tabpanel', { name: 'List Columns' })
const classes = () => within(within(panel()).getByRole('table', { name: 'Class' })).getAllByRole('row').slice(1)
const marks = () => classes().map((row) => within(row).getAllByRole('cell').map((cell) => cell.textContent))
const group = (name: string) => within(panel()).getByRole('group', { name })
const shown = () => within(group('Shown, in This Order')).getAllByRole('checkbox').map((box) => box.getAttribute('aria-label'))
const more = (name: string) => within(group('Available')).getByRole('checkbox', { name })
const inShown = (name: string) => within(group('Shown, in This Order')).getByRole('checkbox', { name })
const preview = () => within(within(panel()).getByRole('table', { name: 'Preview' }))
const headings = () => preview().getAllByRole('columnheader').map((cell) => cell.textContent)
const sampled = () => preview().getAllByRole('cell').map((cell) => cell.textContent)
const STANDARD = ['Title', 'Doc #', 'Version', 'Author', 'Edit Date']
const PUT = 'PUT /v1/admin/properties/classes/columns'
const DELETE = 'DELETE /v1/admin/properties/classes/columns'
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

/**
 * A route that holds every request until the test answers it (`answer(n)`, or `refuse(n, problem)`), then hands it to the
 * fake server, and counts how many were out at once for each Class
 */
function held(route: (request: Sent) => unknown) {
  const sent: Sent[] = []
  const gates: ReturnType<typeof slowAnswer<unknown>>[] = []
  // How many requests are out for each Class, and the most there ever were at once
  const out = new Map<unknown, number>()
  const most = new Map<unknown, number>()
  return {
    sent,
    most: (name: string) => most.get(name) ?? 0,
    answer: (n: number) => gates[n]!.answer(undefined),
    refuse: (n: number, error: unknown) => gates[n]!.answer(error),
    route: async (request: Sent) => {
      sent.push({ query: request.query, body: request.body })
      const gate = slowAnswer<unknown>()
      gates.push(gate)
      const scope = request.query?.class
      out.set(scope, (out.get(scope) ?? 0) + 1)
      most.set(scope, Math.max(most.get(scope) ?? 0, out.get(scope)!))
      try {
        // A route's answer that is an error is thrown, as the fake API throws one a route gives at once
        const refused = await gate.answered
        if (refused !== undefined) throw refused
        return route(request)
      } finally {
        out.set(scope, out.get(scope)! - 1)
      }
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

const invoiceColumns: A['PropertyColumn'][] = [
  { id: 'p.invoiceno', label: 'Invoice No', type: 'string', list: false },
  { id: 'p.due', label: 'Due', type: 'date', list: false },
]

/** The page with properties that apply to Pleadings alone, and the columns it has */
const withProperties = (columns: A['ListColumn'][] | null = null) =>
  propertiesPage({
    classes: propertiesClasses.map((one) => (one.name === 'Pleadings' ? { ...one, columns, propertyColumns: invoiceColumns } : one)),
  })

const choose = (name: string) => userEvent.click(within(panel()).getByRole('button', { name }))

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
    await userEvent.click(within(group('Available')).getByRole('checkbox', { name: 'From' }))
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
    await userEvent.click(within(group('Shown, in This Order')).getByRole('checkbox', { name: 'To' }))
    await waitFor(() => expect(puts.sent.at(-1)).toEqual({ query: { class: 'Pleadings' }, body: { columns: ['title', 'from', 'sent', 'docNumber'] } }))
    await waitFor(() => expect(shown()).toEqual(['Title', 'From', 'Sent', 'Doc #']))
    // A click on a shown column's name chooses it and hides nothing (#434): its row then holds Move Up and Move Down
    await userEvent.click(within(group('Shown, in This Order')).getByText('From'))
    expect(shown()).toEqual(['Title', 'From', 'Sent', 'Doc #'])
    await userEvent.click(within(panel()).getByRole('button', { name: 'Move Down' }))
    await waitFor(() => expect(puts.sent.at(-1)).toEqual({ query: { class: 'Pleadings' }, body: { columns: ['title', 'sent', 'from', 'docNumber'] } }))
    await waitFor(() => expect(shown()).toEqual(['Title', 'Sent', 'From', 'Doc #']))
  })

  it('carries no chosen column to another Class', async () => {
    await openColumns()
    await userEvent.click(within(group('Shown, in This Order')).getByText('Version'))
    expect(within(group('Shown, in This Order')).getByRole('button', { name: 'Move Up' })).toBeTruthy()
    await userEvent.click(within(panel()).getByRole('button', { name: 'Docs' }))
    expect(shown()).toEqual(STANDARD)
    expect(within(group('Shown, in This Order')).queryByRole('button', { name: 'Move Up' })).toBeNull()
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

  it('previews the shown columns in order, over a made-up document', async () => {
    await openColumns()
    await userEvent.click(within(panel()).getByRole('button', { name: 'Pleadings' }))
    expect(headings()).toEqual(['Title', 'From', 'To', 'Sent', 'Doc #'])
    // From, To and Sent are an email's, so the made-up document is one
    expect(sampled()).toEqual(['Charter terms for review.eml', 'Rowan Ellery', 'Dana Whitlock', 'Mar 2, 2026', '10412'])
  })

  it('says a refusal as the Class tab does, and keeps the lists as the server last answered', async () => {
    const filing = 'People are filing just now, so nothing was changed. Try again in a moment.'
    await openColumns(withLayout(), { 'PUT /v1/admin/properties/classes/columns': problem(409, 'busy', filing) })
    await userEvent.click(within(group('Available')).getByRole('checkbox', { name: 'From' }))
    expect(await within(panel()).findByText(filing)).toBeTruthy()
    expect(shown()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date'])
  })

  it('sends a Class whose name holds a slash, a percent sign and an ampersand whole, in the query', async () => {
    const page = withLayout()
    page.classes.unshift(propertiesClass('R&D / 50%', 0))
    const server = propertiesRoutes(page)
    const puts = recording(server['PUT /v1/admin/properties/classes/columns'] as (r: Sent) => unknown)
    await openColumns(page, { ...server, 'PUT /v1/admin/properties/classes/columns': puts.route })
    await userEvent.click(within(group('Available')).getByRole('checkbox', { name: 'Sent' }))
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
    await userEvent.click(within(group('Available')).getByRole('checkbox', { name: 'From' }))
    await userEvent.click(within(group('Available')).getByRole('checkbox', { name: 'Sent' }))
    slow.answer()
    await waitFor(() => expect(puts.sent).toHaveLength(2))
    expect(puts.sent[1]!.body).toEqual({ columns: ['title', 'docNumber', 'version', 'author', 'edited', 'from', 'sent'] })
    await waitFor(() => expect(shown()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'Edit Date', 'From', 'Sent']))
  })

  it("forgets a refusal when another Class is chosen, so it isn't there on coming back", async () => {
    const filing = 'People are filing just now, so nothing was changed. Try again in a moment.'
    await openColumns(withLayout(), { 'PUT /v1/admin/properties/classes/columns': problem(409, 'busy', filing) })
    await userEvent.click(within(group('Available')).getByRole('checkbox', { name: 'From' }))
    expect(await within(panel()).findByText(filing)).toBeTruthy()
    await userEvent.click(within(panel()).getByRole('button', { name: 'Docs' }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Agreements' }))
    expect(within(panel()).queryByText(filing)).toBeNull()
  })

  it('says one column in the singular', async () => {
    await openColumns(withLayout({ Memos: ['title'] }))
    expect(marks().at(-1)!.slice(0, 2)).toEqual(['Memos', '1 column'])
  })

  it('draws a tick at once, before the server answers', async () => {
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route })
    await userEvent.click(more('From'))
    expect(shown()).toEqual([...STANDARD, 'From'])
    expect(marks()[0]!.slice(0, 2)).toEqual(['Agreements', '6 columns'])
    expect(headings()).toEqual([...STANDARD, 'From'])
    expect(useStandard().disabled).toBe(false)
    expect(puts.sent).toHaveLength(1)
    puts.answer(0)
    await waitFor(() => expect(server.page().classes[0]!.columns).toEqual(['title', 'docNumber', 'version', 'author', 'edited', 'from']))
    expect(shown()).toEqual([...STANDARD, 'From'])
  })

  it('sends three quick changes in two requests while the first is slow, the last with all three', async () => {
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route })
    await userEvent.click(more('From'))
    await userEvent.click(more('To'))
    await userEvent.click(more('Sent'))
    expect(shown()).toEqual([...STANDARD, 'From', 'To', 'Sent'])
    expect(puts.sent).toHaveLength(1)
    puts.answer(0)
    await waitFor(() => expect(puts.sent).toHaveLength(2))
    expect(puts.sent[1]!.body).toEqual({ columns: ['title', 'docNumber', 'version', 'author', 'edited', 'from', 'to', 'sent'] })
    puts.answer(1)
    await waitFor(() => expect(server.page().classes[0]!.columns).toHaveLength(8))
    expect(shown()).toEqual([...STANDARD, 'From', 'To', 'Sent'])
    expect(marks()[0]!.slice(0, 2)).toEqual(['Agreements', '8 columns'])
    expect(puts.sent).toHaveLength(2)
    expect(puts.most('Agreements')).toBe(1)
  })

  it("after a refusal shows the server's last good list, keeps saying it, and builds the next change from that list", async () => {
    const filing = 'People are filing just now, so nothing was changed. Try again in a moment.'
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route })
    await userEvent.click(more('From'))
    await userEvent.click(more('To'))
    await userEvent.click(more('Sent'))
    puts.answer(0)
    await waitFor(() => expect(puts.sent).toHaveLength(2))
    puts.refuse(1, problem(409, 'busy', filing))
    expect(await within(panel()).findByText(filing)).toBeTruthy()
    await waitFor(() => expect(shown()).toEqual([...STANDARD, 'From']))
    expect(marks()[0]!.slice(0, 2)).toEqual(['Agreements', '6 columns'])
    // The page read again after the 409 changes nothing: the refusal stays until the Class's next change
    await waitFor(() => expect(server.page().classes[0]!.columns).toHaveLength(6))
    expect(within(panel()).getByText(filing)).toBeTruthy()
    await userEvent.click(inShown('Author'))
    expect(within(panel()).queryByText(filing)).toBeNull()
    expect(puts.sent).toHaveLength(3)
    expect(puts.sent[2]!.body).toEqual({ columns: ['title', 'docNumber', 'version', 'edited', 'from'] })
    puts.answer(2)
    await waitFor(() => expect(server.page().classes[0]!.columns).toEqual(['title', 'docNumber', 'version', 'edited', 'from']))
    expect(shown()).toEqual(['Title', 'Doc #', 'Version', 'Edit Date', 'From'])
  })

  it("loses no change made on coming back to a Class whose request is out, and never overlaps the Class's requests", async () => {
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route })
    await userEvent.click(more('From'))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Docs' }))
    await userEvent.click(more('To'))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Agreements' }))
    expect(shown()).toEqual([...STANDARD, 'From'])
    await userEvent.click(more('Sent'))
    expect(shown()).toEqual([...STANDARD, 'From', 'Sent'])
    // One request at a time for the whole tab, as each answer is the whole page: Docs' waits for Agreements' first
    expect(puts.sent.map((one) => one.query)).toEqual([{ class: 'Agreements' }])
    puts.answer(0)
    await waitFor(() => expect(puts.sent).toHaveLength(2))
    expect(puts.sent[1]).toEqual({ query: { class: 'Docs' }, body: { columns: ['title', 'docNumber', 'version', 'author', 'edited', 'to'] } })
    expect(shown()).toEqual([...STANDARD, 'From', 'Sent'])
    puts.answer(1)
    await waitFor(() => expect(puts.sent).toHaveLength(3))
    expect(puts.sent[2]).toEqual({ query: { class: 'Agreements' }, body: { columns: ['title', 'docNumber', 'version', 'author', 'edited', 'from', 'sent'] } })
    puts.answer(2)
    await waitFor(() => expect(marks().map((cells) => cells.slice(0, 2))[2]).toEqual(['Docs', '6 columns']))
    await waitFor(() => expect(server.page().classes[0]!.columns).toHaveLength(7))
    expect(marks()[0]!.slice(0, 2)).toEqual(['Agreements', '7 columns'])
    expect(shown()).toEqual([...STANDARD, 'From', 'Sent'])
    expect(puts.most('Agreements')).toBe(1)
  })

  it('sends the other Classes\' changes after one is refused', async () => {
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route })
    await userEvent.click(more('From'))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Docs' }))
    await userEvent.click(more('To'))
    puts.refuse(0, problem(500, 'internal', 'Something went wrong'))
    await waitFor(() => expect(puts.sent).toHaveLength(2))
    expect(puts.sent[1]!.query).toEqual({ class: 'Docs' })
    puts.answer(1)
    await waitFor(() => expect(server.page().classes[2]!.columns).toHaveLength(6))
    expect(marks()[0]!.slice(0, 2)).toEqual(['Agreements', 'Standard'])
    expect(shown()).toEqual([...STANDARD, 'To'])
  })

  it('says a refusal of a Class no longer on screen in a toast that names it, and not under the Class chosen', async () => {
    const filing = 'Settings are being saved just now. Try again in a moment.'
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route })
    await userEvent.click(more('From'))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Docs' }))
    puts.refuse(0, problem(409, 'busy', filing))
    expect(await screen.findByText(`The list columns of Agreements couldn't be saved. ${filing}`)).toBeTruthy()
    expect(within(panel()).queryByText(filing)).toBeNull()
    expect(marks()[0]!.slice(0, 2)).toEqual(['Agreements', 'Standard'])
  })

  it('says a refusal that comes once the tab is left in a toast', async () => {
    const filing = 'Settings are being saved just now. Try again in a moment.'
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route })
    await userEvent.click(more('From'))
    await userEvent.click(within(main()).getByRole('tab', { name: 'Built In' }))
    await within(main()).findByRole('tabpanel', { name: 'Built In' })
    puts.refuse(0, problem(409, 'busy', filing))
    expect(await screen.findByText(`The list columns of Agreements couldn't be saved. ${filing}`)).toBeTruthy()
  })

  it('never draws the list from before a saved change, and keeps the focus on the column', async () => {
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route })
    more('From').focus()
    await userEvent.keyboard(' ')
    const box = inShown('From')
    expect(document.activeElement).toBe(box)
    puts.answer(0)
    await waitFor(() => expect(server.page().classes[0]!.columns).toHaveLength(6))
    await new Promise((done) => setTimeout(done, 50))
    // The same tick box: its row was never taken out of the page
    expect(inShown('From')).toBe(box)
    expect(document.activeElement).toBe(box)
    await userEvent.keyboard('{Alt>}{ArrowUp}{/Alt}')
    expect(shown()).toEqual(['Title', 'Doc #', 'Version', 'Author', 'From', 'Edit Date'])
  })

  it("puts the focus back on the column's tick box after a refusal", async () => {
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route })
    more('From').focus()
    await userEvent.keyboard(' ')
    puts.refuse(0, problem(500, 'internal', 'Something went wrong'))
    await waitFor(() => expect(shown()).toEqual(STANDARD))
    expect(document.activeElement).toBe(more('From'))
  })

  it('Use Standard while a change is on its way sends the DELETE after it, and ends on Standard', async () => {
    const server = propertiesRoutes(withLayout())
    const puts = held(server[PUT] as (r: Sent) => unknown)
    const clears = recording(server[DELETE] as (r: Sent) => unknown)
    await openColumns(withLayout(), { ...server, [PUT]: puts.route, [DELETE]: clears.route })
    await userEvent.click(within(panel()).getByRole('button', { name: 'Pleadings' }))
    await userEvent.click(inShown('To'))
    await userEvent.click(useStandard())
    expect(shown()).toEqual(STANDARD)
    expect(marks()[4]!.slice(0, 2)).toEqual(['Pleadings', 'Standard'])
    expect(useStandard().disabled).toBe(true)
    expect(clears.sent).toHaveLength(0)
    puts.answer(0)
    await waitFor(() => expect(clears.sent).toEqual([{ query: { class: 'Pleadings' }, body: undefined }]))
    await waitFor(() => expect(server.page().classes[4]!.columns).toBeNull())
    expect(marks()[4]!.slice(0, 2)).toEqual(['Pleadings', 'Standard'])
    expect(shown()).toEqual(STANDARD)
    expect(puts.sent).toHaveLength(1)
  })

  it('shows the first Class once a page answer no longer has the Class chosen', async () => {
    const { server, queryClient } = await openColumns()
    await userEvent.click(within(panel()).getByRole('button', { name: 'Pleadings' }))
    expect(within(panel()).getByRole('heading', { name: 'Pleadings' })).toBeTruthy()
    server.page().classes = server.page().classes.filter((one) => one.name !== 'Pleadings')
    await queryClient.invalidateQueries({ queryKey: propertiesKeys.page })
    await waitFor(() => expect(within(panel()).queryByRole('button', { name: 'Pleadings' })).toBeNull())
    expect(within(panel()).getByRole('button', { name: 'Agreements' }).getAttribute('aria-pressed')).toBe('true')
    expect(within(panel()).getByRole('heading', { name: 'Agreements' })).toBeTruthy()
    expect(shown()).toEqual(STANDARD)
  })

  it('offers a Class its properties under their heading', async () => {
    const { view } = await openColumns(withProperties())
    await choose('Pleadings')
    const properties = within(group('Available')).getByRole('group', { name: 'Properties of Pleadings' })
    expect(within(properties).getAllByRole('checkbox').map((box) => box.getAttribute('aria-label'))).toEqual(['Invoice No', 'Due'])
    await expectNoAxeViolations(view.container)
  })

  it('saves a property column', async () => {
    const server = propertiesRoutes(withProperties())
    const puts = recording(server[PUT] as (r: Sent) => unknown)
    await openColumns(withProperties(), { ...server, [PUT]: puts.route })
    await choose('Pleadings')
    await userEvent.click(more('Invoice No'))
    await waitFor(() => expect(puts.sent).toEqual([{ query: { class: 'Pleadings' }, body: { columns: ['title', 'docNumber', 'version', 'author', 'edited', 'p.invoiceno'] } }]))
    await waitFor(() => expect(shown()).toEqual([...STANDARD, 'Invoice No']))
    expect(marks()[4]!.slice(0, 2)).toEqual(['Pleadings', '6 columns'])
  })

  it('the preview names it by its label', async () => {
    await openColumns(withProperties(['title', 'p.due', 'docNumber']))
    await choose('Pleadings')
    expect(marks()[4]!.slice(0, 2)).toEqual(['Pleadings', '3 columns'])
    expect(shown()).toEqual(['Title', 'Due', 'Doc #'])
    expect(headings()).toEqual(['Title', 'Due', 'Doc #'])
    expect(sampled()).toEqual(['Charter Agreement.docx', 'Mar 16, 2026', '10412'])
  })

  it('previews a value for every column a Class can show, a List its first choice', async () => {
    const kinds: A['PropertyColumn'][] = [
      { id: 'p.privilege', label: 'Privilege', type: 'string', list: true },
      { id: 'p.counterparty', label: 'Counterparty', type: 'string', list: false },
      { id: 'p.pages', label: 'Pages', type: 'integer', list: false },
      { id: 'p.amount', label: 'Amount', type: 'decimal', list: false },
      { id: 'p.signed', label: 'Signed', type: 'boolean', list: false },
      { id: 'p.partner', label: 'Partner', type: 'user', list: false },
    ]
    const columns = [...FOLDER_COLUMN_IDS, ...kinds.map((kind) => kind.id)] as A['ListColumn'][]
    const page = propertiesPage({ classes: propertiesClasses.map((one) => (one.name === 'Pleadings' ? { ...one, columns, propertyColumns: kinds } : one)) })
    const { view } = await openColumns(page)
    await choose('Pleadings')
    expect(headings()).toHaveLength(columns.length)
    expect(sampled().filter((text) => text === '')).toEqual([])
    expect(sampled().slice(-6)).toEqual(['None', 'Sample text', '12', '1250.5', 'Yes', 'Dana Whitlock'])
    // The Class's own words
    expect(sampled().slice(11, 13)).toEqual(['Pleadings', 'Claim'])
    // Nothing is left to offer
    expect(within(panel()).queryByRole('group', { name: 'Available' })).toBeNull()
    await expectNoAxeViolations(view.container)
  })

  it("another Class isn't offered it", async () => {
    await openColumns(withProperties())
    await choose('Pleadings')
    expect(more('Invoice No')).toBeTruthy()
    await choose('Docs')
    expect(within(group('Available')).queryByRole('checkbox', { name: 'Invoice No' })).toBeNull()
    expect(within(group('Available')).queryByRole('group')).toBeNull()
  })
})
