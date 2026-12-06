// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { SignInPage } from '../SignInPage'
import { fakeServer, problem, serverInfo } from '../test/fakeServer'

vi.mock('@healdan/shell', async (original) => ({ ...(await original<typeof import('@healdan/shell')>()), goTo: vi.fn() }))

async function open(address = '/signin/forgot') {
  window.history.replaceState(null, '', address)
  render(<SignInPage />)
}

const send = () => screen.getByRole('button', { name: 'Send the Link' })

describe('Forgot Your Password?', () => {
  it('asks with the username from the form', async () => {
    const server = fakeServer()
    await open('/signin/')
    await userEvent.type(await screen.findByLabelText('Username'), 'pnair')
    await userEvent.click(screen.getByRole('link', { name: 'Forgot Your Password?' }))
    await screen.findByRole('heading', { name: 'Forgot Your Password?' })
    expect(screen.getByText('Give your username. Healdan emails a link to choose a new password to the address your account has.')).toBeTruthy()
    expect((screen.getByLabelText('Username') as HTMLInputElement).value).toBe('pnair')
    expect(window.location.pathname).toBe('/signin/forgot')
    await userEvent.click(send())
    await screen.findByRole('heading', { name: 'Check Your Email' })
    expect(server.posts().find((one) => one.path === '/v1/password-reset')!.body).toEqual({ username: 'pnair' })
    expect(screen.getByText('If pnair is an account with an email address, a link to choose a new password is on its way. It works once, within 15 minutes.')).toBeTruthy()
    expect(screen.getByText('Nothing has changed yet: your password works until you choose a new one.')).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Back to Sign In' }).getAttribute('href')).toBe('/signin/')
  })

  it('starts empty when it is opened by its address, and sends what is typed, trimmed', async () => {
    const server = fakeServer()
    await open()
    await screen.findByRole('heading', { name: 'Forgot Your Password?' })
    expect((screen.getByLabelText('Username') as HTMLInputElement).value).toBe('')
    expect(document.activeElement).toBe(screen.getByLabelText('Username'))
    await userEvent.type(screen.getByLabelText('Username'), ' pnair {Enter}')
    await screen.findByRole('heading', { name: 'Check Your Email' })
    expect(server.posts()[0]!.body).toEqual({ username: 'pnair' })
  })

  it('says the same whatever the answer', async () => {
    fakeServer({ reset: () => problem(422, 'required', 'Say who.') })
    await open()
    await userEvent.type(await screen.findByLabelText('Username'), 'nobody{Enter}')
    await screen.findByRole('heading', { name: 'Check Your Email' })
    expect(screen.getByText('If nobody is an account with an email address, a link to choose a new password is on its way. It works once, within 15 minutes.')).toBeTruthy()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('says the same when the server cannot be reached, with the shared problem line', async () => {
    fakeServer()
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      if (String(input).endsWith('/v1/server')) return new Response(JSON.stringify(serverInfo()), { status: 200, headers: { 'Content-Type': 'application/json' } })
      throw new TypeError('Failed to fetch')
    })
    await open()
    await userEvent.type(await screen.findByLabelText('Username'), 'pnair{Enter}')
    await screen.findByRole('heading', { name: 'Check Your Email' })
    expect(screen.getByText(/If pnair is an account/)).toBeTruthy()
    const line = screen.getByRole('alert').textContent ?? ''
    expect(line).not.toMatch(/pnair|exist|account/i)
  })

  it('says to contact an administrator when not offered', async () => {
    const server = fakeServer({ info: serverInfo({ forgotPassword: false }) })
    await open()
    await screen.findByText('Contact an administrator to reset your password.')
    expect(screen.queryByLabelText('Username')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Send the Link' })).toBeNull()
    expect(screen.getByRole('link', { name: 'Back to Sign In' }).getAttribute('href')).toBe('/signin/')
    await waitFor(() => expect(server.posts()).toHaveLength(0))
  })

  it('does not send a blank username', async () => {
    const server = fakeServer()
    await open()
    await screen.findByRole('heading', { name: 'Forgot Your Password?' })
    expect((send() as HTMLButtonElement).disabled).toBe(true)
    expect(server.posts()).toHaveLength(0)
  })
})
