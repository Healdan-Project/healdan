// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useState } from 'react'
import { createApi, type components } from '@healdan/api'

export type ServerInfo = components['schemas']['ServerInfo']

/**
 * What the server says of itself (`GET /v1/server`, a public route): its providers, the label of the password link,
 * its secure address, whether Forgot Your Password? is offered and whether it needs a restart. `info` is undefined until
 * it answers; `failed` is true when it can't be asked, and the page then draws the form without providers.
 */
export function useServerInfo(): { info: ServerInfo | undefined; failed: boolean } {
  const [state, setState] = useState<{ info: ServerInfo | undefined; failed: boolean }>({ info: undefined, failed: false })
  useEffect(() => {
    const asking = new AbortController()
    createApi()
      .get<ServerInfo>('/v1/server', undefined, { signal: asking.signal })
      .then(
        (info) => setState({ info, failed: false }),
        () => {
          if (!asking.signal.aborted) setState({ info: undefined, failed: true })
        },
      )
    return () => asking.abort()
  }, [])
  return state
}
