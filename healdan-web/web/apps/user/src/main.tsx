// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createApi } from '@healdan/api'
import { NoAdminAccess, startApp } from '@healdan/shell'
import { App } from './App'
import { createQueryClient } from './queryClient'
import { createAppRouter } from './router'
import { createSignedOut } from './signedOut'

/** Healdan Admin's addresses: /admin and everything under it, a path parameter (/admin;x) too, not /administrator */
const ADMIN = /^\/admin([/;]|$)/

/**
 * Draws the app in `root`, and gives back what takes it away again (@healdan/shell's startApp, which says so at an address
 * that isn't secure, and waits a while for the firm's word for a matter). At Healdan Admin's addresses, where the server
 * sends this page only to someone who isn't an administrator, it says they have no access there before anything else:
 * that needs nothing from the server, at a secure address or not (admin spec 6.1).
 */
export function start(root: HTMLElement, secure = window.isSecureContext): Promise<() => void> {
  return startApp(root, {
    secure,
    before: () => (ADMIN.test(window.location.pathname) ? <NoAdminAccess /> : undefined),
    prepare: () => {
      const signedOut = createSignedOut()
      const api = createApi({ onSignedOut: signedOut.mark })
      const queryClient = createQueryClient()
      const router = createAppRouter()
      return { api, app: () => <App api={api} queryClient={queryClient} signedOut={signedOut} router={router} /> }
    },
  })
}

const root = document.getElementById('root')
if (root) void start(root)
