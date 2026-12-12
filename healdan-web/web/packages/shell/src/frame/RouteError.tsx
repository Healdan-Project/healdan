// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { ErrorPanel } from './ErrorPanel'

/**
 * A view that failed as it drew (M6 spec 10.7), every app's router's `defaultErrorComponent`: the catalogue's short message
 * and Try Again, which asks the server again for what the views show and draws the view anew. Never the error's own text.
 * Its props are TanStack Router's error component's, written out, as this package registers no router.
 */
export function RouteError({ error, reset }: { error: unknown; reset: () => void }) {
  const queryClient = useQueryClient()
  return (
    <ErrorPanel
      error={error}
      onRetry={() => {
        void queryClient.invalidateQueries()
        reset()
      }}
    />
  )
}
