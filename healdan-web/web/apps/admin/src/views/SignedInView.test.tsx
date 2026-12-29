// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { formatDateTime } from '@healdan/ui'
import { expectNoAxeViolations } from '../test/axe'
import { helen, peopleRoutes, problem, sessionList, sessionRoutes, sessionRows, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { chips, clearAll, openFilters } from '../test/filters'

const main = () => screen.getByRole('main')
const pane = () => screen.getByRole('navigation', { name: 'Navigation' })
const table = () => within(main()).getByRole('grid', { name: 'Signed In' })
const rows = () => within(table()).getAllByRole('row').slice(1)
const cellsOf = (row: HTMLElement) => Array.from(row.querySelectorAll('[role="rowheader"], [role="gridcell"]'), (cell) => cell.textContent)
const keys = () => rows().map((row) => row.getAttribute('data-row-key'))
const rowOf = (key: string) => rows().find((row) => row.getAttribute('data-row-key') === key)!
const queries = (api: { callsTo: (pattern: string) => { query?: Record<string, unknown> }[] }) => api.callsTo('GET /v1/admin/sessions').map((call) => call.query)

async function openSignedIn(path = '/signed-in', over: Routes = {}) {
  const fake = sessionRoutes()
  const rendered = await renderApp(path, { ...peopleRoutes(), ...fake, ...over })
  await within(await within(main()).findByRole('grid', { name: 'Signed In' })).findAllByRole('rowheader')
  return { ...rendered, fake }
}

describe('Signed In', () => {
  it('lists the sessions open now, by person, with what each is signed in through, when, how lately and from where', async () => {
    const { api, view, fake } = await openSignedIn()
    expect(within(main()).getByRole('heading', { level: 1, name: 'Signed In' })).toBeTruthy()
    expect(within(table()).getAllByRole('columnheader').map((one) => one.textContent)).toEqual(['Person', 'Through', 'Signed In', 'Last Active', 'From', 'Actions'])
    // The rows the fake served, not new ones: their times are worked out from the clock, which may have moved on a minute
    const [own, browser, imac, priya, tom] = fake.rows()
    expect(keys()).toEqual(['k-own', 'k-helen-browser', 'k-helen-imac', 'k-priya', 'k-tom'])
    expect(rows().map(cellsOf)).toEqual([
      ['Alex Morgan You', 'The browser', formatDateTime(own!.signedIn!), formatDateTime(own!.lastActive!), '203.0.113.14', ''],
      ['Helen Ashcombe', 'The browser', formatDateTime(browser!.signedIn!), formatDateTime(browser!.lastActive!), '203.0.113.14', 'Sign Out'],
      ['Helen Ashcombe', 'Healdan Helper on iMac', formatDateTime(imac!.signedIn!), formatDateTime(imac!.lastActive!), '203.0.113.14', 'Sign Out'],
      ['Priya Nair', 'Healdan Helper on MacBook Pro', formatDateTime(priya!.signedIn!), formatDateTime(priya!.lastActive!), '198.51.100.7', 'Sign Out'],
      ['Tom Reeve', 'Outlook on Surface', formatDateTime(tom!.signedIn!), 'Not Known', 'Not Known', 'Sign Out'],
    ])
    // The administrator's own session has no button; each other's is named with its person and what it's through
    expect(within(rowOf('k-own')).queryByRole('button')).toBeNull()
    expect(within(rowOf('k-helen-browser')).getByRole('button', { name: 'Sign Out Helen Ashcombe in the Browser' })).toBeTruthy()
    expect(within(rowOf('k-helen-imac')).getByRole('button', { name: 'Sign Out Helen Ashcombe on Healdan Helper on iMac' })).toBeTruthy()
    expect(within(rowOf('k-helen-browser')).getByRole('link', { name: 'Helen Ashcombe' }).getAttribute('href')).toBe(`/admin/users/${helen.id}`)
    expect(within(main()).getByText('5 Sessions')).toBeTruthy()
    expect(within(main()).getByText("Sign Out ends that one session. To end all of a person's sessions and sign out their devices, use Sign Out Everywhere on their page.")).toBeTruthy()
    expect(queries(api)).toEqual([{ offset: 0, limit: 100 }])
    expect(within(within(pane()).getByRole('region', { name: 'Monitoring' })).getByRole('link', { name: 'Signed In' }).getAttribute('aria-current')).toBe('page')
    await expectNoAxeViolations(view.container)
  })

  it('sorts on the server by any column but Actions, the order in the address', async () => {
    const { api, router } = await openSignedIn()
    expect(within(table()).getByRole('columnheader', { name: /Person/ }).getAttribute('aria-sort')).toBe('ascending')
    await userEvent.click(within(table()).getByRole('columnheader', { name: /Through/ }))
    await waitFor(() => expect(router.state.location.search).toEqual({ sort: 'through', order: 'asc' }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ sort: 'through', order: 'asc', offset: 0, limit: 100 }))
    // Last Active, the latest first at its first press
    await userEvent.click(within(table()).getByRole('columnheader', { name: /Last Active/ }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ sort: 'lastActive', order: 'desc', offset: 0, limit: 100 }))
    await userEvent.click(within(table()).getByRole('columnheader', { name: /Signed In/ }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ sort: 'signedIn', order: 'desc', offset: 0, limit: 100 }))
    await userEvent.click(within(table()).getByRole('columnheader', { name: /From/ }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ sort: 'address', order: 'asc', offset: 0, limit: 100 }))
    expect(within(table()).getByRole('columnheader', { name: 'Actions' }).getAttribute('aria-sort')).toBeNull()
  })

  it('filters by a person, a search, and by what they are signed in through', async () => {
    const { api, router } = await openSignedIn()
    await openFilters()
    await userEvent.type(within(main()).getByRole('combobox', { name: 'Person' }), 'hel')
    await userEvent.click(await screen.findByRole('option', { name: /Helen Ashcombe/ }))
    await waitFor(() => expect(router.state.location.search).toEqual({ user: String(helen.id) }))
    await waitFor(() => expect(keys()).toEqual(['k-helen-browser', 'k-helen-imac']))

    const through = within(main()).getByRole('radiogroup', { name: 'Through' })
    expect(within(through).getAllByRole('radio').map((one) => one.closest('label')?.textContent)).toEqual(['Browser or Device', 'The Browser', 'A Device'])
    await userEvent.click(within(through).getByRole('radio', { name: 'A Device' }))
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ user: helen.id, through: 'device', offset: 0, limit: 100 }))
    await waitFor(() => expect(keys()).toEqual(['k-helen-imac']))

    expect(chips()).toEqual(['Person: Helen Ashcombe', 'Through: A Device'])
    await clearAll()
    await waitFor(() => expect(router.state.location.search).toEqual({}))
    await waitFor(() => expect(keys()).toHaveLength(5))
  })

  it('reads its filters from the address, and ignores what it can\'t read', async () => {
    const { api } = await openSignedIn(`/signed-in?user=${helen.id}&through=browser&sort=nope&order=up`)
    await waitFor(() => expect(queries(api).at(-1)).toEqual({ user: helen.id, through: 'browser', offset: 0, limit: 100 }))
    await openFilters()
    await waitFor(() => expect((within(main()).getByRole('combobox', { name: 'Person' }) as HTMLInputElement).value).toBe('Helen Ashcombe'))
    expect((within(main()).getByRole('radio', { name: 'The Browser' }) as HTMLInputElement).checked).toBe(true)
  })

  it('asks before signing a browser session out, then signs it out and reads the list again', async () => {
    const { api, view } = await openSignedIn()
    await userEvent.click(within(rowOf('k-helen-browser')).getByRole('button', { name: 'Sign Out Helen Ashcombe in the Browser' }))
    const question = await screen.findByRole('alertdialog', { name: 'Sign Helen Ashcombe Out of the Browser?' })
    expect(question.textContent).toContain("That browser goes to the sign-in page at its next request. Helen Ashcombe's other sessions stay open.")
    await expectNoAxeViolations(view.container)
    await userEvent.click(within(question).getByRole('button', { name: 'Sign Out' }))
    expect(await screen.findByText('Signed Helen Ashcombe out of the browser')).toBeTruthy()
    expect(api.callsTo('DELETE /v1/admin/sessions/*').map((call) => call.path)).toEqual(['/v1/admin/sessions/k-helen-browser'])
    await waitFor(() => expect(keys()).toEqual(['k-own', 'k-helen-imac', 'k-priya', 'k-tom']))
    expect(queries(api).length).toBeGreaterThan(1)
  })

  it('gives the focus to the heading once the session signed out has gone from the list', async () => {
    await openSignedIn()
    await userEvent.click(within(rowOf('k-tom')).getByRole('button', { name: /Sign Out Tom Reeve/ }))
    await userEvent.click(within(await screen.findByRole('alertdialog', { name: /Sign Tom Reeve Out/ })).getByRole('button', { name: 'Sign Out' }))
    await waitFor(() => expect(keys()).not.toContain('k-tom'))
    await waitFor(() => expect(document.activeElement).toBe(within(main()).getByRole('heading', { level: 1, name: 'Signed In' })))
  })

  it("says a device's sign-out signs the device out, as Revoke does", async () => {
    await openSignedIn()
    await userEvent.click(within(rowOf('k-helen-imac')).getByRole('button', { name: 'Sign Out Helen Ashcombe on Healdan Helper on iMac' }))
    const question = await screen.findByRole('alertdialog', { name: 'Sign Helen Ashcombe Out of Healdan Helper on iMac?' })
    expect(question.textContent).toContain(
      "Healdan Helper on iMac is signed out at its next request, and signs in again to go on, as Revoke on Helen Ashcombe's page does. Helen Ashcombe's other sessions stay open.",
    )
    await userEvent.click(within(question).getByRole('button', { name: 'Sign Out' }))
    expect(await screen.findByText('Signed Helen Ashcombe out of Healdan Helper on iMac')).toBeTruthy()
    await waitFor(() => expect(keys()).not.toContain('k-helen-imac'))
  })

  it('says a session that had ended meanwhile is no longer open, and reads the list again, never the raw error', async () => {
    const { api } = await openSignedIn('/signed-in', { 'DELETE /v1/admin/sessions/*': problem(404, 'not-found') })
    const before = queries(api).length
    await userEvent.click(within(rowOf('k-priya')).getByRole('button', { name: /Sign Out Priya Nair/ }))
    const question = await screen.findByRole('alertdialog', { name: /Sign Priya Nair Out/ })
    await userEvent.click(within(question).getByRole('button', { name: 'Sign Out' }))
    expect(await screen.findByText("That session of Priya Nair's is no longer open.")).toBeTruthy()
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: /Sign Priya Nair Out/ })).toBeNull())
    await waitFor(() => expect(queries(api).length).toBeGreaterThan(before))
    expect(screen.queryByText('A server sentence that must not be shown raw.')).toBeNull()
  })

  it("says why in the question when the server refuses the session you're using", async () => {
    // As when the server's own mark and the list disagree: the row isn't marked, the server refuses it
    const rows = sessionRows().map((row) => (row.key === 'k-tom' ? { ...row, own: false } : row))
    await openSignedIn('/signed-in', {
      'GET /v1/admin/sessions': ({ query }: { query?: Record<string, unknown> }) => sessionList(query, rows),
      'DELETE /v1/admin/sessions/*': problem(409, 'own-session'),
    })
    await userEvent.click(within(rowOf('k-tom')).getByRole('button', { name: /Sign Out Tom Reeve/ }))
    const question = await screen.findByRole('alertdialog', { name: /Sign Tom Reeve Out/ })
    await userEvent.click(within(question).getByRole('button', { name: 'Sign Out' }))
    expect(await within(question).findByText("This is the session you're using now. Sign out from your person menu instead.")).toBeTruthy()
  })

  it('says nobody is signed in when no session is open, and keeps its rows while a new read fails', async () => {
    let failing = false
    const { view } = await openSignedIn('/signed-in', {
      'GET /v1/admin/sessions': ({ query }: { query?: Record<string, unknown> }) => (failing ? problem(500, 'server-error') : sessionList(query)),
    })
    failing = true
    await act(async () => void window.dispatchEvent(new Event('focus')))
    expect(await screen.findByText("Couldn't refresh this, so it shows what was read last.")).toBeTruthy()
    expect(keys()).toHaveLength(5)
    view.unmount()

    await renderApp('/signed-in', { 'GET /v1/admin/sessions': sessionList({}, []) })
    expect(await within(main()).findByText('No session is open.')).toBeTruthy()
  })
})
