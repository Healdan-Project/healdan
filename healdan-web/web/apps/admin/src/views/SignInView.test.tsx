// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { formatDateTime } from '@healdan/ui'
import { TYPING_DELAY_MS } from '../pickers/typing'
import { expectNoAxeViolations } from '../test/axe'
import { jobFieldProblem, problem, signInEntraRow, signInRoutes, signInRow, signInScreen, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

type A = adminComponents['schemas']
type Sent = { body?: unknown }

// axe runs once for each state drawn. jsdom draws no colours, so the two themes' colours aren't checked here: every colour
// is a token, which test/colours.test.ts checks on each surface of both themes, and the phase's browser spec runs axe in
// the light theme and the dark one.

const main = () => screen.getByRole('main')
const list = () => within(main()).getByRole('table', { name: 'Sign-In' })
const rowsOf = () => within(list()).getAllByRole('row').slice(1)
const cellsOf = (row: HTMLElement) => within(row).getAllByRole('cell').map((cell) => cell.textContent)
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null
/** Long enough for the typing to pause and the answer to come */
const pause = () => act(() => new Promise((resolve) => setTimeout(resolve, TYPING_DELAY_MS + 100)))

/** A third provider, so the middle one has both moves */
const okta = signInRow({ id: 'okta', preset: 'other', label: 'Sign In with Okta', enabled: true, linked: 1, checked: '2026-11-18T09:00:00Z', checkedOk: false })

async function openSignIn(routes: Routes = {}) {
  const rendered = await renderApp('/sign-in', { ...signInRoutes(), ...routes })
  await within(main()).findByRole('table', { name: 'Sign-In' })
  return rendered
}

/** PUT /sign-in/order answered with the providers in the order sent */
function ordering(providers: A['SignInProviderRow'][]) {
  const sent: unknown[] = []
  const route = ({ body }: Sent) => {
    sent.push(body)
    const ids = (body as A['SignInOrder']).ids
    return signInScreen({ providers: ids.map((id) => providers.find((one) => one.id === id)!) })
  }
  return { sent, route }
}

describe('The Sign-In list', () => {
  it('opens at /admin/sign-in: each provider with its button, kind, status, people linked and last Check, in the buttons\' order', async () => {
    const { view } = await openSignIn({ 'GET /v1/admin/sign-in': signInScreen({ providers: [signInRow(), signInEntraRow, okta] }) })
    expect(within(main()).getByRole('heading', { level: 1, name: 'Sign-In' })).toBeTruthy()
    expect(within(main()).getByText('3 Providers')).toBeTruthy()
    expect(within(list()).getAllByRole('columnheader').map((one) => one.textContent)).toEqual(['Button on the Sign-In Page', 'Kind', 'Status', 'Linked People', 'Last Checked', 'Order'])
    expect(rowsOf().map((row) => cellsOf(row).slice(0, 5))).toEqual([
      ['Sign In with Authentik', 'Authentik', 'On · Check Passed', '3', formatDateTime('2026-11-19T10:30:00Z')],
      ['Sign In with Microsoft', 'Microsoft Entra ID', 'Off', '0', 'Never'],
      ['Sign In with Okta', 'Other', 'On · Check Found Problems', '1', formatDateTime('2026-11-18T09:00:00Z')],
    ])
    // A provider's button words open its page
    expect(within(rowsOf()[1]!).getByRole('link', { name: 'Sign In with Microsoft' }).getAttribute('href')).toBe('/admin/sign-in/provider?id=entra')
    expect(within(main()).getByText('Drag a row, or use Move Up and Move Down, to change the order of the buttons on the sign-in page.')).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })

  it("says a provider on that hasn't been checked since its settings changed", async () => {
    await openSignIn({ 'GET /v1/admin/sign-in': signInScreen({ providers: [signInRow({ checked: null, checkedOk: null })] }) })
    expect(cellsOf(rowsOf()[0]!).slice(2, 5)).toEqual(['On · Not Checked', '3', 'Never'])
  })

  it('says when there are no providers', async () => {
    await renderApp('/sign-in', { ...signInRoutes(), 'GET /v1/admin/sign-in': signInScreen({ providers: [] }) })
    expect(await within(main()).findByText('No providers yet: everyone signs in with a password.')).toBeTruthy()
  })

  it('moves a provider up and down from the keyboard, each move sent as the new order and said', async () => {
    const providers = [signInRow(), signInEntraRow, okta]
    const order = ordering(providers)
    const { api } = await openSignIn({ 'GET /v1/admin/sign-in': signInScreen({ providers }), 'PUT /v1/admin/sign-in/order': order.route })
    // The first has no Move Up, and the last no Move Down
    expect(isDisabled(within(list()).getByRole('button', { name: 'Move Sign In with Authentik Up' }))).toBe(true)
    expect(isDisabled(within(list()).getByRole('button', { name: 'Move Sign In with Okta Down' }))).toBe(true)

    const up = within(list()).getByRole('button', { name: 'Move Sign In with Okta Up' })
    up.focus()
    await userEvent.keyboard('{Enter}')
    await waitFor(() => expect(rowsOf().map((row) => cellsOf(row)[0])).toEqual(['Sign In with Authentik', 'Sign In with Okta', 'Sign In with Microsoft']))
    expect(order.sent).toEqual([{ ids: ['authentik', 'okta', 'entra'] }])
    expect(await screen.findByText('Sign In with Okta is now button 2 of 3 on the sign-in page.')).toBeTruthy()
    // The focus stays on the button moved
    await waitFor(() => expect(document.activeElement).toBe(within(list()).getByRole('button', { name: 'Move Sign In with Okta Up' })))
    await userEvent.keyboard('{Enter}')
    await waitFor(() => expect(order.sent).toHaveLength(2))
    expect(order.sent[1]).toEqual({ ids: ['okta', 'authentik', 'entra'] })
    // At the top its Move Up is greyed, so the focus goes to its Move Down
    await waitFor(() => expect(document.activeElement).toBe(within(list()).getByRole('button', { name: 'Move Sign In with Okta Down' })))
    expect(api.callsTo('PUT /v1/admin/sign-in/order')).toHaveLength(2)
  })

  it('moves a provider by dragging its row onto another', async () => {
    const providers = [signInRow(), signInEntraRow, okta]
    const order = ordering(providers)
    await openSignIn({ 'GET /v1/admin/sign-in': signInScreen({ providers }), 'PUT /v1/admin/sign-in/order': order.route })
    const [first, , last] = rowsOf()
    expect(first!.getAttribute('draggable')).toBe('true')
    const dataTransfer = { setData: () => undefined, getData: () => '', effectAllowed: 'move', dropEffect: 'move' }
    fireEvent.dragStart(last!, { dataTransfer })
    fireEvent.dragOver(first!, { dataTransfer })
    // Dragged up, it would go before the row it's over, so the line is above that row
    expect(first!.getAttribute('data-drop')).toBe('before')
    expect(last!.getAttribute('data-drop')).toBeNull()
    fireEvent.drop(first!, { dataTransfer })
    fireEvent.dragEnd(last!, { dataTransfer })
    expect(first!.getAttribute('data-drop')).toBeNull()
    await waitFor(() => expect(order.sent).toEqual([{ ids: ['okta', 'authentik', 'entra'] }]))
    await waitFor(() => expect(rowsOf().map((row) => cellsOf(row)[0])).toEqual(['Sign In with Okta', 'Sign In with Authentik', 'Sign In with Microsoft']))
  })

  it('moves a provider down by dragging its row onto a later one, the line below that row', async () => {
    const providers = [signInRow(), signInEntraRow, okta]
    const order = ordering(providers)
    await openSignIn({ 'GET /v1/admin/sign-in': signInScreen({ providers }), 'PUT /v1/admin/sign-in/order': order.route })
    const [first, middle, last] = rowsOf()
    const dataTransfer = { setData: () => undefined, getData: () => '', effectAllowed: 'move', dropEffect: 'move' }
    fireEvent.dragStart(first!, { dataTransfer })
    fireEvent.dragOver(middle!, { dataTransfer })
    // Dragged down, it would go after the row it's over
    expect(middle!.getAttribute('data-drop')).toBe('after')
    fireEvent.dragLeave(middle!, { dataTransfer })
    fireEvent.dragOver(last!, { dataTransfer })
    expect(middle!.getAttribute('data-drop')).toBeNull()
    expect(last!.getAttribute('data-drop')).toBe('after')
    fireEvent.drop(last!, { dataTransfer })
    fireEvent.dragEnd(first!, { dataTransfer })
    await waitFor(() => expect(order.sent).toEqual([{ ids: ['entra', 'okta', 'authentik'] }]))
    await waitFor(() => expect(rowsOf().map((row) => cellsOf(row)[0])).toEqual(['Sign In with Microsoft', 'Sign In with Okta', 'Sign In with Authentik']))
  })

  it("says the order's refusal under the list, and keeps the order it had", async () => {
    await openSignIn({ 'PUT /v1/admin/sign-in/order': problem(409, 'refused', 'The list names a provider that doesn\'t exist.') })
    await userEvent.click(within(list()).getByRole('button', { name: 'Move Sign In with Microsoft Up' }))
    expect((await within(main()).findByRole('alert')).textContent).toBe("The list names a provider that doesn't exist.")
    expect(rowsOf().map((row) => cellsOf(row)[0])).toEqual(['Sign In with Authentik', 'Sign In with Microsoft'])
  })
})

describe('Add Provider', () => {
  async function openAdd(routes: Routes = {}) {
    const rendered = await renderApp('/sign-in', { ...signInRoutes(), ...routes })
    await userEvent.click(await within(main()).findByRole('button', { name: 'Add Provider' }))
    const dialog = await screen.findByRole('dialog', { name: 'Add Provider' })
    return { ...rendered, dialog }
  }
  const idIn = (dialog: HTMLElement) => within(dialog).getByRole('textbox', { name: 'ID' }) as HTMLInputElement

  it("suggests the id from the kind, a free one when it's taken, and says it can't change", async () => {
    const { dialog, view } = await openAdd()
    expect(dialog.textContent).toContain("Part of the redirect address you give the provider. It can't change afterwards.")
    // Authentik is taken, so its id is suggested with a number
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Authentik' }))
    expect(idIn(dialog).value).toBe('authentik-2')
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Microsoft Entra ID' }))
    expect(idIn(dialog).value).toBe('entra-2')
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Other' }))
    expect(idIn(dialog).value).toBe('')
    await expectNoAxeViolations(view.baseElement)
  })

  it('suggests the kind itself when no provider has it', async () => {
    const { dialog } = await openAdd({ 'GET /v1/admin/sign-in': signInScreen({ providers: [] }) })
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Microsoft Entra ID' }))
    expect(idIn(dialog).value).toBe('entra')
    // A typed id stays when the kind changes
    await userEvent.clear(idIn(dialog))
    await userEvent.type(idIn(dialog), 'microsoft')
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Authentik' }))
    expect(idIn(dialog).value).toBe('microsoft')
  })

  it('says before the button what is wrong with the id, and greys it', async () => {
    const { dialog } = await openAdd()
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Other' }))
    const go = within(dialog).getByRole('button', { name: 'Continue' })
    expect(isDisabled(go)).toBe(true)
    await userEvent.type(idIn(dialog), 'Okta')
    expect(dialog.textContent).toContain('An ID has only lower-case letters, digits and hyphens, at most 32 characters.')
    expect(isDisabled(go)).toBe(true)
    await userEvent.clear(idIn(dialog))
    await userEvent.type(idIn(dialog), 'entra')
    expect(dialog.textContent).toContain('A provider has this ID already. Choose another.')
    await userEvent.clear(idIn(dialog))
    await userEvent.type(idIn(dialog), 'password')
    expect(dialog.textContent).toContain('Healdan uses this ID itself. Choose another.')
    expect(isDisabled(go)).toBe(true)
  })

  it("opens the new provider's page, filled from its kind and off, with nothing stored", async () => {
    let sent: unknown
    const { api, dialog, router } = await openAdd({
      'POST /v1/admin/sign-in/providers': ({ body }: Sent) => {
        sent = body
        return {
          id: 'okta', preset: 'other', label: 'Sign In', enabled: false, issuer: null, clientId: null, hasSecret: false, identityClaim: 'sub', usernameClaim: 'preferred_username',
          emailClaim: 'email', groupsClaim: 'groups', linkByEmail: false, groups: [], linked: 0, checked: null, checkedOk: null, redirect: 'https://dms.example/api/signin/okta/callback', redirectGuessed: false, httpAllowed: false,
        } satisfies A['SignInProvider']
      },
    })
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Other' }))
    await userEvent.type(idIn(dialog), 'okta')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Continue' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/sign-in/provider'))
    expect(sent).toEqual({ id: 'okta', preset: 'other' })
    expect(router.state.location.search).toEqual({ id: 'okta', new: 'other' })
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Sign In' })).toBeTruthy()
    expect(within(main()).getByText('Not Saved Yet')).toBeTruthy()
    // Asked once: the page takes the dialog's answer
    expect(api.callsTo('POST /v1/admin/sign-in/providers')).toHaveLength(1)
    expect(api.callsTo('GET /v1/admin/sign-in/providers/okta')).toHaveLength(0)
  })

  it("says the server's refusal of the id beside it", async () => {
    const { dialog } = await openAdd({
      'POST /v1/admin/sign-in/providers': () => jobFieldProblem('id', 'id-taken'),
    })
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Other' }))
    await userEvent.type(idIn(dialog), 'leftover')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Continue' }))
    expect(await within(dialog).findByText('A provider has this ID already. Choose another.')).toBeTruthy()
  })
})

