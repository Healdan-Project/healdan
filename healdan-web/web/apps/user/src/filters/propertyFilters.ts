// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'

// The filters by custom property of a folder and of a search (property filters spec §5 and §6.2, search's §6). The address holds the API's own parameters,
// by column id: ?p.supplier=A&p.supplier=B&p.amount.min=500. What an address holds is read by its form alone, as only the
// server's answer says which properties are offered and of what kind; `offeredFilters` then keeps what the API takes.

/** A custom property the folder or the search offers, as the API describes it */
export type PropertyColumn = components['schemas']['PropertyColumn']

/** One property's filter; which members it has depends on the property's kind. One with none is no filter. */
export type PropertyFilterValue = {
  /** Ticked options' words, usernames, or `yes` and `no` */
  values?: string[]
  /** None is ticked: documents with no value */
  none?: boolean
  text?: string
  /** Decimal numbers, as typed */
  min?: string
  max?: string
  /** Days, as 2026-03-01 */
  from?: string
  to?: string
}

export type PropertyKindOfFilter = 'ticks' | 'text' | 'number' | 'date'

/** The API refuses an eleventh property in one request */
export const MOST_PROPERTIES = 10
/** A text's filter, in characters */
export const LONGEST_TEXT = 200
const LONGEST_NUMBER = 30

const propertyKey = /^(p\.[a-z0-9]+)(?:\.(none|min|max|from|to))?$/
const day = /^\d{4}-\d{2}-\d{2}$/
const number = /^-?(?:\d+(?:\.\d*)?|\.\d+)$/

/** Whether it is a day that exists, as 2026-11-02 */
export function isDay(value: unknown): value is string {
  if (typeof value !== 'string' || !day.test(value)) return false
  const made = new Date(`${value}T00:00:00Z`)
  return !Number.isNaN(made.getTime()) && made.toISOString().startsWith(value)
}

/** How a property filters: with ticks (a List, a Person, Yes or No), a typed text, or a range */
export function filterKind({ type, list }: PropertyColumn): PropertyKindOfFilter {
  switch (type) {
    case 'user':
    case 'boolean':
      return 'ticks'
    case 'integer':
    case 'decimal':
      return 'number'
    case 'date':
      return 'date'
    case 'string':
      return list ? 'ticks' : 'text'
  }
}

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

const goodNumber = (value: string | undefined) => (value !== undefined && value.length <= LONGEST_NUMBER && number.test(value) ? value : undefined)
// The API takes the years 0001 to 9999
const goodDay = (value: string | undefined) => (isDay(value) && !value.startsWith('0000') ? value : undefined)

/** Whether it is a decimal number the API takes */
export const isFilterNumber = (value: string): boolean => goodNumber(value.trim()) !== undefined

/** A good number as a whole one, so that two compare exactly: 30 digits are more than a double holds */
function scaled(value: string): bigint {
  const [whole = '', part = ''] = value.replace('-', '').split('.')
  const digits = BigInt(whole + part.padEnd(LONGEST_NUMBER, '0'))
  return value.startsWith('-') ? -digits : digits
}

/**
 * Whether At Most is below At Least, which the API refuses; compared exactly. Either not being a number it takes is no
 * reversed range.
 */
export function isReversedNumbers(min: string | undefined, max: string | undefined): boolean {
  const [low, high] = [goodNumber(min?.trim()), goodNumber(max?.trim())]
  return low !== undefined && high !== undefined && scaled(low) > scaled(high)
}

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
