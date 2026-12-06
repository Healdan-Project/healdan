// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { goTo } from '@healdan/shell'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SignInPage } from '../SignInPage'
import { fakeServer, json, problem } from '../test/fakeServer'

vi.mock('@healdan/shell', async (original) => ({ ...(await original<typeof import('@healdan/shell')>()), goTo: vi.fn() }))

const TOKEN = 'Abcdefghijklmnopqrstuvwxyz0123456789_-ABCDE'
const GONE = () => problem(410, 'link-expired', 'This link has expired.')

async function open(fragment = '#' + TOKEN) {
  window.history.replaceState(null, '', '/signin/new-password' + fragment)
  render(<SignInPage />)
}

const next = () => screen.getByLabelText('New Password') as HTMLInputElement
const confirm = () => screen.getByLabelText('Confirm New Password') as HTMLInputElement
const change = () => screen.getByRole('button', { name: 'Change Password and Sign In' })

afterEach(() => {
  expect(localStorage.length).toBe(0)
  expect(sessionStorage.length).toBe(0)
})

describe('The link from the email', () => {
  it('takes the token out of the address before it asks', async () => {
    // What the address says at the moment the server is asked
    let addressWhenAsked = ''
    fakeServer({
      check: () => {
        addressWhenAsked = window.location.pathname + window.location.hash
        return json({ username: 'pnair' })
      },
    })
    const replace = vi.spyOn(window.history, 'replaceState')
    await open()
    await screen.findByText('For pnair')
    expect(replace).toHaveBeenCalledWith(null, '', '/signin/new-password')
    expect(addressWhenAsked).toBe('/signin/new-password')
    expect(window.location.href).not.toContain(TOKEN)
    replace.mockRestore()
  })

  it('sends the token in the body of the check', async () => {
    const server = fakeServer()
    await open()
    await screen.findByText('For pnair')
    expect(server.posts()).toHaveLength(1)
    expect(server.posts()[0]).toMatchObject({ path: '/v1/password-reset/check', body: { token: TOKEN } })
    expect(window.location.hash).toBe('')
  })

  it('names the account and sets the password', async () => {
    const server = fakeServer({ complete: () => json({ landing: '/app/doc/3' }) })
    await open()
    await screen.findByRole('heading', { name: 'Choose a New Password' })
    expect(screen.getByText("Choose the password you'll sign in with from now on.")).toBeTruthy()
    expect(await screen.findByText('For pnair')).toBeTruthy()
    expect(next().getAttribute('autocomplete')).toBe('new-password')
    expect(document.activeElement).toBe(next())
    expect((change() as HTMLButtonElement).disabled).toBe(true)
    await userEvent.type(next(), 'new secret')
    await userEvent.type(confirm(), 'new secret{Enter}')
    await waitFor(() => expect(goTo).toHaveBeenCalledWith('/app/doc/3'))
    const sent = server.posts().find((one) => one.path === '/v1/password-reset/complete')!
    expect(sent.body).toEqual({ token: TOKEN, newPassword: 'new secret' })
    expect(screen.getByRole('link', { name: 'Back to Sign In' }).getAttribute('href')).toBe('/signin/')
  })

  it('a late or used link, found when it is opened', async () => {
    fakeServer({ check: GONE })
    await open()
    await screen.findByRole('heading', { name: 'This Link Has Expired' })
    expect(screen.getByText('A link to choose a new password works once, within 15 minutes of being sent. Ask for another.')).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Send Another Link' }).getAttribute('href')).toBe('/signin/forgot')
    // The step's own way on, drawn as the page's main button (the mockup's), as Open the Secure Address is
    expect(screen.getByRole('link', { name: 'Send Another Link' }).className).toBe('provider')
    expect(screen.getByRole('link', { name: 'Back to Sign In' }).getAttribute('href')).toBe('/signin/')
    expect(screen.queryByLabelText('New Password')).toBeNull()
  })

  it('a late or used link, found when the password is sent', async () => {
    fakeServer({ complete: GONE })
    await open()
    await screen.findByText('For pnair')
    await userEvent.type(next(), 'new secret')
    await userEvent.type(confirm(), 'new secret{Enter}')
    await screen.findByRole('heading', { name: 'This Link Has Expired' })
    expect(screen.getByRole('link', { name: 'Send Another Link' })).toBeTruthy()
    expect(goTo).not.toHaveBeenCalled()
  })

  it('a refused password keeps the step', async () => {
    fakeServer({
      complete: () =>
        new Response(
          JSON.stringify({
            type: 'about:blank',
            title: 'validation',
            status: 422,
            code: 'validation',
            detail: 'Invalid',
            fields: [{ field: 'newPassword', code: 'weak', detail: 'Use at least 8 characters.' }],
          }),
          { status: 422, headers: { 'Content-Type': 'application/problem+json' } },
        ),
    })
    await open()
    await screen.findByText('For pnair')
    await userEvent.type(next(), 'abc')
    await userEvent.type(confirm(), 'abc{Enter}')
    expect(await screen.findByText('Use at least 8 characters.')).toBeTruthy()
    expect(screen.getByRole('heading', { name: 'Choose a New Password' })).toBeTruthy()
    await waitFor(() => expect(document.activeElement).toBe(next()))
    expect(next().value).toBe('abc')
  })

  it('no token at all', async () => {
    const server = fakeServer()
    await open('')
    await screen.findByRole('heading', { name: 'This Link Has Expired' })
    expect(server.posts()).toHaveLength(0)
  })

  it('goes nowhere for a landing that is not a path here', async () => {
    fakeServer({ complete: () => json({ landing: '//evil.example/' }) })
    await open()
    await screen.findByText('For pnair')
    await userEvent.type(next(), 'x')
    await userEvent.type(confirm(), 'x{Enter}')
    expect((await screen.findByRole('alert')).textContent).toBe('Something went wrong.')
    expect(goTo).not.toHaveBeenCalled()
  })
})

describe('A check that fails', () => {
  it.each([
    ['a network failure', () => Promise.reject(new TypeError('Failed to fetch'))],
    ['a 503', () => Promise.resolve(problem(503, 'server-error', 'Starting'))],
  ])('%s is not an expired link, and Try Again asks again with the same token', async (_name, fail) => {
    let asked = 0
    const server = fakeServer({ check: () => (asked++ === 0 ? (fail() as unknown as Response) : json({ username: 'pnair' })) })
    await open()
    expect((await screen.findByRole('alert')).textContent).not.toMatch(/expired/i)
    expect(screen.queryByRole('heading', { name: 'This Link Has Expired' })).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Try Again' }))
    await screen.findByText('For pnair')
    const checks = server.posts().filter((one) => one.path === '/v1/password-reset/check')
    expect(checks.map((one) => one.body)).toEqual([{ token: TOKEN }, { token: TOKEN }])
  })
})
