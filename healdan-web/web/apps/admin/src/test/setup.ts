// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { afterEach } from 'vitest'
import { installCommonTestSetup } from '../../../../packages/ui/src/test/common'
import { removeDownloadFrames } from './frames'
import { showPage } from './visibility'

// The resets every app's tests share (packages/ui/src/test/common.ts)
installCommonTestSetup()

afterEach(() => {
  // A download's frame is the page's, not the app's, so it outlives the app drawn
  removeDownloadFrames()
  // A test that hid the page leaves it visible for the next
  showPage()
})
