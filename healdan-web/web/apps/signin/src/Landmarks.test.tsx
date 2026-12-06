// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { start } from './main'
import { SignInPage } from './SignInPage'
import { expectNoAxeViolations } from './test/axe'
import { fakeServer, json, problem, serverInfo } from './test/fakeServer'

vi.mock('@healdan/shell', async (original) => ({ ...(await original<typeof import('@healdan/shell')>()), goTo: vi.fn() }))

// Every view has its page's landmarks (a banner, a main and the credits' footer) and nothing outside them: axe's `region`
async function open(address: string) {
  window.history.replaceState(null, '', address)
  const { container } = render(<SignInPage />)
  await screen.findByRole('heading', { level: 1 })
  return container
}

describe("The sign-in page's landmarks", () => {
  let unmount: (() => void) | undefined
  afterEach(() => act(() => unmount?.()))

  it('has a banner for the name and a main for the form', async () => {
    fakeServer()
    const page = await open('/signin/')
    expect(screen.getByRole('banner').textContent).toContain('Healdan')
    expect(screen.getByRole('main').contains(screen.getByLabelText('Username'))).toBe(true)
    await expectNoAxeViolations(page)
  })

  it('has none to fix on the form with providers, and after a refusal', async () => {
    fakeServer({
      info: serverInfo({ providers: [{ id: 'entra', label: 'Sign In with Microsoft' }] }),
      session: () => problem(401, 'sign-in-failed', 'The username or password is wrong.'),
    })
    const page = await open('/signin/?signin=no-group')
    await expectNoAxeViolations(page)
    await userEvent.click(screen.getByRole('link', { name: 'Sign In with a Password' }))
    await userEvent.type(screen.getByLabelText('Username'), 'pnair')
    await userEvent.type(screen.getByLabelText('Password'), 'wrong{Enter}')
    await screen.findByText('The username or password is wrong.')
    await expectNoAxeViolations(page)
  })

  it('has none to fix on the forced change', async () => {
    fakeServer({ session: () => problem(401, 'password-must-change', 'Your password has to change before you can sign in.') })
    const page = await open('/signin/')
    await userEvent.type(screen.getByLabelText('Username'), 'pnair')
    await userEvent.type(screen.getByLabelText('Password'), 'old{Enter}')
    await screen.findByRole('heading', { name: 'Choose a New Password' })
    await expectNoAxeViolations(page)
  })

  it('has none to fix on Forgot Your Password?', async () => {
    fakeServer({ session: () => json({ landing: '/app/' }) })
    const page = await open('/signin/forgot')
    await expectNoAxeViolations(page)
  })

  it('has none to fix on the page at an address that is not secure', async () => {
    fakeServer()
    window.history.replaceState(null, '', '/signin/')
    const root = document.body.appendChild(document.createElement('div'))
    act(() => {
      unmount = start(root, false)
    })
    await screen.findByRole('link', { name: 'Open the Secure Address' })
    expect(screen.getByRole('banner')).toBeTruthy()
    expect(screen.getByRole('main')).toBeTruthy()
    await expectNoAxeViolations(root)
    act(() => unmount?.())
    unmount = undefined
    root.remove()
  })
})
