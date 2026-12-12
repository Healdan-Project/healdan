// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useState } from 'react'
import { createApi, type components } from '@healdan/api'
// How long the page waits for the server's word before it draws the form without it: as long as the apps wait
import { SERVER_INFO_WAIT_MS } from '@healdan/shell'

export type ServerInfo = components['schemas']['ServerInfo']

/**
 * What the server says of itself (`GET /v1/server`, a public route): its providers, the label of the password link,
 * its secure address, whether Forgot Your Password? is offered and whether it needs a restart. `info` is undefined until
 * it answers; `failed` is true when it can't be asked or hasn't answered within `SERVER_INFO_WAIT_MS`, and the page then
 * draws the form without providers, with the band that says Healdan isn't answering.
 */
export function useServerInfo(): { info: ServerInfo | undefined; failed: boolean } {
  const [state, setState] = useState<{ info: ServerInfo | undefined; failed: boolean }>({ info: undefined, failed: false })
  useEffect(() => {
    // One controller for the request, aborted by the page leaving or by the wait running out. The newer signal
    // helpers need Chrome 116, Firefox 124 or Safari 17.4, and this page is the way into Healdan on any browser
    const request = new AbortController()
    let leaving = false
    const timer = setTimeout(() => {
      setState({ info: undefined, failed: true })
      request.abort()
    }, SERVER_INFO_WAIT_MS)
    createApi()
      .get<ServerInfo>('/v1/server', undefined, { signal: request.signal })
      .then(
        (info) => {
          clearTimeout(timer)
          if (!leaving) setState({ info, failed: false })
        },
        () => {
          clearTimeout(timer)
          if (!leaving) setState({ info: undefined, failed: true })
        },
      )
    return () => {
      leaving = true
      clearTimeout(timer)
      request.abort()
    }
  }, [])
  return state
}
