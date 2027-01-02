// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { accessSettings, emailSettings, settingsFieldProblem, settingsRoutes, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

type A = adminComponents['schemas']
type Sent = { body?: unknown }

// axe runs once for each state drawn. jsdom draws no colours, so the two themes' colours aren't checked here: every colour
// is a token, which test/colours.test.ts checks on each surface of both themes, and the phase's browser spec runs axe in
// the light theme and the dark one.

const main = () => screen.getByRole('main')
const field = (name: string) => within(main()).getByRole('textbox', { name }) as HTMLInputElement
const toggle = (name: string) => within(main()).getByRole('switch', { name }) as HTMLInputElement
const button = (name: string) => within(main()).getByRole('button', { name })
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null
const described = (element: HTMLElement) =>
  (element.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .filter(Boolean)
    .map((id) => document.getElementById(id)?.textContent)
    .join(' ')

/** What the page's live regions say now */
const statusText = () =>
  within(main())
    .getAllByRole('status')
    .map((one) => one.textContent)
    .join(' ')

const TIGHTENED = 'People whose password no longer meets these rules will be asked to choose a new one at their next sign-in.'

async function openAccess(routes: Routes = {}) {
  const rendered = await renderApp('/settings/access', { ...settingsRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1, name: 'Passwords and Sessions' })
  await within(main()).findByRole('textbox', { name: 'Minimum Length' })
  return rendered
}

describe('Settings > Passwords and Sessions', () => {
  it('opens at /admin/settings/access: the password rules and the sessions, each number with its unit', async () => {
    const { view } = await openAccess()
    expect(within(main()).getAllByRole('heading', { level: 2 }).map((one) => one.textContent)).toEqual(['Passwords', 'Sessions and Devices'])
    expect(field('Minimum Length').value).toBe('12')
    expect(described(field('Minimum Length'))).toBe('characters')
    // The four switches of Must Include, a group
    const include = within(main()).getByRole('group', { name: 'Must Include' })
    expect(within(include).getAllByRole('switch').map((one) => [one.getAttribute('aria-label') ?? one.closest('label')?.textContent, (one as HTMLInputElement).checked])).toEqual([
      ['Upper Case', true],
      ['Lower Case', true],
      ['A Digit', true],
      ['A Symbol', false],
    ])
    expect(described(include)).toBe("On keeps the count already set, two capital and two small letters as shipped, or one where it was off.")
    expect(field('Passwords Expire After').value).toBe('0')
    expect(described(field('Passwords Expire After'))).toBe('days 0 means never.')
    expect(toggle('Refuse a Password Used Before').checked).toBe(true)
    expect(toggle('Offer Forgot Your Password?').checked).toBe(true)
    expect(field('Sign Out a Browser Left Idle After').value).toBe('30')
    expect(described(field('Sign Out a Browser Left Idle After'))).toBe('minutes')
    expect(field("A Device's Sign-In Expires When Unused For").value).toBe('30')
    expect(described(field("A Device's Sign-In Expires When Unused For"))).toBe('days The helper and the Office add-ins.')
    expect(field("A Device's Sign-In Lasts at Most").value).toBe('365')
    expect(field('Check a Provider Sign-In Again Every').value).toBe('15')
    expect(described(field('Check a Provider Sign-In Again Every'))).toBe('minutes')
    expect(field('Other Sites Allowed to Call the API').value).toBe('')
    // Not built (spec 7.4): LogicalDOC has no such rule, and the other would disable admin
    expect(main().textContent).not.toContain('equal to the username')
    expect(main().textContent).not.toContain('nobody uses')
    // Nor is a tightening said while LogicalDOC doesn't check passwords at sign-in
    await userEvent.click(toggle('A Symbol'))
    expect(main().textContent).not.toContain(TIGHTENED)
    await expectNoAxeViolations(view.container)
  })

  it('says before Save, while passwords are checked at sign-in, that tightening a rule asks people for a new password', async () => {
    const { view } = await openAccess({ 'GET /v1/admin/settings/access': { ...accessSettings, checkAtSignIn: true } satisfies A['AccessSettings'] })
    expect(main().textContent).not.toContain(TIGHTENED)
    // Raising the minimum length
    await userEvent.clear(field('Minimum Length'))
    await userEvent.type(field('Minimum Length'), '14')
    expect(main().textContent).toContain(TIGHTENED)
    // In a live region, so a screen reader says it as it comes
    expect(statusText()).toContain(TIGHTENED)
    await expectNoAxeViolations(view.container)
    // Lowering it isn't tightening
    await userEvent.clear(field('Minimum Length'))
    await userEvent.type(field('Minimum Length'), '10')
    expect(main().textContent).not.toContain(TIGHTENED)
    // Turning a switch on is; turning one off isn't
    await userEvent.click(toggle('Upper Case'))
    expect(main().textContent).not.toContain(TIGHTENED)
    await userEvent.click(toggle('A Symbol'))
    expect(main().textContent).toContain(TIGHTENED)
    // It warns, and doesn't stop the save
    expect(isDisabled(button('Save'))).toBe(false)
  })

  it('says above Save what a 422 said of a field with no place of its own beside it, as one of Must Include', async () => {
    const sentence = "A symbol can't be required while LogicalDOC's own rule counts none."
    const { view } = await openAccess({ 'PUT /v1/admin/settings/access': settingsFieldProblem({ field: 'symbol', code: 'invalid', detail: sentence }) })
    await userEvent.click(toggle('A Symbol'))
    await userEvent.click(button('Save'))
    expect((await within(main()).findByRole('alert')).textContent).toBe(sentence)
    await expectNoAxeViolations(view.container)
    // Once the switch changes, it's no longer what was refused
    await userEvent.click(toggle('A Symbol'))
    await userEvent.click(toggle('A Symbol'))
    expect(within(main()).queryByText(sentence)).toBeTruthy()
    await userEvent.click(toggle('A Symbol'))
    expect(within(main()).queryByText(sentence)).toBeNull()
  })

  it("says Forgot Your Password? needs outgoing email, which isn't set up, with the way to Email", async () => {
    const { router, view } = await openAccess({ 'GET /v1/admin/settings/email': { ...emailSettings, setUp: false } satisfies A['EmailSettings'] })
    await waitFor(() => expect(described(toggle('Offer Forgot Your Password?'))).toBe("Needs outgoing email, which isn't set up, so the sign-in page doesn't offer it yet."))
    const link = within(main()).getByRole('link', { name: 'Set Up Email' })
    expect(link.getAttribute('href')).toBe('/admin/settings/email')
    await expectNoAxeViolations(view.container)
    await userEvent.click(link)
    await waitFor(() => expect(router.state.location.pathname).toBe('/settings/email'))
  })

  it('says it needs outgoing email, which is set up', async () => {
    await openAccess()
    await waitFor(() => expect(described(toggle('Offer Forgot Your Password?'))).toBe('Needs outgoing email, which is set up.'))
    expect(within(main()).queryByRole('link', { name: 'Set Up Email' })).toBeNull()
  })

  it('shows a stored value below its floor as it is, and names the problem beside it before Save', async () => {
    // The smoke stack's re-check is 0, and LogicalDOC's idle sign-out 0 where it signs nobody out
    const { view } = await openAccess({ 'GET /v1/admin/settings/access': { ...accessSettings, recheckMinutes: 0, idleMinutes: 0 } satisfies A['AccessSettings'] })
    expect(field('Check a Provider Sign-In Again Every').value).toBe('0')
    expect(described(field('Check a Provider Sign-In Again Every'))).toContain('Enter 1 or more.')
    expect(field('Sign Out a Browser Left Idle After').value).toBe('0')
    expect(described(field('Sign Out a Browser Left Idle After'))).toContain('While this is 0 nobody is signed out. Enter 5 minutes or more.')
    await expectNoAxeViolations(view.container)
    // Another change can't be saved until they're put right, as the server would refuse the page
    await userEvent.click(toggle('A Symbol'))
    expect(isDisabled(button('Save'))).toBe(true)
    await userEvent.clear(field('Check a Provider Sign-In Again Every'))
    await userEvent.type(field('Check a Provider Sign-In Again Every'), '15')
    await userEvent.clear(field('Sign Out a Browser Left Idle After'))
    await userEvent.type(field('Sign Out a Browser Left Idle After'), '30')
    expect(isDisabled(button('Save'))).toBe(false)
  })

  it('says the floors and the order of the device days before Save', async () => {
    await openAccess()
    await userEvent.clear(field('Minimum Length'))
    await userEvent.type(field('Minimum Length'), '7')
    expect(described(field('Minimum Length'))).toContain('Enter a number from 8 to 64.')
    await userEvent.clear(field("A Device's Sign-In Lasts at Most"))
    await userEvent.type(field("A Device's Sign-In Lasts at Most"), '20')
    expect(described(field("A Device's Sign-In Lasts at Most"))).toContain("It can't be less than the days unused above.")
    await userEvent.clear(field('Passwords Expire After'))
    expect(described(field('Passwords Expire After'))).toContain('Enter a number from 0 to 3,650.')
    expect(isDisabled(button('Save'))).toBe(true)
  })

  it('sends the page without what it only shows, the origins one a line, blanks dropped', async () => {
    const sent: unknown[] = []
    await openAccess({ 'PUT /v1/admin/settings/access': ({ body }: Sent) => (sent.push(body), { ...accessSettings, ...(body as object) }) })
    await userEvent.click(toggle('A Symbol'))
    await userEvent.type(field('Other Sites Allowed to Call the API'), ' https://intranet.firm.example {Enter}{Enter}https://wiki.firm.example')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(sent).toHaveLength(1))
    const { checkAtSignIn, ...change } = accessSettings
    void checkAtSignIn
    expect(sent[0]).toEqual({ ...change, symbol: true, apiOrigins: ['https://intranet.firm.example', 'https://wiki.firm.example'] } satisfies A['AccessSettingsChange'])
  })
})
