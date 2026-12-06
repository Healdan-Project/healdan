// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { goTo } from '@healdan/shell'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SignInPage } from '../SignInPage'
import { fakeServer, json, problem } from '../test/fakeServer'

vi.mock('@healdan/shell', async (original) => ({ ...(await original<typeof import('@healdan/shell')>()), goTo: vi.fn() }))

const MUST_CHANGE = () => problem(401, 'password-must-change', 'Your password has to change before you can sign in.')

/** The step, reached as a person reaches it: the right password, answered that it has to change */
async function reach(options: Parameters<typeof fakeServer>[0] = {}) {
  const server = fakeServer({ session: MUST_CHANGE, ...options })
  window.history.replaceState(null, '', '/signin/')
  render(<SignInPage />)
  await screen.findByRole('heading', { name: 'Sign In' })
  await userEvent.type(screen.getByLabelText('Username'), 'pnair')
  await userEvent.type(screen.getByLabelText('Password'), 'old secret{Enter}')
  await screen.findByRole('heading', { name: 'Choose a New Password' })
  return server
}

const next = () => screen.getByLabelText('New Password') as HTMLInputElement
const confirm = () => screen.getByLabelText('Confirm New Password') as HTMLInputElement
const change = () => screen.getByRole('button', { name: 'Change Password and Sign In' })

afterEach(() => {
  expect(localStorage.length).toBe(0)
  expect(sessionStorage.length).toBe(0)
})

describe("The sign-in page's forced change", () => {
  it('a password that has to change moves to the step', async () => {
    await reach()
    expect(screen.getByText('Your password has to change before you can sign in.')).toBeTruthy()
    expect(screen.getByText('Signing in as pnair')).toBeTruthy()
    expect(document.activeElement).toBe(next())
    expect(next().getAttribute('autocomplete')).toBe('new-password')
    expect(confirm().getAttribute('autocomplete')).toBe('new-password')
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('the button waits for two matching passwords', async () => {
    await reach()
    expect((change() as HTMLButtonElement).disabled).toBe(true)
    await userEvent.type(next(), 'new secret')
    expect((change() as HTMLButtonElement).disabled).toBe(true)
    await userEvent.type(confirm(), 'new sec')
    expect(screen.queryByText("This isn't the same as the new password.")).toBeNull()
    await userEvent.type(confirm(), 'xxxx')
    expect(screen.getByText("This isn't the same as the new password.")).toBeTruthy()
    expect((change() as HTMLButtonElement).disabled).toBe(true)
    await userEvent.clear(confirm())
    await userEvent.type(confirm(), 'new secret')
    expect((change() as HTMLButtonElement).disabled).toBe(false)
  })

  it('sends the current password with the new and lands', async () => {
    const server = await reach({ password: () => json({ landing: '/app/doc/3' }) })
    await userEvent.type(next(), 'new secret')
    await userEvent.type(confirm(), 'new secret{Enter}')
    await waitFor(() => expect(goTo).toHaveBeenCalledWith('/app/doc/3'))
    const request = server.posts().find((one) => one.path === '/v1/session/password')!
    expect(request.body).toEqual({ username: 'pnair', currentPassword: 'old secret', newPassword: 'new secret' })
  })

  it.each(['//evil.example/', '/\\evil.example', 'https://evil.example/', 'javascript:alert(1)'])("doesn't follow a landing that isn't a path here: %s", async (landing) => {
    await reach({ password: () => json({ landing }) })
    await userEvent.type(next(), 'new secret')
    await userEvent.type(confirm(), 'new secret{Enter}')
    expect((await screen.findByRole('alert')).textContent).toBe('Something went wrong.')
    expect(goTo).not.toHaveBeenCalled()
    expect((change() as HTMLButtonElement).getAttribute('aria-disabled')).not.toBe('true')
  })

  it("says the server's rules under New Password", async () => {
    await reach({
      password: () =>
        new Response(
          JSON.stringify({
            type: 'about:blank',
            title: 'validation',
            status: 422,
            code: 'validation',
            detail: 'Invalid',
            fields: [
              { field: 'newPassword', code: 'weak', detail: 'Use at least 8 characters.' },
              { field: 'newPassword', code: 'weak', detail: 'Use at least one digit.' },
            ],
          }),
          { status: 422, headers: { 'Content-Type': 'application/problem+json' } },
        ),
    })
    await userEvent.type(next(), 'abc')
    await userEvent.type(confirm(), 'abc{Enter}')
    expect(await screen.findByText('Use at least 8 characters.')).toBeTruthy()
    expect(screen.getByText('Use at least one digit.')).toBeTruthy()
    expect(screen.getByRole('heading', { name: 'Choose a New Password' })).toBeTruthy()
    expect(goTo).not.toHaveBeenCalled()
    await waitFor(() => expect(document.activeElement).toBe(next()))
    expect(next().value).toBe('abc')
  })

  it("says a wrong password or a block as a line above the step", async () => {
    await reach({ password: () => problem(429, 'too-many-attempts', 'Too many failed sign-ins. Try again in 15 minutes.') })
    await userEvent.type(next(), 'abc')
    await userEvent.type(confirm(), 'abc{Enter}')
    expect((await screen.findByRole('alert')).textContent).toContain('Too many failed sign-ins. Try again in 15 minutes.')
    expect(screen.getByRole('heading', { name: 'Choose a New Password' })).toBeTruthy()
  })

  it('Cancel goes back with the username and no password', async () => {
    const server = await reach()
    await userEvent.click(screen.getByRole('link', { name: 'Cancel' }))
    expect(screen.getByRole('heading', { name: 'Sign In' })).toBeTruthy()
    expect((screen.getByLabelText('Username') as HTMLInputElement).value).toBe('pnair')
    expect((screen.getByLabelText('Password') as HTMLInputElement).value).toBe('')
    // The username is kept, so the password is next
    await waitFor(() => expect(document.activeElement).toBe(screen.getByLabelText('Password')))
    // The old password is gone: another try with a new one asks the server afresh
    await userEvent.type(screen.getByLabelText('Password'), 'again{Enter}')
    await screen.findByRole('heading', { name: 'Choose a New Password' })
    await userEvent.type(next(), 'n')
    await userEvent.type(confirm(), 'n{Enter}')
    await waitFor(() => expect(goTo).toHaveBeenCalled())
    const sent = server.posts().find((one) => one.path === '/v1/session/password')!
    expect(sent.body).toEqual({ username: 'pnair', currentPassword: 'again', newPassword: 'n' })
  })
})
