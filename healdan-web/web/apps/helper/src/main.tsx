// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createApi } from '@healdan/api'
import { createQueryClient, createSignedOut, startApp } from '@healdan/shell'
import { App } from './App'
import { connectBridge, openRequest, pageOf, propertiesRequest, saveRequest } from './bridge'

/**
 * Draws the pages in `root`, and gives back what takes them away again (@healdan/shell's startApp, which says so at an
 * address that isn't secure, and waits a while for the firm's word for a matter).
 *
 * The page's bridge is connected first, so the helper hears `ready` at once: startApp may wait up to
 * SERVER_INFO_WAIT_MS for the firm's word, as long as the helper waits for `ready` before it opens its own window. At an
 * address that isn't secure it isn't connected, as the page can't work there: the helper, hearing nothing, opens its own.
 */
export function start(root: HTMLElement, secure = window.isSecureContext, path = window.location.pathname): Promise<() => void> {
  const page = secure ? pageOf(path) : null
  const saveBridge = page === 'save' ? connectBridge(saveRequest) : undefined
  const openBridge = page === 'open' ? connectBridge(openRequest) : undefined
  // The Properties page takes its bridge from here when Task 11 draws it
  if (page === 'properties') connectBridge(propertiesRequest)
  return startApp(root, {
    secure,
    prepare: () => {
      const signedOut = createSignedOut()
      const queryClient = createQueryClient()
      const api = createApi({ onSignedOut: signedOut.mark })
      return { api, app: () => <App api={api} queryClient={queryClient} signedOut={signedOut} path={path} saveBridge={saveBridge} openBridge={openBridge} /> }
    },
  })
}

const root = document.getElementById('root')
if (root) void start(root)
