// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { vi } from 'vitest'
import { installCommonTestSetup } from '../../../../packages/ui/src/test/common'

// The page follows an address (a healdan: link, a download) in one place, which jsdom can't do; a test that cares imports
// `launch` or `launchDownload` from actions/launch and reads what it was asked to follow.
vi.mock('../actions/launch', () => ({ launch: vi.fn(), launchDownload: vi.fn() }))

// The resets every app's tests share (packages/ui/src/test/common.ts)
installCommonTestSetup()