describe('Signing in with a password', () => {
  const section = () => within(main()).getByRole('region', { name: 'Signing In with a Password' })
  const words = () => within(section()).getByRole('textbox', { name: "The Password Link's Words" }) as HTMLInputElement
  const alert = () => within(section()).getByRole('checkbox', { name: 'Email When admin Signs In with Its Password' }) as HTMLInputElement

  it('shows the words, the alert and who gets it, with one Save for both, greyed until something changes', async () => {
    const { view } = await openSignIn()
    expect(words().value).toBe('Sign In with a Password')
    expect(alert().checked).toBe(true)
    expect(within(section()).getByRole('list', { name: 'Who Gets It' }).textContent).toContain('sam')
    expect(within(section()).getAllByRole('button', { name: 'Save' })).toHaveLength(1)
    expect(isDisabled(within(section()).getByRole('button', { name: 'Save' }))).toBe(true)
    expect(within(section()).queryByText(/Outgoing email isn't set up/)).toBeNull()
    await expectNoAxeViolations(view.container)
  })

  it('saves the words, the alert and the recipients together', async () => {
    let sent: unknown
    await openSignIn({
      'PUT /v1/admin/sign-in/options': ({ body }: Sent) => {
        sent = body
        return signInScreen({ options: body as A['SignInOptions'] })
      },
    })
    await userEvent.clear(words())
    await userEvent.type(words(), 'Use a Password')
    await userEvent.type(within(section()).getByRole('combobox', { name: 'Add a Recipient' }), 'hel')
    await pause()
    await userEvent.click(await screen.findByRole('option', { name: /Helen Ashcombe/ }))
    expect(within(section()).getByRole('list', { name: 'Who Gets It' }).textContent).toContain('helen')
    await userEvent.click(within(section()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(sent).toEqual({ passwordLabel: 'Use a Password', adminAlert: true, recipients: ['sam', 'helen'] }))
    expect(await screen.findByText('Saved the sign-in options.')).toBeTruthy()
    await waitFor(() => expect(isDisabled(within(section()).getByRole('button', { name: 'Save' }))).toBe(true))
  })

  it('says before Save what the server would refuse', async () => {
    await openSignIn()
    await userEvent.clear(words())
    expect(section().textContent).toContain("The password link's words can't be empty.")
    await userEvent.type(words(), 'x'.repeat(61))
    expect(section().textContent).toContain("The password link's words can't be longer than 60 characters.")
    await userEvent.clear(words())
    await userEvent.type(words(), 'Password')
    await userEvent.click(within(section()).getByRole('button', { name: 'Remove sam' }))
    expect(section().textContent).toContain('Name at least one recipient for the alert.')
    expect(isDisabled(within(section()).getByRole('button', { name: 'Save' }))).toBe(true)
    // With the alert off, nobody needs to get it
    await userEvent.click(alert())
    expect(section().textContent).not.toContain('Name at least one recipient for the alert.')
    expect(isDisabled(within(section()).getByRole('button', { name: 'Save' }))).toBe(false)
  })

  it("says when outgoing email isn't set up, with the way to Email", async () => {
    const { view } = await openSignIn({ 'GET /v1/admin/sign-in': signInScreen({ outgoingEmail: false }) })
    expect(section().textContent).toContain("Outgoing email isn't set up, so this email can't be sent until it is.")
    expect(within(section()).getByRole('link', { name: 'Set Up Email' }).getAttribute('href')).toBe('/admin/settings/email')
    await expectNoAxeViolations(view.container)
  })

  it('offers no way to Email while it is set up', async () => {
    await openSignIn()
    expect(within(section()).queryByRole('link', { name: 'Set Up Email' })).toBeNull()
  })

  it('puts back what the server has with Discard Changes', async () => {
    await openSignIn()
    await userEvent.clear(words())
    await userEvent.type(words(), 'Something Else')
    await userEvent.click(within(section()).getByRole('button', { name: 'Discard Changes' }))
    expect(words().value).toBe('Sign In with a Password')
  })

  it('asks before the page is left with a change unsaved', async () => {
    const { router } = await openSignIn()
    await userEvent.type(words(), '!')
    await userEvent.click(within(main()).getByRole('link', { name: 'Sign In with Microsoft' }))
    const question = await screen.findByRole('alertdialog', { name: 'Leave the Changes to the Sign-In Options?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Cancel' }))
    expect(router.state.location.pathname).toBe('/sign-in')
    await userEvent.click(within(main()).getByRole('link', { name: 'Sign In with Microsoft' }))
    await userEvent.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Discard Changes' }))
    await waitFor(() => expect(router.state.location.search).toEqual({ id: 'entra' }))
    expect(router.state.location.pathname).toBe('/sign-in/provider')
  })
})
