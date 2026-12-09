// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { documentSettings, problem, settingsFieldProblem, settingsRoutes, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { returnToPage, showPage } from '../test/visibility'

type A = adminComponents['schemas']
type Sent = { body?: unknown }

// What every Settings page shares (spec 6.2), through Documents, the plainest of them. axe runs once for each state drawn.
// jsdom draws no colours, so the two themes' colours aren't checked here: every colour is a token, which
// test/colours.test.ts checks on each surface of both themes, and the phase's browser spec runs axe in both.

const main = () => screen.getByRole('main')
const field = (name: string) => within(main()).getByRole('textbox', { name }) as HTMLInputElement
const button = (name: string) => within(main()).getByRole('button', { name })
/** What the page's live regions say now, the stale note's among them */
const statusText = () =>
  within(main())
    .getAllByRole('status')
    .map((one) => one.textContent)
    .join(' ')
    .trim()
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null

async function openDocuments(routes: Routes = {}) {
  const rendered = await renderApp('/settings/documents', { ...settingsRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1, name: 'Documents' })
  // The page once it's read
  await within(main()).findByRole('button', { name: 'Save' })
  return rendered
}

/** PUT /settings/documents answered as the fake does, and what was sent */
function saving() {
  const sent: A['DocumentSettings'][] = []
  const route = ({ body }: Sent) => {
    sent.push(body as A['DocumentSettings'])
    return body
  }
  return { sent, route }
}

afterEach(() => showPage())

