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
  | { type: 'open'; docNumber: number; version: string | null; readOnly: boolean }
  | { type: 'saved' }
  | { type: 'local' }
  | { type: 'cancel' }

export interface Bridge<R> {
  request: Promise<R>
  send(message: PageMessage): void
}

/** What one page reads of the helper's "request" message, and where a plain browser gets the same from */
export interface RequestReader<R> {
  /** The request's fields checked, or null for anything else */
  read(value: Record<string, unknown>): R | null
  /** The plain-browser test path: the request from the address's query */
  fromAddress(query: URLSearchParams): R
}

export type PageName = 'save' | 'open' | 'properties'

const PAGES: Record<string, PageName> = { '/helper/save': 'save', '/helper/open': 'open', '/helper/properties': 'properties' }

/** The page an address is, a trailing slash too, or null for any other */
export function pageOf(path: string): PageName | null {
  return PAGES[path.replace(/\/$/, '')] ?? null
}

export interface OpenRequest {
  fromApp: boolean
  /** Extensions with their dot, lower case */
  editable: string[]
}

export interface PropertiesRequest {
  docNumber: number
}

declare global {
  interface Window {
    /** Injected by the helper's web view; absent in a plain browser */
    invokeCSharpAction?: (text: string) => void
    /** The page's end of the bridge: the helper calls `receive`; in a plain browser, `sent` keeps what the page sent */
    healdanHelper?: { receive(json: string): void; sent?: PageMessage[] }
  }
}

const isStrings = (v: unknown): v is string[] => Array.isArray(v) && v.every((f) => typeof f === 'string')

/** The Save page's request */
export const saveRequest: RequestReader<SaveRequest> = {
  read(v) {
    if (typeof v.app !== 'string' || typeof v.name !== 'string' || !isStrings(v.formats)) return null
    // A null the helper's JSON leaves out (its options skip nulls) is the same as one it writes
    const defaultFormat = v.defaultFormat ?? null
    const docNumber = v.docNumber ?? null
    if (defaultFormat !== null && typeof defaultFormat !== 'string') return null
    if (docNumber !== null && !Number.isInteger(docNumber)) return null
    return { app: v.app, name: v.name, formats: v.formats, defaultFormat: defaultFormat as string | null, docNumber: docNumber as number | null }
  },
  fromAddress(q) {
    const number = q.get('docNumber')
    const docNumber = number !== null && /^-?\d+$/.test(number.trim()) ? Number(number) : null
    return {
      app: q.get('app') || 'LibreOffice',
      name: q.get('name') ?? '',
      formats: (q.get('formats') ?? '').split(',').filter((f) => f !== ''),
      defaultFormat: q.get('defaultFormat'),
      docNumber,
    }
  },
}

/** The Open page's request */
export const openRequest: RequestReader<OpenRequest> = {
  read(v) {
    // An editable the helper's JSON leaves out as null (its options skip nulls) is nothing to edit. fromApp, a boolean it
    // always writes, is what tells this request from another page's.
    const editable = v.editable ?? []
    if (typeof v.fromApp !== 'boolean' || !isStrings(editable)) return null
    return { fromApp: v.fromApp, editable: editable.map((e) => e.toLowerCase()) }
  },
  fromAddress(q) {
    return { fromApp: q.get('fromApp') === '1', editable: (q.get('editable') ?? '').split(',').filter((e) => e !== '').map((e) => e.toLowerCase()) }
  },
}

/** The Properties page's request */
export const propertiesRequest: RequestReader<PropertiesRequest> = {
  read(v) {
    // A doc # left out, 0 or below is no document: 0, which the page says isn't found, as the plain-browser path does
    const n = v.docNumber ?? 0
    return typeof n === 'number' && Number.isInteger(n) ? { docNumber: n > 0 ? n : 0 } : null
  },
  fromAddress(q) {
    const number = q.get('docNumber')?.trim() ?? ''
    // 0 is no document: the page then says so, as it does for any request the helper never sent
    return { docNumber: /^\d+$/.test(number) ? Number(number) : 0 }
  },
}

/** The request the helper sends, read by the page's reader, or null for anything else */
function asRequest<R>(reader: RequestReader<R>, text: string): R | null {
  let value: unknown
  try {
    value = JSON.parse(text)
  } catch {
    return null
  }
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return null
  const v = value as Record<string, unknown>
  return v.type === 'request' ? reader.read(v) : null
}

/** Connects the page to the helper, once per page load. The first of its answers (anything but ready) is the page's answer; after it, send does nothing. */
export function connectBridge<R>(reader: RequestReader<R>, win: Window = window): Bridge<R> {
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
    let resolve!: (r: R) => void
    const request = new Promise<R>((r) => { resolve = r })
    let got = false
    win.healdanHelper = {
      receive(json: string) {
        if (got) return
        const r = asRequest(reader, json)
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
  return { request: Promise.resolve(reader.fromAddress(new URLSearchParams(win.location.search))), send: guard((m) => { sent.push(m) }) }
}
