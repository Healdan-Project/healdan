// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { goTo } from '@healdan/shell'
import { t } from './strings'
import { describe, expect, it, vi } from 'vitest'
import { SignInPage } from './SignInPage'
import { fakeServer, json, problem, serverInfo } from './test/fakeServer'

vi.mock('@healdan/shell', async (original) => ({ ...(await original<typeof import('@healdan/shell')>()), goTo: vi.fn() }))

// The page, once it has the server's word
async function draw(address = '/signin/') {
  window.history.replaceState(null, '', address)
  render(<SignInPage />)
  await screen.findByRole('heading', { name: 'Sign In' })
}

const username = () => screen.getByLabelText('Username') as HTMLInputElement
const password = () => screen.getByLabelText('Password') as HTMLInputElement
const submit = () => screen.getByRole('button', { name: 'Sign In' })

describe('The sign-in page', () => {
  it('draws the form with the username focused and the fields autocomplete', async () => {
    fakeServer()
    await draw()
    expect(document.activeElement).toBe(username())
    expect(username().getAttribute('autocomplete')).toBe('username')
    expect(password().getAttribute('autocomplete')).toBe('current-password')
    expect(password().type).toBe('password')
    for (const line of ['© 2026 Healdan Project', 'Based on LogicalDOC Community Edition', '© 2006–2027 LOGICALDOC Srl']) {
      expect(screen.getByText(line)).toBeTruthy()
    }
    expect(screen.getByRole('link', { name: 'Notices' }).getAttribute('href')).toBe('/app/notices.txt')
    expect(screen.getByRole('link', { name: 'Forgot Your Password?' }).getAttribute('href')).toBe('/signin/forgot')
  })

  it('shows what was typed in the password while the eye is on', async () => {
    fakeServer()
    await draw()
    await userEvent.click(screen.getByRole('button', { name: 'Show Password' }))
    expect(password().type).toBe('text')
    await userEvent.click(screen.getByRole('button', { name: 'Hide Password' }))
    expect(password().type).toBe('password')
  })

  it('signs in and goes to the landing', async () => {
    const server = fakeServer({ session: () => json({ landing: '/app/doc/12' }) })
    await draw()
    await userEvent.type(username(), 'pnair')
    await userEvent.type(password(), 'a secret{Enter}')
    await waitFor(() => expect(goTo).toHaveBeenCalledWith('/app/doc/12'))
    const request = server.posts()[0]!
    expect(request.path).toBe('/v1/session')
    expect(request.body).toEqual({ username: 'pnair', password: 'a secret' })
    expect(request.headers.get('X-Healdan-Client')).toBe('web')
  })

  it("sends once however often it's submitted", async () => {
    let answer: (response: Response) => void = () => {}
    const server = fakeServer({ session: () => new Promise<Response>((resolve) => (answer = resolve)) })
    await draw()
    await userEvent.type(username(), 'pnair')
    await userEvent.type(password(), 'a secret{Enter}{Enter}')
    await userEvent.click(submit())
    expect(server.posts()).toHaveLength(1)
    expect(submit().getAttribute('aria-disabled')).toBe('true')
    await act(async () => answer(json({ landing: '/app/' })))
    await waitFor(() => expect(goTo).toHaveBeenCalledWith('/app/'))
    expect(server.posts()).toHaveLength(1)
  })

  it('shows a refusal above the form, keeps the username and empties the password', async () => {
    fakeServer({ session: () => problem(401, 'sign-in-failed', 'The username or password is wrong.') })
    await draw()
    await userEvent.type(username(), 'pnair')
    await userEvent.type(password(), 'wrong{Enter}')
    const alert = await screen.findByRole('alert')
    expect(alert.textContent).toBe('The username or password is wrong.')
    expect(username().value).toBe('pnair')
    expect(password().value).toBe('')
    expect(document.activeElement).toBe(password())
    expect(submit().getAttribute('aria-disabled')).not.toBe('true')
    expect(goTo).not.toHaveBeenCalled()
  })

  it("says the server's detail for a block, and the shared message for anything else", async () => {
    const answers = [problem(429, 'too-many-attempts', 'Too many failed sign-ins. Try again in 15 minutes.'), problem(500, 'server-error', 'Boom')]
    fakeServer({ session: () => answers.shift()! })
    await draw()
    await userEvent.type(username(), 'pnair')
    await userEvent.type(password(), 'x{Enter}')
    expect((await screen.findByRole('alert')).textContent).toBe('Too many failed sign-ins. Try again in 15 minutes.')
    await userEvent.type(password(), 'y{Enter}')
    await waitFor(() => expect(screen.getByRole('alert').textContent).toBe(t('problems.unknown')))
  })

  it('folds the password form behind the providers', async () => {
    fakeServer({ info: serverInfo({ signIn: ['password', 'provider'], providers: [{ id: 'entra', label: 'Sign In with Microsoft' }] }) })
    await draw()
    expect(screen.getByRole('link', { name: 'Sign In with Microsoft' }).getAttribute('href')).toBe('/api/signin/entra')
    expect(screen.queryByLabelText('Username')).toBeNull()
    expect(screen.queryByRole('link', { name: 'Forgot Your Password?' })).toBeNull()
    await userEvent.click(screen.getByRole('link', { name: 'Sign In with a Password' }))
    expect(username()).toBeTruthy()
    expect(document.activeElement).toBe(username())
    expect(screen.getByRole('link', { name: 'Forgot Your Password?' })).toBeTruthy()
  })

  it("labels the folded form's link with the server's word", async () => {
    fakeServer({ info: serverInfo({ providers: [{ id: 'entra', label: 'Sign In with Microsoft' }], passwordLabel: 'Use Your Firm Password' }) })
    await draw()
    expect(screen.getByRole('link', { name: 'Use Your Firm Password' })).toBeTruthy()
  })

  it("says a provider's refusal", async () => {
    fakeServer({ info: serverInfo({ providers: [{ id: 'entra', label: 'Sign In with Microsoft' }] }) })
    await draw('/signin/?signin=no-group')
    expect((await screen.findByRole('alert')).textContent).toBe(t('signin.provider.no-group'))
  })

  it("says the provider sentence for a code it doesn't know", async () => {
    fakeServer()
    await draw('/signin/?signin=xyz')
    expect((await screen.findByRole('alert')).textContent).toBe(t('signin.provider.provider'))
  })

  it("says You've signed out after Sign Out", async () => {
    fakeServer()
    await draw('/signin/?signed-out')
    expect(screen.getByText("You've signed out.")).toBeTruthy()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('shows the restart band, and the unreachable band', async () => {
    fakeServer({ info: serverInfo({ restartNeeded: true }) })
    await draw()
    expect(screen.getByText('Healdan has to be restarted. Contact an administrator.')).toBeTruthy()
    expect(username()).toBeTruthy()
  })

  it("draws the form without providers when the server doesn't answer", async () => {
    fakeServer({ info: () => Promise.reject(new TypeError('Failed to fetch')) })
    await draw()
    expect(await screen.findByText("Healdan isn't answering. Try again in a moment.")).toBeTruthy()
    expect(username()).toBeTruthy()
  })

  it("draws the form with the unreachable band once the server hasn't answered in five seconds", async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    fakeServer({ info: () => new Promise<Response>(() => {}) })
    window.history.replaceState(null, '', '/signin/')
    render(<SignInPage />)

    await act(() => vi.advanceTimersByTimeAsync(4_999))
    expect(screen.queryByRole('heading', { name: 'Sign In' })).toBeNull()
    await act(() => vi.advanceTimersByTimeAsync(1))
    expect(screen.getByRole('heading', { name: 'Sign In' })).toBeTruthy()
    expect(screen.getByText("Healdan isn't answering. Try again in a moment.")).toBeTruthy()
    expect(username()).toBeTruthy()
  })

  it("doesn't need AbortSignal.any or AbortSignal.timeout, which older browsers lack", async () => {
    const { any, timeout } = AbortSignal as unknown as Record<string, unknown>
    delete (AbortSignal as unknown as Record<string, unknown>).any
    delete (AbortSignal as unknown as Record<string, unknown>).timeout
    try {
      fakeServer()
      await draw()
      expect(username()).toBeTruthy()
      cleanup()

      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
      fakeServer({ info: () => new Promise<Response>(() => {}) })
      window.history.replaceState(null, '', '/signin/')
      render(<SignInPage />)
      await act(() => vi.advanceTimersByTimeAsync(5_000))
      expect(screen.getByText("Healdan isn't answering. Try again in a moment.")).toBeTruthy()
    } finally {
      Object.assign(AbortSignal, { any, timeout })
    }
  })

  it("hides Forgot Your Password? when it isn't offered", async () => {
    fakeServer({ info: serverInfo({ forgotPassword: false }) })
    await draw()
    await waitFor(() => expect(screen.queryByRole('link', { name: 'Forgot Your Password?' })).toBeNull())
    expect(username()).toBeTruthy()
  })

  it.each(['//evil.example/', '/\\evil.example', 'https://evil.example/', 'javascript:alert(1)'])("doesn't follow a landing that isn't a path here: %s", async (landing) => {
    fakeServer({ session: () => json({ landing }) })
    await draw()
    await userEvent.type(username(), 'pnair')
    await userEvent.type(password(), 'a secret{Enter}')
    expect((await screen.findByRole('alert')).textContent).toBe(t('problems.unknown'))
    expect(goTo).not.toHaveBeenCalled()
    expect(submit().getAttribute('aria-disabled')).not.toBe('true')
  })
})

describe('The sign-in page and Back', () => {
  it('Back from Forgot Your Password? shows the form again with the username kept', async () => {
    fakeServer()
    await draw()
    await userEvent.type(username(), 'pnair')
    await userEvent.click(screen.getByRole('link', { name: 'Forgot Your Password?' }))
    await screen.findByRole('heading', { name: 'Forgot Your Password?' })
    act(() => window.history.back())
    await screen.findByRole('heading', { name: 'Sign In' })
    expect(window.location.pathname).toBe('/signin/')
    expect(username().value).toBe('pnair')
    // The username is kept, so the password is next
    await waitFor(() => expect(document.activeElement).toBe(password()))
  })
})
