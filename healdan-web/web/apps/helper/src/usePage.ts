// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useCallback, useEffect, useRef, useState, type RefObject } from 'react'
import { connectBridge, type Bridge, type PageMessage, type RequestReader } from './bridge'
import { sessionEnder } from './session'

/** A page's one answer to the helper, which ends its session too */
export type Answer = (message: PageMessage) => void

/** The bridges pages connected themselves, by their request's reader: one per page load, whatever draws the page again */
const ownBridges = new WeakMap<RequestReader<unknown>, Bridge<unknown>>()

/** The page's own bridge to the helper, when main gave it none: connected once per page load, at its first draw */
function ownBridge<R>(reader: RequestReader<R>): Bridge<R> {
  let bridge = ownBridges.get(reader) as Bridge<R> | undefined
  if (!bridge) {
    bridge = connectBridge(reader)
    ownBridges.set(reader, bridge)
  }
  return bridge
}

/**
 * What every page does with its bridge (the helper pages' spec, section 8): it waits for the helper's request, answers
 * once and then ends its session, as the helper goes on with its own token. The bridge is the one main connected
 * (`given`), else the page's own, which reads the request with `reader`. Esc is Cancel from the first draw, while the
 * page waits for the request too, unless something inside took it first: New Folder's bar, the search box, or a list or
 * menu that Esc closes (React Aria's stop it), and while the page `holds` it: the Properties page's save on its way,
 * which answers `saved` once it's done. The window closing ends the session. `settled`, when it gives a promise, is a change
 * still on its way that the answer would cut off (the Save page's My Matters "+"): the answer waits for it.
 */
export function usePage<R>(
  reader: RequestReader<R>,
  given: Bridge<R> | undefined,
  holds?: RefObject<boolean>,
  settled?: () => Promise<void> | null,
): { request: R | undefined; answer: Answer } {
  const [helper] = useState(() => given ?? ownBridge(reader))
  const [request, setRequest] = useState<R>()
  const [endSession] = useState(sessionEnder)
  useEffect(() => {
    let live = true
    void helper.request.then((answer) => {
      if (live) setRequest(answer)
    })
    return () => {
      live = false
    }
  }, [helper])

  // The page's answer, then the end of its session: the helper goes on with its own token
  const answer = useCallback(
    (message: PageMessage) => {
      const send = () => {
        helper.send(message)
        endSession()
      }
      const waiting = settled?.()
      if (waiting) void waiting.then(send)
      else send()
    },
    [helper, endSession, settled],
  )

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !event.defaultPrevented && !event.isComposing && holds?.current !== true) answer({ type: 'cancel' })
    }
    document.addEventListener('keydown', onKeyDown)
    return () => document.removeEventListener('keydown', onKeyDown)
  }, [answer, holds])

  // React's development mode draws the page twice at first, taking the first away and drawing it again in the same
  // step, so only a removal that no draw follows before the next microtask ends the session
  const drawn = useRef(0)
  useEffect(() => {
    drawn.current += 1
    window.addEventListener('pagehide', endSession)
    return () => {
      window.removeEventListener('pagehide', endSession)
      drawn.current -= 1
      queueMicrotask(() => {
        if (drawn.current === 0) endSession()
      })
    }
  }, [endSession])

  return { request, answer }
}
