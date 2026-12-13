// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'

type PropertyValue = components['schemas']['PropertyValue']

export interface SaveRequest {
  app: string
  name: string
  formats: string[]
  defaultFormat: string | null
  docNumber: number | null
}

export type PageMessage =
  | { type: 'ready'; version: 1 }
  | { type: 'save'; folderId: number; name: string; format: string; properties: Record<string, PropertyValue> }
  | { type: 'local' }
  | { type: 'cancel' }

export interface Bridge {
  request: Promise<SaveRequest>
  send(message: PageMessage): void
}

declare global {
  interface Window {
    /** Injected by the helper's web view; absent in a plain browser */
    invokeCSharpAction?: (text: string) => void
    /** The page's end of the bridge: the helper calls `receive`; in a plain browser, `sent` keeps what the page sent */
    healdanHelper?: { receive(json: string): void; sent?: PageMessage[] }
  }
}

/** The request the helper sends, or null for anything else */
function asRequest(text: string): SaveRequest | null {
  let value: unknown
  try {
    value = JSON.parse(text)
  } catch {
    return null
  }
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return null
  const v = value as Record<string, unknown>
  if (v.type !== 'request' || typeof v.app !== 'string' || typeof v.name !== 'string') return null
  if (!Array.isArray(v.formats) || !v.formats.every((f) => typeof f === 'string')) return null
  // A null the helper's JSON leaves out (its options skip nulls) is the same as one it writes
  const defaultFormat = v.defaultFormat ?? null
  const docNumber = v.docNumber ?? null
  if (defaultFormat !== null && typeof defaultFormat !== 'string') return null
  if (docNumber !== null && !Number.isInteger(docNumber)) return null
  return { app: v.app, name: v.name, formats: v.formats as string[], defaultFormat: defaultFormat as string | null, docNumber: docNumber as number | null }
}

function requestFromAddress(search: string): SaveRequest {
  const q = new URLSearchParams(search)
  const number = q.get('docNumber')
  const docNumber = number !== null && /^-?\d+$/.test(number.trim()) ? Number(number) : null
  return {
    app: q.get('app') || 'LibreOffice',
    name: q.get('name') ?? '',
    formats: (q.get('formats') ?? '').split(',').filter((f) => f !== ''),
    defaultFormat: q.get('defaultFormat'),
    docNumber,
  }
}

/** Connects the page to the helper, once per page load. The first of save, local and cancel is the page's answer; after it, send does nothing. */
export function connectBridge(win: Window = window): Bridge {
  let answered = false
  const outcome = (m: PageMessage) => m.type !== 'ready'
  const guard = (deliver: (m: PageMessage) => void) => (m: PageMessage) => {
    if (answered) return
    // Answered only once the answer is delivered: one that throws can be sent again
    deliver(m)
    if (outcome(m)) answered = true
  }

  const invoke = win.invokeCSharpAction
  if (typeof invoke === 'function') {
    let resolve!: (r: SaveRequest) => void
    const request = new Promise<SaveRequest>((r) => { resolve = r })
    let got = false
    win.healdanHelper = {
      receive(json: string) {
        if (got) return
        const r = asRequest(json)
        if (r) {
          got = true
          resolve(r)
        }
      },
    }
    const send = guard((m) => invoke.call(win, JSON.stringify(m)))
    send({ type: 'ready', version: 1 })
    return { request, send }
  }

  const sent: PageMessage[] = []
  win.healdanHelper = { receive: () => {}, sent }
  return { request: Promise.resolve(requestFromAddress(win.location.search)), send: guard((m) => { sent.push(m) }) }
}
