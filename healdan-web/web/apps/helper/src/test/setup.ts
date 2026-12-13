// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { afterEach, beforeEach, vi } from 'vitest'
import { installCommonTestSetup } from '../../../../packages/ui/src/test/common'

// The resets every app's tests share (packages/ui/src/test/common.ts): the helper's pages draw the shared parts, as the
// User and Admin apps do
installCommonTestSetup()

beforeEach(() => {
  // The Save page ends its session with a plain fetch (save/session.ts), which never leaves a test: a test reads its calls
  vi.stubGlobal('fetch', vi.fn(async () => new Response(null, { status: 204 })))
})

afterEach(() => {
  // A test's address isn't the next one's
  window.history.replaceState(null, '', '/')
})
