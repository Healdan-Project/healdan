// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { vi } from 'vitest'

export type ServerInfo = components['schemas']['ServerInfo']

/** What GET /v1/server answers for a plain install: no provider, Forgot Your Password? offered, nothing to restart */
export function serverInfo(over: Partial<ServerInfo> = {}): ServerInfo {
  return {
    product: 'Healdan',
    version: '9.3.2',
    apiVersion: 'v1',
    labels: { matter: 'Matter', matters: 'Matters' },
    signIn: ['password'],
    providers: [],
    passwordLabel: 'Sign In with a Password',
    secureAddress: 'https://healdan.example',
    forgotPassword: true,
    restartNeeded: false,
    ...over,
  }
}

/** A problem+json answer, as the API gives a refusal */
export function problem(status: number, code: string, detail: string): Response {
  return new Response(JSON.stringify({ type: 'about:blank', title: code, status, code, detail }), {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  })
}

export function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

export interface FakeServerOptions {
  /** GET /v1/server: the answer, or a function that makes it; a rejected one is a server that can't be reached, one that never settles a server that doesn't answer */
  info?: ServerInfo | (() => Promise<Response>)
  /** POST /v1/session, given the body it was sent */
  session?: (body: { username: string; password: string }) => Response | Promise<Response>
  /** POST /v1/session/password, given the body it was sent */
  password?: (body: { username: string; currentPassword: string; newPassword: string }) => Response | Promise<Response>
  /** POST /v1/password-reset (Forgot Your Password?), given the body; the real one answers 202 whatever the username */
  reset?: (body: { username: string }) => Response | Promise<Response>
  /** POST /v1/password-reset/check, given the body: who the link is for */
  check?: (body: { token: string }) => Response | Promise<Response>
  /** POST /v1/password-reset/complete, given the body: the new password, signed in */
  complete?: (body: { token: string; newPassword: string }) => Response | Promise<Response>
}

export interface SentRequest {
  method: string
  path: string
  headers: Headers
  body: unknown
}

/** A stand-in for the server's routes the page uses; `sent` holds each request it got, in order */
export function fakeServer({
  info = serverInfo(),
  session = () => json({ landing: '/app/' }),
  password = () => json({ landing: '/app/' }),
  reset = () => new Response(null, { status: 202 }),
  check = () => json({ username: 'pnair' }),
  complete = () => json({ landing: '/app/' }),
}: FakeServerOptions = {}) {
  const sent: SentRequest[] = []
  function answer(method: string, path: string, body: unknown): Response | Promise<Response> {
    if (method === 'GET' && path === '/v1/server') return typeof info === 'function' ? info() : json(info)
    if (method === 'POST' && path === '/v1/session') return session(body as { username: string; password: string })
    if (method === 'POST' && path === '/v1/session/password') return password(body as { username: string; currentPassword: string; newPassword: string })
    if (method === 'POST' && path === '/v1/password-reset') return reset(body as { username: string })
    if (method === 'POST' && path === '/v1/password-reset/check') return check(body as { token: string })
    if (method === 'POST' && path === '/v1/password-reset/complete') return complete(body as { token: string; newPassword: string })
    return problem(404, 'not-found', 'No such route')
  }
  vi.spyOn(globalThis, 'fetch').mockImplementation((input, init) => {
    const path = String(input).replace(/^\/api/, '')
    const method = init?.method ?? 'GET'
    const body = typeof init?.body === 'string' ? (JSON.parse(init.body) as unknown) : undefined
    sent.push({ method, path, headers: new Headers(init?.headers), body })
    // As a browser's fetch: a request whose signal aborts fails with the signal's reason, answered or not
    const signal = init?.signal
    return new Promise<Response>((resolve, reject) => {
      if (signal?.aborted) return reject(signal.reason)
      signal?.addEventListener('abort', () => reject(signal.reason), { once: true })
      Promise.resolve()
        .then(() => answer(method, path, body))
        .then(resolve, reject)
    })
  })
  return { sent, posts: () => sent.filter((request) => request.method === 'POST') }
}
