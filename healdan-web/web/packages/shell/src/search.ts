// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

// How both apps' routers read and write an address's parameters (their parseSearch and stringifySearch). Addresses carry
// plain strings (?sel=10388, not ?sel="10388"), which TanStack Router's default JSON-aware search handling would quote.
// The names in `repeated` can repeat (?type=pdf&type=word), so those come as lists, as do the keys `repeatedPattern`
// matches, for names only the address knows (?p.supplier=A&p.supplier=B); anything else repeated keeps its last value.
// What no route reads is left alone here, and each route's validateSearch takes only what it knows.

export function parseSearch(search: string, repeated: readonly string[] = [], repeatedPattern?: RegExp): Record<string, string | string[]> {
  const params = new URLSearchParams(search)
  const parsed: Record<string, string | string[]> = Object.fromEntries(params)
  for (const name of Object.keys(parsed)) if (repeated.includes(name) || repeatedPattern?.test(name)) parsed[name] = params.getAll(name)
  return parsed
}

export function stringifySearch(search: Record<string, unknown>): string {
  const params = new URLSearchParams()
  for (const [name, value] of Object.entries(search)) {
    for (const one of Array.isArray(value) ? value : [value]) {
      if (one !== undefined && one !== null && one !== '') params.append(name, String(one))
    }
  }
  const text = params.toString()
  return text ? `?${text}` : ''
}

// `#10388`, `#10388.2`, `#10388v2`, `#10388.2.1`, a capital V as well, and the doc ID as titles show it, `#10388 v2.1`: what the server's lookup
// resolves, with the spacing a copied doc ID has. The address takes no spaces, so the reference is made without them.
const docReference = /^#\s*(\d+)(?:\s*[vV]\s*(\d+(?:\.\d+)?)|((?:\.\d+){1,2}))?$/

/** The address's reference for a typed `#`, or undefined when it isn't a doc #. */
export function docReferenceOf(text: string): string | undefined {
  const parts = docReference.exec(text)
  if (!parts) return undefined
  return parts[1] + (parts[2] ? `v${parts[2]}` : (parts[3] ?? ''))
}
