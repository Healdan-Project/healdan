// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { filterKind, isFilterDay, isFilterNumber, isReversedNumbers, LONGEST_TEXT, MOST_PROPERTIES, type PropertyColumn, type PropertyFilterValue } from '@healdan/shell'

// The filters by custom property of a folder and of a search (property filters spec §5 and §6.2, search's §6). The address holds the API's own parameters,
// by column id: ?p.supplier=A&p.supplier=B&p.amount.min=500. What an address holds is read by its form alone, as only the
// server's answer says which properties are offered and of what kind; `offeredFilters` then keeps what the API takes.

const propertyKey = /^(p\.[a-z0-9]+)(?:\.(none|min|max|from|to))?$/

// Trimmed, as the API trims them. Out go repeats, blanks (the server's blanks include some control characters) and the
// text Healdan can't keep (NUL and half an emoji), all of which it refuses.
function wordsOf(value: unknown): string[] {
  const all = (Array.isArray(value) ? value : [value]).filter((one): one is string => typeof one === 'string').map((one) => one.trim())
  return [...new Set(all.filter((one) => one.replace(/\p{Cc}/gu, '').trim() !== '' && !/\0|\p{Cs}/u.test(one)))]
}

/** The property filters an address holds, of every key of the right form, whether or not the folder offers it. */
export function readPropertyFilters(search: Record<string, unknown>): Record<string, PropertyFilterValue> {
  const filters: Record<string, PropertyFilterValue> = {}
  for (const [key, value] of Object.entries(search)) {
    const [, id, suffix] = propertyKey.exec(key) ?? []
    const words = wordsOf(value)
    const first = words[0]
    if (id === undefined || first === undefined) continue
    let part: PropertyFilterValue
    if (suffix === undefined) part = { values: words }
    else if (suffix === 'none') {
      if (first !== 'true') continue
      part = { none: true }
    } else part = { [suffix]: first }
    filters[id] = { ...filters[id], ...part }
  }
  return filters
}

const goodNumber = (value: string | undefined) => (value !== undefined && isFilterNumber(value) ? value : undefined)
const goodDay = (value: string | undefined) => (value !== undefined && isFilterDay(value) ? value : undefined)

/** What of a filter a property of this kind takes and the API accepts; undefined when nothing is left */
function accepted(raw: PropertyFilterValue, column: PropertyColumn): PropertyFilterValue | undefined {
  const kept: PropertyFilterValue = {}
  switch (filterKind(column)) {
    case 'ticks': {
      const values = wordsOf(raw.values).filter((value) => column.type !== 'boolean' || value === 'yes' || value === 'no')
      if (values.length > 0) kept.values = values
      if (raw.none) kept.none = true
      break
    }
    case 'text': {
      // An address doesn't say it's a text, so it was read as values; the API takes one alone
      const text = wordsOf(raw.text ?? raw.values)[0]
      if (text !== undefined && [...text].length <= LONGEST_TEXT) kept.text = text
      break
    }
    case 'number': {
      const min = goodNumber(raw.min?.trim())
      const max = goodNumber(raw.max?.trim())
      if (min !== undefined) kept.min = min
      if (max !== undefined && !isReversedNumbers(min, max)) kept.max = max
      break
    }
    case 'date': {
      const from = goodDay(raw.from)
      const to = goodDay(raw.to)
      if (from !== undefined) kept.from = from
      if (to !== undefined && !(from !== undefined && from > to)) kept.to = to
      break
    }
  }
  return Object.keys(kept).length > 0 ? kept : undefined
}

/**
 * The filters that can be sent: of the properties the folder offers alone, in the forms each one's kind takes, with the
 * values the API accepts, and the first ten. A range that ends before it starts keeps its start, as Edit Date's does.
 */
export function offeredFilters(raw: Record<string, PropertyFilterValue>, columns: PropertyColumn[]): Record<string, PropertyFilterValue> {
  const offered = new Map(columns.map((column) => [column.id, column]))
  const filters: Record<string, PropertyFilterValue> = {}
  for (const [id, value] of Object.entries(raw)) {
    if (Object.keys(filters).length === MOST_PROPERTIES) break
    const column = offered.get(id)
    const kept = column && accepted(value, column)
    if (kept) filters[id] = kept
  }
  return filters
}

/** The filters as the API's parameters, which are the address's too. */
export function propertyParams(filters: Record<string, PropertyFilterValue>): Record<string, string | string[]> {
  const params: Record<string, string | string[]> = {}
  for (const [id, { values, none, text, min, max, from, to }] of Object.entries(filters)) {
    if (values?.length) params[id] = values
    else if (text) params[id] = text
    if (none) params[`${id}.none`] = 'true'
    for (const [suffix, value] of Object.entries({ min, max, from, to })) if (value) params[`${id}.${suffix}`] = value
  }
  return params
}

/** What to write over an address's `p.` keys so that it holds these filters and no others: a key to drop is undefined. */
export function replaceProperties(search: Record<string, unknown>, filters: Record<string, PropertyFilterValue>): Record<`p.${string}`, string | string[] | undefined> {
  const dropped = Object.fromEntries(Object.keys(search).filter((key) => key.startsWith('p.')).map((key) => [key, undefined]))
  return { ...dropped, ...propertyParams(filters) }
}

/** The address's `p.` keys, for what the folder's route validates: those of the right form are kept, the rest dropped. */
export function propertySearch(search: Record<string, unknown>): Record<`p.${string}`, string | string[] | undefined> {
  return replaceProperties(search, readPropertyFilters(search))
}
