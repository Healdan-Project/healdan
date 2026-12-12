// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createApi } from '@healdan/api'
import { createQueryClient, createSignedOut, startApp } from '@healdan/shell'
import { createAccess, guardApi } from './access'
import { App } from './App'
import { auditListsStale } from './monitoring/queries'
import { createAdminRouter } from './router'

/**
 * Draws the app in `root`, and gives back what takes it away again (@healdan/shell's startApp, which says so at an address
 * that isn't secure, and waits a while for the firm's word for a matter).
 */
export function start(root: HTMLElement, secure = window.isSecureContext): Promise<() => void> {
  return startApp(root, {
    secure,
    prepare: () => {
      const signedOut = createSignedOut()
      const access = createAccess()
      const queryClient = createQueryClient()
      // The one client the app has: guarded here, where it's made, so no screen, loader or router context can reach one
      // that isn't (access.tsx); each change it sends that succeeds makes the audit lists stale, as the change is recorded
      // (P5-R34). The server's labels are asked through it too.
      const api = guardApi(createApi({ onSignedOut: signedOut.mark }), access, signedOut, () => auditListsStale(queryClient))
      const router = createAdminRouter()
      return { api, app: () => <App api={api} access={access} queryClient={queryClient} signedOut={signedOut} router={router} /> }
    },
  })
}

const root = document.getElementById('root')
if (root) void start(root)
