// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { cleanup } from '@testing-library/react'
import { resetAnnouncer } from '@healdan/ui'
import { afterEach, vi } from 'vitest'

// Vitest has no globals here, so Testing Library can't register its own cleanup.
afterEach(() => {
  cleanup()
  resetAnnouncer()
  vi.restoreAllMocks()
  vi.useRealTimers()
  // A test's address isn't the next one's
  window.history.replaceState(null, '', '/')
})
