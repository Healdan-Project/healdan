// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render } from '@testing-library/react'
import { createMemoryHistory, createRootRoute, createRoute, createRouter, RouterProvider } from '@tanstack/react-router'
import type { ReactNode } from 'react'

/**
 * A router that draws one part at /app/ and has the app's /folders/$id and /doc/$ref addresses, for a part that holds
 * links. Load it before drawing it; `renderPreview(<RouterProvider router={router} />)` gives the part the fake API too.
 */
export function testRouter(ui: ReactNode) {
  const root = createRootRoute({ component: () => <>{ui}</> })
  const index = createRoute({ getParentRoute: () => root, path: '/' })
  const folders = createRoute({ getParentRoute: () => root, path: 'folders/$id' })
  const doc = createRoute({ getParentRoute: () => root, path: 'doc/$ref' })
  return createRouter({
    routeTree: root.addChildren([index, folders, doc]),
    basepath: '/app',
    history: createMemoryHistory({ initialEntries: ['/app/'] }),
  })
}

/** One part under a router that has the app's addresses (testRouter), for a part that holds links and nothing else of the app. */
export async function renderWithRouter(ui: ReactNode) {
  const router = testRouter(ui)
  await router.load()
  return render(<RouterProvider router={router} />)
}
