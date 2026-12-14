// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import { createQueryClient, createSignedOut } from '@healdan/shell'
import { describe, expect, it, vi } from 'vitest'
import { App } from './App'
import { fakeApi } from './test/fakeApi'

function draw(path: string) {
  return render(<App api={fakeApi()} queryClient={createQueryClient({ retry: false })} signedOut={createSignedOut()} path={path} />)
}

describe('The helper pages', () => {
  it('draw Save to Healdan at /helper/save, which opens on Recent Folders', async () => {
    for (const path of ['/helper/save', '/helper/save/']) {
      const { unmount } = draw(path)
      expect(await screen.findByRole('heading', { level: 1, name: 'Recent Folders' })).toBeTruthy()
      expect(screen.getByRole('button', { name: 'Save' })).toBeTruthy()
      unmount()
    }
  })

  it('draw Open from Healdan at /helper/open, which opens on Recent Documents', async () => {
    for (const path of ['/helper/open', '/helper/open/']) {
      const { unmount } = draw(path)
      expect(await screen.findByRole('heading', { level: 1, name: 'Recent Documents' })).toBeTruthy()
      expect(screen.getByRole('button', { name: 'Open' })).toBeTruthy()
      unmount()
    }
  })

  it('draw Properties at /helper/properties, for the document the helper named', async () => {
    for (const path of ['/helper/properties', '/helper/properties/']) {
      const bridge = { request: Promise.resolve({ docNumber: 12 }), send: vi.fn() }
      const { unmount } = render(
        <App api={fakeApi()} queryClient={createQueryClient({ retry: false })} signedOut={createSignedOut()} path={path} propertiesBridge={bridge} />,
      )
      expect(await screen.findByRole('heading', { level: 1, name: 'Letter to Jane Smith.odt' })).toBeTruthy()
      expect(await screen.findByRole('button', { name: 'Cancel' })).toBeTruthy()
      unmount()
    }
  })

  it("say an address they don't have isn't found", () => {
    for (const path of ['/helper/', '/helper/open/more', '/helper/save/more', '/helper/properties/more']) {
      const { unmount } = draw(path)
      expect(screen.getByText("Not found, or you can't see it.")).toBeTruthy()
      expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
      unmount()
    }
  })
})
