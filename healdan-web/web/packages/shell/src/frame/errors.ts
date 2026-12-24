// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { ApiError } from '@healdan/api'
import { strings, t, type StringKey } from '@healdan/ui'

// A message from the shared catalogue, or undefined when it has none. hasOwn: a code like "toString" must not find
// something on the object's prototype.
function shared(key: string): string | undefined {
  return Object.hasOwn(strings, key) ? t(key as StringKey) : undefined
}

/**
 * What to tell the person: a sentence from the catalogue, whatever went wrong. The server's own text is never shown. An
 * app with problems of its own passes its catalogue, which is asked first, the shared one answering what it lacks.
 */
export function messageFor(error: unknown, catalogue?: (key: string) => string | undefined): string {
  if (error instanceof ApiError) {
    const key = `problems.${error.code}`
    const message = catalogue?.(key) ?? shared(key)
    if (message !== undefined) return message
  }
  return catalogue?.('problems.unknown') ?? t('problems.unknown')
}

export function isStorageUnreachable(error: unknown): boolean {
  return error instanceof ApiError && error.status === 503 && error.code === 'storage-unreachable'
}

/** The statuses a gateway answers with when it can't reach the server or gives up waiting for it */
const GATEWAY = new Set([502, 503, 504])

/**
 * Whether a request got no answer from the server: the network failed (fetch's TypeError), or a gateway between answered
 * 502, 503 or 504 with a page of its own, which the client reads as `server-error`, never one of the API's own codes. The
 * server may have done what was asked, or still be doing it.
 */
export function isLostRequest(error: unknown): boolean {
  if (error instanceof TypeError) return true
  return error instanceof ApiError && GATEWAY.has(error.status) && error.code === 'server-error'
}

/**
 * The fields a `422 validation` names, each with its message from the catalogue, never the server's own text, by the
 * property's name. A field named twice keeps its first message. Empty for any other error. (The Admin app's Settings
 * pages, Raise… and a search folder's conditions alone show each field's `detail` instead, a rule's sentence: its
 * `settings/checks.ts`' `fieldSentences`.)
 */
export function fieldErrors(error: unknown): Map<string, string> {
  const messages = new Map<string, string>()
  if (!(error instanceof ApiError) || error.code !== 'validation') return messages
  const fields = (error.body as { fields?: unknown } | null)?.fields
  if (!Array.isArray(fields)) return messages
  for (const item of fields as { field?: unknown; code?: unknown }[]) {
    if (typeof item?.field !== 'string' || messages.has(item.field)) continue
    const key = `fields.${String(item.code)}`
    messages.set(item.field, Object.hasOwn(strings, key) ? t(key as StringKey) : t('problems.validation'))
  }
  return messages
}