describe('A Settings page', () => {
  it('offers Save only once something changed, and Discard only then, which puts the page back', async () => {
    const { view } = await openDocuments()
    expect(isDisabled(button('Save'))).toBe(true)
    expect(within(main()).queryByRole('button', { name: 'Discard' })).toBeNull()
    expect(main().textContent).toContain('A change here is written to the Audit Trail, with who made it.')
    await expectNoAxeViolations(view.container)
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '250')
    expect(isDisabled(button('Save'))).toBe(false)
    // Typed back to what's stored, it's no change
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '100')
    expect(isDisabled(button('Save'))).toBe(true)
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '7')
    await userEvent.click(button('Discard'))
    expect(field('Largest File').value).toBe('100')
    expect(isDisabled(button('Save'))).toBe(true)
  })

  it('saves the page, says so, and shows what the server kept', async () => {
    const put = saving()
    await openDocuments({ 'PUT /v1/admin/settings/documents': put.route })
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '250')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]).toEqual({ ...documentSettings, largestFileMb: 250 })
    expect(await screen.findByText('Saved the Documents settings.')).toBeTruthy()
    expect(field('Largest File').value).toBe('250')
    await waitFor(() => expect(isDisabled(button('Save'))).toBe(true))
  })

  it('saves with Enter in a field, and not while Save is greyed', async () => {
    const put = saving()
    await openDocuments({ 'PUT /v1/admin/settings/documents': put.route })
    await userEvent.type(field('Largest File'), '{Enter}')
    expect(put.sent).toHaveLength(0)
    await userEvent.type(field('Largest File'), '0{Enter}')
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]!.largestFileMb).toBe(1000)
  })

  it("puts each problem of a 422 beside its field, in the server's sentence, and keeps what was typed", async () => {
    const refusal = settingsFieldProblem(
      { field: 'largestFileMb', code: 'out-of-range', detail: 'The largest file must be at least 1 MB.' },
      { field: 'removedDays', code: 'out-of-range', detail: 'Removed items are kept from 1 to 365 days.' },
    )
    const { view } = await openDocuments({ 'PUT /v1/admin/settings/documents': refusal })
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '250')
    await userEvent.clear(field('Removed Items Kept'))
    await userEvent.type(field('Removed Items Kept'), '90')
    await userEvent.click(button('Save'))
    expect(await within(main()).findByText('The largest file must be at least 1 MB.')).toBeTruthy()
    expect(within(main()).getByText('Removed items are kept from 1 to 365 days.')).toBeTruthy()
    expect(field('Largest File').getAttribute('aria-invalid')).toBe('true')
    expect(field('Largest File').getAttribute('aria-describedby')).toBeTruthy()
    expect(field('Largest File').value).toBe('250')
    expect(field('Removed Items Kept').value).toBe('90')
    // Named beside their fields, so not again above Save; a live region says the save was refused, and where
    expect(within(main()).queryByRole('alert')).toBeNull()
    expect(statusText()).toBe("Nothing was saved. Put right what's said beside the fields.")
    await expectNoAxeViolations(view.container)
    // A field changed since stops saying what was refused of it; the other still does
    await userEvent.type(field('Largest File'), '0')
    expect(within(main()).queryByText('The largest file must be at least 1 MB.')).toBeNull()
    expect(within(main()).getByText('Removed items are kept from 1 to 365 days.')).toBeTruthy()
    // Once no field says what was refused, neither does the status
    await userEvent.type(field('Removed Items Kept'), '0')
    expect(statusText()).toBe('')
  })

  it("says a save that wrote nothing in the page's own words, and keeps what was typed", async () => {
    await openDocuments({ 'PUT /v1/admin/settings/documents': problem(500, 'settings-not-saved', 'Could not write pg-context.properties') })
    await userEvent.clear(field('Removed Items Kept'))
    await userEvent.type(field('Removed Items Kept'), '60')
    await userEvent.click(button('Save'))
    expect((await within(main()).findByRole('alert')).textContent).toBe("Nothing was saved: Healdan couldn't write its settings file. Your changes are still here, so you can try again.")
    expect(field('Removed Items Kept').value).toBe('60')
    expect(isDisabled(button('Save'))).toBe(false)
  })

  it('asks before the page is left over a change, and lets it go once the change is discarded', async () => {
    const { router } = await openDocuments()
    await userEvent.clear(field('Removed Items Kept'))
    await userEvent.type(field('Removed Items Kept'), '60')
    await userEvent.click(screen.getByRole('link', { name: 'Dashboard' }))
    const question = await screen.findByRole('alertdialog', { name: 'Leave the Changes to the Documents Settings?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Cancel' }))
    expect(router.state.location.pathname).toBe('/settings/documents')
    expect(field('Removed Items Kept').value).toBe('60')
    await userEvent.click(button('Discard'))
    await userEvent.click(screen.getByRole('link', { name: 'Dashboard' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
    expect(screen.queryByRole('alertdialog')).toBeNull()
  })

  it('reads the page again when the window comes back, keeping what was typed', async () => {
    let stored: A['DocumentSettings'] = documentSettings
    await openDocuments({ 'GET /v1/admin/settings/documents': () => stored })
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '250')
    // Another administrator saves the page meanwhile
    stored = { ...documentSettings, largestFileMb: 300, removedDays: 45 }
    returnToPage()
    await waitFor(() => expect(field('Removed Items Kept').value).toBe('45'))
    expect(field('Largest File').value).toBe('250')
  })

  it("shows another administrator's save when the window comes back over a field typed back to what was stored", async () => {
    let stored: A['DocumentSettings'] = documentSettings
    await openDocuments({ 'GET /v1/admin/settings/documents': () => stored })
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '250')
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '100')
    expect(isDisabled(button('Save'))).toBe(true)
    // Another administrator saves the page meanwhile
    stored = { ...documentSettings, largestFileMb: 300 }
    returnToPage()
    await waitFor(() => expect(field('Largest File').value).toBe('300'))
    // Nothing here differs from what's stored, so Save can't put 100 back over it
    expect(isDisabled(button('Save'))).toBe(true)
    expect(within(main()).queryByRole('button', { name: 'Discard' })).toBeNull()
  })

  it('says a page that could not be read, with Try Again', async () => {
    let failing = true
    await renderApp('/settings/documents', { ...settingsRoutes(), 'GET /v1/admin/settings/documents': () => (failing ? problem(503, 'server-error') : documentSettings) })
    const retry = await within(main()).findByRole('button', { name: 'Try Again' })
    expect(within(main()).getByRole('heading', { level: 1, name: 'Documents' })).toBeTruthy()
    failing = false
    await userEvent.click(retry)
    expect(await within(main()).findByRole('textbox', { name: 'Largest File' })).toBeTruthy()
  })
})
