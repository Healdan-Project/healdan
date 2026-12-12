// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { cleanup } from '@testing-library/react'
import { afterEach, vi } from 'vitest'
import { resetAnnouncer } from '../announcer'
import { clearToasts } from '../components/Toast'
import { setLabels } from '../strings'
import { installIntersectionObserver } from './intersection'
import { resetListSize } from './listSize'
import { resetViewport } from './viewport'

/**
 * What the User and Admin apps' and the packages' tests set up, and put back after each test, so that no test sees what
 * the one before it left (the sign-in page's setup keeps its own). A setup file calls it first, then adds its own.
 */
export function installCommonTestSetup(): void {
  // A list's next page loads as its end comes into view, which a test says with bringObservedIntoView()
  installIntersectionObserver()
  // The router scrolls to the top on each address, which jsdom doesn't do and says so on every test.
  window.scrollTo = () => {}

  // Vitest has no globals here, so Testing Library can't register its own cleanup.
  afterEach(() => {
    cleanup()
    // React Aria's first announcement waits 100 ms, which can outlast the test file's page
    resetAnnouncer()
    vi.useRealTimers()
    clearToasts()
    resetViewport()
    resetListSize()
    // What a test kept as a preference (the panes' widths, a list's columns) isn't the next one's
    window.localStorage.clear()
    setLabels({ matter: 'Matter', matters: 'Matters' })
  })
}
