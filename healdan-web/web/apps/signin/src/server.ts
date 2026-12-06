// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useState } from 'react'
import { createApi, type components } from '@healdan/api'

export type ServerInfo = components['schemas']['ServerInfo']

/** How long the page waits for the server's word before it draws the form without it, as the apps wait */
const SERVER_INFO_WAIT_MS = 5_000

/**
 * What the server says of itself (`GET /v1/server`, a public route): its providers, the label of the password link,
 * its secure address, whether Forgot Your Password? is offered and whether it needs a restart. `info` is undefined until
 * it answers; `failed` is true when it can't be asked or hasn't answered within `SERVER_INFO_WAIT_MS`, and the page then
 * draws the form without providers, with the band that says Healdan isn't answering.
 */
export function useServerInfo(): { info: ServerInfo | undefined; failed: boolean } {
  const [state, setState] = useState<{ info: ServerInfo | undefined; failed: boolean }>({ info: undefined, failed: false })
  useEffect(() => {
    const leaving = new AbortController()
    createApi()
      .get<ServerInfo>('/v1/server', undefined, { signal: AbortSignal.any([leaving.signal, AbortSignal.timeout(SERVER_INFO_WAIT_MS)]) })
      .then(
        (info) => setState({ info, failed: false }),
        () => {
          if (!leaving.signal.aborted) setState({ info: undefined, failed: true })
        },
      )
    return () => leaving.abort()
  }, [])
  return state
}
