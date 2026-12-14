// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import { createQueryClient, createSignedOut } from '@healdan/shell'
import { describe, expect, it } from 'vitest'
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

  it("say an address they don't have isn't found", () => {
    for (const path of ['/helper/', '/helper/open/more', '/helper/save/more']) {
      const { unmount } = draw(path)
      expect(screen.getByText("Not found, or you can't see it.")).toBeTruthy()
      expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
      unmount()
    }
  })
})
