// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { Api } from '../client'
import { ApiError } from '../problems'

// The fake API every app's tests answer from. Each app keeps its own fixtures and default routes, and builds its
// `fakeApi` from `fakeApiOf`; nothing here ships, as the package's index doesn't export it.

/** A problem the server answers, as the client throws it */
export function problem(status: number, code: string, detail = 'A server sentence that must not be shown raw.'): ApiError {
  return new ApiError(status, code, detail, { status, code, detail })
}

export interface Call {
  method: string
  path: string
  query?: Record<string, unknown>
  /** The signal a get was given: a request nobody waits for any more has it aborted */
  signal?: AbortSignal
  /** What a POST, PATCH or PUT sent */
  body?: unknown
}

export type Handler = (request: { params: string[]; query?: Record<string, unknown>; body?: unknown; signal?: AbortSignal }) => unknown

/** Routes read `METHOD /path`, where `*` matches one segment; a value is the answer, or a Handler that gives it */
export type Routes = Record<string, unknown | Handler>

export interface FakeApi extends Api {
  calls: Call[]
  /** The calls made to a path, as `METHOD /path` matches. */
  callsTo(pattern: string): Call[]
}

function matcher(pattern: string): RegExp {
  const escaped = pattern.replace(/[.+?^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '([^/]+)')
  return new RegExp(`^${escaped}$`)
}

/**
 * An Api that answers from `routes`; a value that is an Error is thrown, and a path no route has is a 404. A 401 calls
 * onSignedOut first, as createApi's does.
 */
export function fakeApiOf(routes: Routes, onSignedOut?: () => void): FakeApi {
  const calls: Call[] = []

  async function answer<T>(method: string, path: string, query?: Record<string, unknown>, body?: unknown, signal?: AbortSignal): Promise<T> {
    calls.push({ method, path, query, signal, ...(body === undefined ? {} : { body }) })
    // The newest override wins, so a test's route comes before a default one it also matches.
    for (const key of Object.keys(routes).reverse()) {
      const match = matcher(key).exec(`${method} ${path}`)
      if (!match) continue
      const value = routes[key]
      const result = typeof value === 'function' ? (value as Handler)({ params: match.slice(1), query, body, signal }) : value
      if (result instanceof ApiError && result.status === 401) onSignedOut?.()
      if (result instanceof Error) throw result
      return result as T
    }
    throw problem(404, 'not-found')
  }

  return {
    calls,
    callsTo: (pattern) => calls.filter((c) => matcher(pattern).test(`${c.method} ${c.path}`)),
    get: (path, query, options) => answer('GET', path, query, undefined, options?.signal),
    // A route for a binary answer gives a Response (or throws, as a failed request does)
    getResponse: (path, query, options) => answer<Response>('GET', path, query, undefined, options?.signal),
    send: (method, path, body, query) => answer(method, path, query, body),
    url: (path, query) => {
      const params = new URLSearchParams()
      // A repeated parameter, such as a ZIP's `doc`, once for each value, as the real client writes it
      for (const [name, value] of Object.entries(query ?? {})) for (const one of value === undefined ? [] : Array.isArray(value) ? value : [value]) params.append(name, String(one))
      const text = params.toString()
      return `/api${path}${text ? `?${text}` : ''}`
    },
  }
}
