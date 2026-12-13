// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createApi } from '@healdan/api'
import { createQueryClient, createSignedOut, startApp } from '@healdan/shell'
import { App } from './App'

/**
 * Draws the pages in `root`, and gives back what takes them away again (@healdan/shell's startApp, which says so at an
 * address that isn't secure, and waits a while for the firm's word for a matter).
 */
export function start(root: HTMLElement, secure = window.isSecureContext): Promise<() => void> {
  return startApp(root, {
    secure,
    prepare: () => {
      const signedOut = createSignedOut()
      const queryClient = createQueryClient()
      const api = createApi({ onSignedOut: signedOut.mark })
      return { api, app: () => <App api={api} queryClient={queryClient} signedOut={signedOut} /> }
    },
  })
}

const root = document.getElementById('root')
if (root) void start(root)
