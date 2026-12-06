// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { goTo } from '@healdan/shell'

/** A path on this server: one slash, then neither another slash nor a backslash, which browsers read as `//host` */
const PATH_ON_THIS_SERVER = /^\/(?![/\\])/

/**
 * Goes to the landing a sign-in answered, only when it is a path on this server, and says whether it did. The server
 * answers only paths; the page checks anyway, so no answer can send the person, with their session, to another site.
 */
export function followLanding(landing: unknown): boolean {
  if (typeof landing !== 'string' || !PATH_ON_THIS_SERVER.test(landing)) return false
  goTo(landing)
  return true
}
