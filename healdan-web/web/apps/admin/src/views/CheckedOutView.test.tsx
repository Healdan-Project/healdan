// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { formatDateTime } from '@healdan/ui'
import { expectNoAxeViolations } from '../test/axe'
import { checkoutList, checkoutRoutes, jamieRow, peopleRoutes, priyaRow, problem, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { chips, clearAll, funnel, openFilters } from '../test/filters'

const main = () => screen.getByRole('main')
const pane = () => screen.getByRole('navigation', { name: 'Navigation' })
const table = () => within(main()).getByRole('grid', { name: 'Checked Out' })
const rows = () => within(table()).getAllByRole('row').slice(1)
const titles = () => rows().map((row) => within(row).getAllByRole('rowheader')[0]?.textContent)
const cellsOf = (row: HTMLElement) => Array.from(row.querySelectorAll('[role="rowheader"], [role="gridcell"]'), (cell) => cell.textContent)
const rowOf = (title: string) => rows().find((row) => within(row).getAllByRole('rowheader')[0]?.textContent === title)!
const queries = (api: { callsTo: (pattern: string) => { query?: Record<string, unknown> }[] }) => api.callsTo('GET /v1/admin/checkouts').map((call) => call.query)

async function openCheckedOut(path = '/checked-out', over: Routes = {}) {
  const fake = checkoutRoutes()
  const rendered = await renderApp(path, { ...peopleRoutes(), ...fake, ...over })
  await within(await within(main()).findByRole('grid', { name: 'Checked Out' })).findAllByRole('rowheader')
  return { ...rendered, fake }
}

/** Focuses a row and selects it with Space, then extends the selection to the next rows with Shift+Down */
async function selectRows(title: string, more = 0) {
  act(() => rowOf(title).focus())
  await userEvent.keyboard(' ')
  for (let i = 0; i < more; i++) await userEvent.keyboard('{Shift>}{ArrowDown}{/Shift}')
}

describe('Checked Out', () => {
  it("lists everyone's check-outs, oldest first, with who has each and what holds it, and marks one over 30 days old", async () => {
    const { api, view, fake } = await openCheckedOut()
    expect(within(main()).getByRole('heading', { level: 1, name: 'Checked Out' })).toBeTruthy()
    expect(within(table()).getAllByRole('columnheader').map((one) => one.textContent)).toEqual(['Doc #', 'Title', 'Matter', 'Checked Out To', 'Held By', 'Since', 'Actions'])
    // The rows the fake served, not new ones: their times are worked out from the clock, which may have moved on a minute
    const [jamie, tom, priya, own] = fake.rows()
    expect(rows().map(cellsOf)).toEqual([
      ['# 10098', 'Heads of Terms.docx', '1003.1 – Series A Investment', 'Jamie Clarke', 'Healdan Helper on MacBook, in Word', `${formatDateTime(jamie!.since!)}, 41 days ago`, 'Release…'],
      ['# 10391', 'Costs Schedule.xlsx', '1002.2 – Employment Tribunal', 'Tom Reeve', 'The browser', formatDateTime(tom!.since!), 'Release…'],
      ['# 10412', 'Witness Statement.docx', '1001.1 – Charter Dispute', 'Priya Nair', 'Healdan Helper on ThinkPad, in LibreOffice', formatDateTime(priya!.since!), 'Release…'],
      ['# 10405', 'Letter to Counterparty.docx', '', 'Alex Morgan', 'Healdan Helper on Surface, in Word', formatDateTime(own!.since!), 'Release…'],
    ])
    // The old one is marked, in words as well as the dot's colour; the others aren't
    expect(rowOf('Heads of Terms.docx').querySelector('[data-status="attention"]')).not.toBeNull()
    expect(rowOf('Costs Schedule.xlsx').querySelector('[data-status]')).toBeNull()
    // Who has it links to their page, and the matter to its own
    expect(within(rowOf('Heads of Terms.docx')).getByRole('link', { name: 'Jamie Clarke' }).getAttribute('href')).toBe(`/admin/users/${jamieRow.id}`)
    expect(within(rowOf('Heads of Terms.docx')).getByRole('link', { name: '1003.1 – Series A Investment' }).getAttribute('href')).toBe('/admin/matters/31')
    expect(within(main()).getByText('4 Documents')).toBeTruthy()
    expect(queries(api)).toEqual([{ offset: 0, limit: 100 }])
    // Under Monitoring, after Background Jobs, and marked as open
    const monitoring = within(pane()).getByRole('region', { name: 'Monitoring' })
    expect(within(monitoring).getAllByRole('link').map((link) => link.getAttribute('href'))).toEqual(['/admin/errors', '/admin/server-log', '/admin/audit', '/admin/jobs', '/admin/checked-out', '/admin/signed-in'])
    expect(within(monitoring).getByRole('link', { name: 'Checked Out' }).getAttribute('aria-current')).toBe('page')
    await expectNoAxeViolations(view.container)
  })

  it("sorts by Doc #, Title, Checked Out To and Since on the server, the order in the address", async () => {
    const { api, router } = await openCheckedOut()
    expect(within(table()).getByRole('columnheader', { name: /Since/ }).getAttribute('aria-sort')).toBe('ascending')
    await userEvent.click(within(table()).getByRole('columnheader', { name: /Title/ }))
    await waitFor(() => expect(router.state.location.search).toEqual({ sort: 'title', order: 'asc' }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ sort: 'title', order: 'asc', offset: 0, limit: 100 }))
    await waitFor(() => expect(titles()).toEqual(['Costs Schedule.xlsx', 'Heads of Terms.docx', 'Letter to Counterparty.docx', 'Witness Statement.docx']))
    await userEvent.click(within(table()).getByRole('columnheader', { name: /Checked Out To/ }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ sort: 'checkedOutTo', order: 'asc', offset: 0, limit: 100 }))
    await userEvent.click(within(table()).getByRole('columnheader', { name: /Doc #/ }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ sort: 'docNumber', order: 'asc', offset: 0, limit: 100 }))
    // Since, the newest first at its first press
    await userEvent.click(within(table()).getByRole('columnheader', { name: /Since/ }))
    await waitFor(() => expect(router.state.location.search).toEqual({ sort: 'since', order: 'desc' }))
    await waitFor(() => expect(titles()[0]).toBe('Letter to Counterparty.docx'))
    // Matter and Held By don't sort
    expect(within(table()).getByRole('columnheader', { name: 'Matter' }).getAttribute('aria-sort')).toBeNull()
    expect(within(table()).getByRole('columnheader', { name: 'Held By' }).getAttribute('aria-sort')).toBeNull()
  })

  it('filters by a person and a matter, each a search, and by Older Than; Clear All takes them off', async () => {
    const { api, router } = await openCheckedOut()
    await openFilters()
    await userEvent.type(within(main()).getByRole('combobox', { name: 'Person' }), 'pri')
    await userEvent.click(await screen.findByRole('option', { name: /Priya Nair/ }))
    await waitFor(() => expect(router.state.location.search).toEqual({ user: String(priyaRow.id) }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ user: priyaRow.id, offset: 0, limit: 100 }))
    await waitFor(() => expect(titles()).toEqual(['Witness Statement.docx']))

    await userEvent.type(within(main()).getByRole('combobox', { name: 'Matter' }), '1003')
    await userEvent.click(await screen.findByRole('option', { name: /1003\.1/ }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ user: priyaRow.id, matter: 31, offset: 0, limit: 100 }))
    await waitFor(() => expect(within(main()).getByText('No check-out matches these filters.')).toBeTruthy())

    expect(chips()).toEqual(['Person: Priya Nair', expect.stringMatching(/^Matter: 1003\.1/)])
    await clearAll()
    await waitFor(() => expect(router.state.location.search).toEqual({}))
    await waitFor(() => expect(titles()).toHaveLength(4))

    const older = within(main()).getByRole('radiogroup', { name: 'Older Than' })
    expect(within(older).getAllByRole('radio').map((one) => one.closest('label')?.textContent)).toEqual(['Any Age', '7 Days', '30 Days', '90 Days'])
    await userEvent.click(within(older).getByRole('radio', { name: '30 Days' }))
    await waitFor(() => expect(router.state.location.search).toEqual({ olderThan: '30' }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ olderThan: 30, offset: 0, limit: 100 }))
    await waitFor(() => expect(titles()).toEqual(['Heads of Terms.docx']))
  })

  it('reads its filters and order from the address, the person by name, and ignores what it can\'t read', async () => {
    const { api } = await openCheckedOut(`/checked-out?user=${jamieRow.id}&olderThan=30&sort=nope&order=up&matter=x`)
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ user: jamieRow.id, olderThan: 30, offset: 0, limit: 100 }))
    await openFilters()
    await waitFor(() => expect((within(main()).getByRole('combobox', { name: 'Person' }) as HTMLInputElement).value).toBe('Jamie Clarke'))
    expect((within(main()).getByRole('radio', { name: '30 Days' }) as HTMLInputElement).checked).toBe(true)
  })

  it("asks before releasing a row, in the words a person's page uses, and releases it through the public route", async () => {
    const { api, view } = await openCheckedOut()
    await userEvent.click(within(rowOf('Witness Statement.docx')).getByRole('button', { name: 'Release Witness Statement.docx' }))
    const question = await screen.findByRole('alertdialog', { name: 'Release Witness Statement.docx?' })
    expect(question.textContent).toContain("Priya Nair's check-out ends. What they haven't saved to Healdan from Healdan Helper on ThinkPad is lost, and Healdan Helper on ThinkPad can't save to it again.")
    await expectNoAxeViolations(view.container)
    await userEvent.click(within(question).getByRole('button', { name: 'Release' }))
    expect(await screen.findByText('Released Witness Statement.docx')).toBeTruthy()
    // Someone else's, released as an administrator may: no computer is named
    expect(api.callsTo('DELETE /v1/documents/10412/checkout').map((call) => call.query)).toEqual([undefined])
    await waitFor(() => expect(titles()).toEqual(['Heads of Terms.docx', 'Costs Schedule.xlsx', 'Letter to Counterparty.docx']))
    expect(queries(api).length).toBeGreaterThan(1)
  })

  it('says a check-out in the browser has no computer, and releases your own held on a computer by naming it', async () => {
    const { api } = await openCheckedOut()
    await userEvent.click(within(rowOf('Costs Schedule.xlsx')).getByRole('button', { name: 'Release Costs Schedule.xlsx' }))
    const browser = await screen.findByRole('alertdialog', { name: 'Release Costs Schedule.xlsx?' })
    expect(browser.textContent).toContain("Tom Reeve's check-out ends. What they haven't saved to Healdan is lost.")
    await userEvent.click(within(browser).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: /^Release .*\?$/ })).toBeNull())
    expect(api.callsTo('DELETE /v1/documents/*/checkout')).toEqual([])

    await userEvent.click(within(rowOf('Letter to Counterparty.docx')).getByRole('button', { name: 'Release Letter to Counterparty.docx' }))
    const own = await screen.findByRole('alertdialog', { name: 'Release Letter to Counterparty.docx?' })
    await userEvent.click(within(own).getByRole('button', { name: 'Release' }))
    expect(await screen.findByText('Released Letter to Counterparty.docx')).toBeTruthy()
    expect(api.callsTo('DELETE /v1/documents/10405/checkout')[0]?.query).toEqual({ elsewhere: 'win-5a1d' })
  })

  it('releases several chosen rows at once, after one question that names each', async () => {
    const { api, view } = await openCheckedOut()
    const releaseChosen = () => within(main()).getByRole('button', { name: 'Release Chosen…' })
    expect(releaseChosen().hasAttribute('disabled')).toBe(true)
    await selectRows('Heads of Terms.docx', 1)
    await waitFor(() => expect(releaseChosen().hasAttribute('disabled')).toBe(false))
    await userEvent.click(releaseChosen())
    const question = await screen.findByRole('alertdialog', { name: 'Release 2 Check-Outs?' })
    expect(within(question).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Heads of Terms.docx, checked out to Jamie Clarke on Healdan Helper on MacBook',
      'Costs Schedule.xlsx, checked out to Tom Reeve',
    ])
    expect(question.textContent).toContain("Each check-out ends. What its holder hasn't saved to Healdan is lost, and a computer that held one can't save to it again.")
    await expectNoAxeViolations(view.container)
    await userEvent.click(within(question).getByRole('button', { name: 'Release' }))
    expect(await screen.findByText('Released 2 documents')).toBeTruthy()
    expect(api.callsTo('DELETE /v1/documents/*/checkout').map((call) => call.path)).toEqual(['/v1/documents/10098/checkout', '/v1/documents/10391/checkout'])
    await waitFor(() => expect(titles()).toEqual(['Witness Statement.docx', 'Letter to Counterparty.docx']))
    await waitFor(() => expect(releaseChosen().hasAttribute('disabled')).toBe(true))
  })

  it("keeps in the question what a refusal left, saying why, and releases the rest at a second press", async () => {
    let refuse = true
    const fake = checkoutRoutes()
    const { api } = await openCheckedOut('/checked-out', {
      ...fake,
      'DELETE /v1/documents/10391/checkout': () => (refuse ? problem(409, 'checked-out', 'Held by another.') : { docNumber: 10391 }),
    })
    await selectRows('Heads of Terms.docx', 1)
    await userEvent.click(within(main()).getByRole('button', { name: 'Release Chosen…' }))
    const question = await screen.findByRole('alertdialog', { name: 'Release 2 Check-Outs?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Release' }))
    // The first went; the second stays in the question, which says why
    expect(await screen.findByText('Released Heads of Terms.docx')).toBeTruthy()
    const left = await screen.findByRole('alertdialog', { name: 'Release Costs Schedule.xlsx?' })
    expect(within(left).getByRole('alert')).toBeTruthy()
    refuse = false
    await userEvent.click(within(left).getByRole('button', { name: 'Release' }))
    expect(await screen.findByText('Released Costs Schedule.xlsx')).toBeTruthy()
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: /^Release .*\?$/ })).toBeNull())
    expect(api.callsTo('DELETE /v1/documents/10391/checkout')).toHaveLength(2)
  })

  it('tries every chosen row, keeps only the refused ones in the question with each reason, and drops one gone with a toast', async () => {
    // Its answer held back while `gate.held` is set, then refused
    const gate: { held?: Promise<void> } = {}
    const { api } = await openCheckedOut('/checked-out', {
      'DELETE /v1/documents/10098/checkout': async () => {
        await gate.held
        throw problem(409, 'refused', 'Held on another computer now.')
      },
      'DELETE /v1/documents/10391/checkout': problem(404, 'not-found'),
    })
    await selectRows('Heads of Terms.docx', 2)
    await userEvent.click(within(main()).getByRole('button', { name: 'Release Chosen…' }))
    const question = await screen.findByRole('alertdialog', { name: 'Release 3 Check-Outs?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Release' }))
    // The one after the refusal is released all the same, and the one gone is said, not refused
    expect(await screen.findByText('Released Witness Statement.docx')).toBeTruthy()
    expect(await screen.findByText('Costs Schedule.xlsx is no longer checked out')).toBeTruthy()
    const left = await screen.findByRole('alertdialog', { name: 'Release Heads of Terms.docx?' })
    expect(within(left).getByRole('alert').textContent).toBe('Held on another computer now.')
    // A second press tries only the one refused, the reason gone while it does
    const answered: { resolve?: () => void } = {}
    gate.held = new Promise<void>((resolve) => (answered.resolve = resolve))
    await userEvent.click(within(left).getByRole('button', { name: 'Release' }))
    await waitFor(() => expect(within(left).queryByRole('alert')).toBeNull())
    answered.resolve?.()
    expect(await within(left).findByRole('alert')).toBeTruthy()
    await waitFor(() => expect(api.callsTo('DELETE /v1/documents/10098/checkout')).toHaveLength(2))
    expect(api.callsTo('DELETE /v1/documents/10391/checkout')).toHaveLength(1)
    expect(api.callsTo('DELETE /v1/documents/10412/checkout')).toHaveLength(1)
    await userEvent.click(within(left).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(titles()).toEqual(['Heads of Terms.docx', 'Costs Schedule.xlsx', 'Letter to Counterparty.docx']))
  })

  it('gives the focus to the heading once the row released has gone, and to the funnel once Clear All has', async () => {
    await openCheckedOut('/checked-out?olderThan=7')
    const heading = within(main()).getByRole('heading', { level: 1, name: 'Checked Out' })
    await userEvent.click(within(rowOf('Heads of Terms.docx')).getByRole('button', { name: 'Release Heads of Terms.docx' }))
    await userEvent.click(within(await screen.findByRole('alertdialog', { name: 'Release Heads of Terms.docx?' })).getByRole('button', { name: 'Release' }))
    await waitFor(() => expect(within(main()).getByText('No check-out matches these filters.')).toBeTruthy())
    await waitFor(() => expect(document.activeElement).toBe(heading))

    await clearAll()
    await waitFor(() => expect(document.activeElement).toBe(funnel()))
  })

  it('lets the chosen rows go when the order or a filter changes, as another list comes', async () => {
    await openCheckedOut()
    const releaseChosen = () => within(main()).getByRole('button', { name: 'Release Chosen…' })
    await selectRows('Heads of Terms.docx', 1)
    await waitFor(() => expect(releaseChosen().hasAttribute('disabled')).toBe(false))
    await userEvent.click(within(table()).getByRole('columnheader', { name: /Title/ }))
    await waitFor(() => expect(releaseChosen().hasAttribute('disabled')).toBe(true))
    expect(rows().filter((row) => row.getAttribute('aria-selected') === 'true')).toEqual([])
  })

  it('says nothing is checked out, and keeps its rows while a new read fails', async () => {
    let failing = false
    const { view } = await openCheckedOut('/checked-out', {
      'GET /v1/admin/checkouts': ({ query }: { query?: Record<string, unknown> }) => (failing ? problem(500, 'server-error') : checkoutList(query)),
    })
    failing = true
    await act(async () => void window.dispatchEvent(new Event('focus')))
    expect(await screen.findByText("Couldn't refresh this, so it shows what was read last.")).toBeTruthy()
    expect(titles()).toHaveLength(4)
    view.unmount()

    await renderApp('/checked-out', { 'GET /v1/admin/checkouts': checkoutList({}, []) })
    expect(await within(main()).findByText('Nothing is checked out.')).toBeTruthy()
  })
})
