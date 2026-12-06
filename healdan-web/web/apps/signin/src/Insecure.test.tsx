// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { start } from './main'
import { fakeServer, serverInfo } from './test/fakeServer'

describe('The page at an address that is not secure', () => {
  let root: HTMLElement | undefined
  let unmount: (() => void) | undefined

  afterEach(() => {
    act(() => unmount?.())
    root?.remove()
    vi.restoreAllMocks()
  })

  async function startInsecure() {
    window.history.replaceState(null, '', '/signin/?signed-out')
    root = document.body.appendChild(document.createElement('div'))
    act(() => {
      unmount = start(root!, false)
    })
  }

  it('offers the secure address and no form', async () => {
    fakeServer({ info: serverInfo({ secureAddress: 'https://healdan.example/' }) })
    await startInsecure()
    expect(screen.getByRole('heading', { name: "Healdan Can't Open Here" })).toBeTruthy()
    expect(screen.getByText("This address isn't secure, so Healdan won't take a password here. Use the secure address.")).toBeTruthy()
    const open = await screen.findByRole('link', { name: 'Open the Secure Address' })
    expect(open.getAttribute('href')).toBe('https://healdan.example/signin/?signed-out')
    expect(screen.getByText('https://healdan.example/signin/?signed-out')).toBeTruthy()
    expect(root!.querySelector('input')).toBeNull()
    expect(root!.querySelector('a[href*="frontend.jsp"]')).toBeNull()
  })

  it('asks the person to contact the administrator when the server has no secure address', async () => {
    fakeServer({ info: serverInfo({ secureAddress: null }) })
    await startInsecure()
    expect(await screen.findByText("Contact your administrator for Healdan's secure address, which starts with https://.")).toBeTruthy()
    expect(screen.queryByRole('link', { name: 'Open the Secure Address' })).toBeNull()
    expect(root!.querySelector('input')).toBeNull()
  })
})
