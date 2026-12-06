// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { Insecure } from './Insecure'
import { SignInPage } from './SignInPage'

/**
 * Draws the page in `root`, and gives back what takes it away again. At an address that isn't secure (plain http://, not
 * the machine itself) it draws only Insecure, which takes no password and makes no call of the session's (R91).
 */
export function start(root: HTMLElement, secure = window.isSecureContext): () => void {
  const drawn = createRoot(root)
  drawn.render(<StrictMode>{secure ? <SignInPage /> : <Insecure />}</StrictMode>)
  return () => drawn.unmount()
}

const root = document.getElementById('root')
if (root) start(root)
