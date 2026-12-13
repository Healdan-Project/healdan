// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

/**
 * What ends the page's web session, the one the helper handed over, once however often it's called (the helper's Save
 * page spec, section 7.2): `DELETE /v1/session` with the header the API client sends on every change, and `keepalive`,
 * so it still goes as the window closes. A failure is left to CE's timeout and the token's revocation.
 */
export function sessionEnder(): () => void {
  let ended = false
  return () => {
    if (ended) return
    ended = true
    fetch('/api/v1/session', { method: 'DELETE', credentials: 'same-origin', keepalive: true, headers: { 'X-Healdan-Client': 'web' } }).catch(() => {})
  }
}
