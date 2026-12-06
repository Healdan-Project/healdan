// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { ApiError } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { me, page, problem, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

// Change Password… (#345), the shell's, in both apps' person menus: POST /v1/me/password from the web session, for an
// account whose password is Healdan's own (hasPassword). The Admin app's menu has it too (its frame/TopBar.test.tsx).

async function openMenu() {
  const trigger = await screen.findByRole('button', { name: 'Priya Nair' })
  fireEvent.keyDown(trigger, { key: 'Enter' })
  fireEvent.keyUp(trigger, { key: 'Enter' })
  return screen.findByRole('menu')
}

async function openDialog(path = '/', routes: Routes = {}) {
  const rendered = await renderApp(path, routes)
  fireEvent.click(within(await openMenu()).getByRole('menuitem', { name: 'Change Password…' }))
  const dialog = await screen.findByRole('dialog', { name: 'Change Password' })
  return { ...rendered, dialog }
}

const field = (dialog: HTMLElement, name: string) => within(dialog).getByLabelText(name) as HTMLInputElement
const changeButton = (dialog: HTMLElement) => within(dialog).getByRole('button', { name: 'Change Password' })

/** Types the three passwords, the new one confirmed unless `confirm` says otherwise */
async function fill(dialog: HTMLElement, current: string, next: string, confirm = next) {
  await userEvent.type(field(dialog, 'Current Password'), current)
  await userEvent.type(field(dialog, 'New Password'), next)
  await userEvent.type(field(dialog, 'Confirm New Password'), confirm)
}

/** A 422 as the server sends it for this route, naming its fields, each with its own sentence */
function validation(fields: { field: string; code: string; detail: string }[]) {
  return new ApiError(422, 'validation', 'Some details need fixing.', { status: 422, code: 'validation', detail: 'Some details need fixing.', fields })
}

