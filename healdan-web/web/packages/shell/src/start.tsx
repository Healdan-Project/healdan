// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { StrictMode, type ReactElement, type ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import type { Api, components } from '@healdan/api'
import { setLabels } from '@healdan/ui'
import { InsecureAddress } from './frame/InsecureAddress'

/** How long the first draw waits for the server's word for a matter */
export const SERVER_INFO_WAIT_MS = 5_000

export interface StartOptions {
  /** Whether the address is secure; the browser's word by default */
  secure?: boolean
  /**
   * A page drawn in place of the app, before anything else and asking nothing of the server, when it gives one. An element
   * or nothing, never `false` or text: `cond && <Page />` would otherwise draw an empty page in place of the app.
   */
  before?: () => ReactElement | undefined
  /**
   * Makes the app's parts, at a secure address only: its one API client, which asks the server's labels, and what draws
   * the app with them
   */
  prepare: () => { api: Api; app: () => ReactNode }
}

/**
 * Draws an app in `root` (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md §3.1), and gives back what
 * takes it away again.
 *
 * - `before`'s page, when it gives one, as the User app's no-access page at an /admin address.
 * - At an address that isn't secure (plain http://, not the machine itself) the browser sends no Sec-Fetch-Site, so the
 *   web session's route refuses every call: the app says so on InsecureAddress's page, before it makes any call of the
 *   session's (R91); that page asks only the public `GET /v1/server` for the secure address it offers (#345).
 * - Else the app. The firm's word for a matter is set before the first render. If the server can't say, Matter and
 *   Matters stay. If it hasn't said within SERVER_INFO_WAIT_MS, the app is drawn with them, so a server that hangs leaves
 *   the app's own waits and errors, not a blank page; and drawn again with the firm's once they come, which whatever is
 *   drawn from then on shows.
 */
export async function startApp(root: HTMLElement, { secure = window.isSecureContext, before, prepare }: StartOptions): Promise<() => void> {
  const drawn = createRoot(root)
  const page = before?.() ?? (secure ? undefined : <InsecureAddress />)
  if (page !== undefined) {
    drawn.render(<StrictMode>{page}</StrictMode>)
    return () => drawn.unmount()
  }
  const { api, app } = prepare()
  let gone = false
  const draw = () => {
    if (!gone) drawn.render(<StrictMode>{app()}</StrictMode>)
  }
  const named = api.get<components['schemas']['ServerInfo']>('/v1/server').then((info) => setLabels(info.labels))
  let timer: ReturnType<typeof setTimeout> | undefined
  const late = new Promise<boolean>((resolve) => (timer = setTimeout(() => resolve(false), SERVER_INFO_WAIT_MS)))
  const inTime = await Promise.race([named.then(() => true, () => true), late])
  clearTimeout(timer)
  draw()
  if (!inTime) void named.then(draw, () => {})
  return () => {
    gone = true
    drawn.unmount()
  }
}
