// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { afterEach } from 'vitest'
import { installCommonTestSetup } from '../../../../packages/ui/src/test/common'

// The resets every app's tests share (packages/ui/src/test/common.ts): the helper's pages draw the shared parts, as the
// User and Admin apps do
installCommonTestSetup()

afterEach(() => {
  // A test's address isn't the next one's
  window.history.replaceState(null, '', '/')
})