/** The sentence a field's error says, tied to its box for a screen reader */
function errorOf(box: HTMLInputElement): string {
  return (box.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .map((id) => document.getElementById(id))
    .filter((element) => element?.textContent && element.className.includes('error'))
    .map((element) => element!.textContent)
    .join(' ')
}

describe('Change Password… in the person menu', () => {
  it('comes after Signed-in Devices, before Admin, Classic Interface and Sign Out', async () => {
    await renderApp('/', { 'GET /v1/me': { ...me, admin: true } })
    const menu = await openMenu()
    expect(within(menu).getAllByRole('menuitem').map((item) => item.textContent)).toEqual([
      'Priya Nair',
      'Signed-in Devices',
      'Change Password…',
      'Admin',
      'Classic Interface',
      'Sign Out',
    ])
  })

  it('is not there for an account a sign-in provider holds the password of', async () => {
    await renderApp('/', { 'GET /v1/me': { ...me, hasPassword: false } })
    const menu = await openMenu()
    await within(menu).findByRole('menuitem', { name: 'Classic Interface' })
    expect(within(menu).queryByRole('menuitem', { name: 'Change Password…' })).toBeNull()
  })
})

describe('Change Password', () => {
  it('asks for the current password and the new one twice, says what changing it does, and passes axe', async () => {
    const { dialog } = await openDialog()
    const current = field(dialog, 'Current Password')
    await waitFor(() => expect(document.activeElement).toBe(current))
    expect([current, field(dialog, 'New Password'), field(dialog, 'Confirm New Password')].map((box) => [box.type, box.autocomplete])).toEqual([
      ['password', 'current-password'],
      ['password', 'new-password'],
      ['password', 'new-password'],
    ])
    expect(
      within(dialog).getByText('Your Healdan Helper and any other signed-in devices will be signed out, and will ask for the new password. This window stays signed in.'),
    ).toBeTruthy()
    expect(within(dialog).getAllByRole('button').map((button) => button.textContent)).toEqual(['Cancel', 'Change Password'])
    await expectNoAxeViolations(dialog)
  })

  it('greys out Change Password until all three are filled and the new password is confirmed, and says a mismatch under Confirm', async () => {
    const { dialog } = await openDialog()
    expect(changeButton(dialog).hasAttribute('disabled')).toBe(true)
    await userEvent.type(field(dialog, 'Current Password'), 'old-one')
    await userEvent.type(field(dialog, 'New Password'), 'tide-lantern')
    expect(changeButton(dialog).hasAttribute('disabled')).toBe(true)

    // Nothing is said while Confirm is being typed right
    const confirm = field(dialog, 'Confirm New Password')
    await userEvent.type(confirm, 'tide')
    expect(within(dialog).queryByText("This isn't the same as the new password.")).toBeNull()
    expect(changeButton(dialog).hasAttribute('disabled')).toBe(true)
    await userEvent.type(confirm, 'x')
    expect(within(dialog).getByText("This isn't the same as the new password.")).toBeTruthy()
    expect(errorOf(confirm)).toBe("This isn't the same as the new password.")
    expect(changeButton(dialog).hasAttribute('disabled')).toBe(true)

    await userEvent.clear(confirm)
    await userEvent.type(confirm, 'tide-lantern')
    expect(within(dialog).queryByText("This isn't the same as the new password.")).toBeNull()
    expect(changeButton(dialog).hasAttribute('disabled')).toBe(false)
  })

  it('changes it, closes, says so, and asks again for the devices the change signed out', async () => {
    let sent: unknown
    const { api, dialog, queryClient } = await openDialog('/', {
      'POST /v1/me/password': ({ body }: { body?: unknown }) => {
        sent = body
        return undefined
      },
    })
    queryClient.setQueryData(['auth', 'tokens'], page([]))
    await fill(dialog, 'old-one', 'tide-lantern')
    await userEvent.click(changeButton(dialog))

    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Change Password' })).toBeNull())
    expect(sent).toEqual({ currentPassword: 'old-one', newPassword: 'tide-lantern' })
    expect(api.callsTo('POST /v1/me/password')).toHaveLength(1)
    expect(await screen.findByText('Password changed. Your other devices will ask for it next time.')).toBeTruthy()
    expect(queryClient.getQueryState(['auth', 'tokens'])?.isInvalidated).toBe(true)
    // This window stays signed in
    expect(screen.getByRole('banner')).toBeTruthy()
  })

  it('sends with Enter once it may', async () => {
    const { api, dialog } = await openDialog('/', { 'POST /v1/me/password': undefined })
    await fill(dialog, 'old-one', 'tide-lantern')
    await userEvent.keyboard('{Enter}')
    await waitFor(() => expect(api.callsTo('POST /v1/me/password')).toHaveLength(1))
  })

  it('holds while it is on its way: Cancel is greyed out, and Esc does nothing', async () => {
    let answer: (value: unknown) => void = () => {}
    const { dialog } = await openDialog('/', { 'POST /v1/me/password': () => new Promise((resolve) => (answer = resolve)) })
    await fill(dialog, 'old-one', 'tide-lantern')
    await userEvent.click(changeButton(dialog))

    await waitFor(() => expect(within(dialog).getByRole('button', { name: 'Cancel' }).hasAttribute('disabled')).toBe(true))
    await userEvent.keyboard('{Escape}')
    expect(screen.getByRole('dialog', { name: 'Change Password' })).toBe(dialog)
    answer(undefined)
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Change Password' })).toBeNull())
  })

  it('says a wrong current password under it, in the server\'s words, with the focus there and what was typed kept', async () => {
    const { dialog } = await openDialog('/', {
      'POST /v1/me/password': validation([{ field: 'currentPassword', code: 'wrong', detail: "That isn't your current password." }]),
    })
    await fill(dialog, 'not-it', 'tide-lantern')
    await userEvent.click(changeButton(dialog))

    const current = field(dialog, 'Current Password')
    await waitFor(() => expect(errorOf(current)).toBe("That isn't your current password."))
    expect(current.getAttribute('aria-invalid')).toBe('true')
    expect(document.activeElement).toBe(current)
    expect([current.value, field(dialog, 'New Password').value, field(dialog, 'Confirm New Password').value]).toEqual(['not-it', 'tide-lantern', 'tide-lantern'])
    expect(within(dialog).queryByRole('alert')).toBeNull()
    await expectNoAxeViolations(dialog)

    // Typing in it again takes the sentence away
    await userEvent.type(current, '!')
    expect(errorOf(current)).toBe('')
  })

  it("lists the firm's rules a new password breaks under it, each in the server's words, with the focus there", async () => {
    const { dialog } = await openDialog('/', {
      'POST /v1/me/password': validation([
        { field: 'newPassword', code: 'weak', detail: 'Use at least 8 characters.' },
        { field: 'newPassword', code: 'weak', detail: 'Use at least one digit.' },
      ]),
    })
    await fill(dialog, 'old-one', 'short')
    await userEvent.click(changeButton(dialog))

    const next = field(dialog, 'New Password')
    await waitFor(() => expect(document.activeElement).toBe(next))
    const rules = within(dialog).getByRole('list')
    expect(within(rules).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Use at least 8 characters.', 'Use at least one digit.'])
    expect(errorOf(next)).toBe('Use at least 8 characters.Use at least one digit.')
    await expectNoAxeViolations(dialog)
  })

  it('says a password used before under the new one, saying when', async () => {
    const detail = 'You used this password before, on 3 Oct 2026. Choose one you haven\'t used.'
    const { dialog } = await openDialog('/', { 'POST /v1/me/password': validation([{ field: 'newPassword', code: 'used-before', detail }]) })
    await fill(dialog, 'old-one', 'old-two')
    await userEvent.click(changeButton(dialog))

    const next = field(dialog, 'New Password')
    await waitFor(() => expect(errorOf(next)).toBe(detail))
    expect(document.activeElement).toBe(next)
  })

  // The checks the server makes before the passwords, and the sign-in block after too many wrong ones
  for (const [what, refusal, line] of [
    ['the sign-in block (429)', problem(429, 'too-many-attempts', 'Too many wrong passwords. Try again in 15 minutes.'), 'Too many wrong passwords. Try again in 15 minutes.'],
    ['an account a provider holds (409)', problem(409, 'refused', 'Your password is kept by your sign-in provider.'), 'Your password is kept by your sign-in provider.'],
    ['the web session only (403)', problem(403, 'web-session-only', 'Change your password from the web page.'), 'Change your password from the web page.'],
    ['a request that is not valid (400)', problem(400, 'bad-request', 'That request was not valid JSON.'), 'That request was not valid JSON.'],
    ['a server error, in the catalogue\'s words', problem(500, 'server-error', 'java.lang.IllegalStateException'), 'Something went wrong.'],
    ['a failure with no answer', new TypeError('Failed to fetch'), 'Something went wrong.'],
  ] as const) {
    it(`says ${what} as a line at the top, keeping what was typed`, async () => {
      const { dialog } = await openDialog('/', { 'POST /v1/me/password': () => Promise.reject(refusal) })
      await fill(dialog, 'old-one', 'tide-lantern')
      await userEvent.click(changeButton(dialog))

      const alert = await within(dialog).findByRole('alert')
      expect(alert.textContent).toBe(line)
      // At the top, before the fields
      expect(alert.compareDocumentPosition(field(dialog, 'Current Password')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
      expect(field(dialog, 'Current Password').value).toBe('old-one')
      expect(screen.getByRole('dialog', { name: 'Change Password' })).toBe(dialog)
    })
  }

  it('Cancel closes it and changes nothing', async () => {
    const { api, dialog } = await openDialog()
    await fill(dialog, 'old-one', 'tide-lantern')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Change Password' })).toBeNull())
    expect(api.callsTo('POST /v1/me/password')).toHaveLength(0)
  })
})
