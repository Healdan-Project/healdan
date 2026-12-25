// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'

// What a filter by a custom property and a condition of a search folder's rule both hold, by the property's kind, and what
// of it the API takes (property filters spec §5; search folder conditions spec §4.2).

/** A custom property a list or a rule offers, as the API describes it */
export type PropertyColumn = components['schemas']['PropertyColumn']

/** What one property is filtered by; which members it has depends on the property's kind. One with none asks for nothing. */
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

/** The API refuses an eleventh property in one request, and in one rule */
export const MOST_PROPERTIES = 10
/** A text to find, in characters */
export const LONGEST_TEXT = 200
const LONGEST_NUMBER = 30

const day = /^\d{4}-\d{2}-\d{2}$/
const number = /^-?(?:\d+(?:\.\d*)?|\.\d+)$/

/** Whether it is a day that exists, as 2026-11-02 */
export function isDay(value: unknown): value is string {
  if (typeof value !== 'string' || !day.test(value)) return false
  const made = new Date(`${value}T00:00:00Z`)
  return !Number.isNaN(made.getTime()) && made.toISOString().startsWith(value)
}

/** Whether it is a day the API takes for a date property: one of the years 0001 to 9999 */
export const isFilterDay = (value: string): boolean => isDay(value) && !value.startsWith('0000')

/** How a property filters: with ticks (a List, a Person, Yes or No), a typed text, or a range */
export function filterKind({ type, list }: Pick<PropertyColumn, 'type' | 'list'>): PropertyKindOfFilter {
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

/** Whether it is a decimal number the API takes, once trimmed */
export function isFilterNumber(value: string): boolean {
  const typed = value.trim()
  return typed.length <= LONGEST_NUMBER && number.test(typed)
}

/** A good number as a whole one, so that two compare exactly: 30 digits are more than a double holds */
function scaled(value: string): bigint {
  const [whole = '', part = ''] = value.trim().replace('-', '').split('.')
  const digits = BigInt(whole + part.padEnd(LONGEST_NUMBER, '0'))
  return value.trim().startsWith('-') ? -digits : digits
}

/**
 * Whether At Most is below At Least, which the API refuses; compared exactly. Either not being a number it takes is no
 * reversed range.
 */
export function isReversedNumbers(min: string | undefined, max: string | undefined): boolean {
  return min !== undefined && max !== undefined && isFilterNumber(min) && isFilterNumber(max) && scaled(min) > scaled(max)
}

/** A number typed as Healdan shows it, 2,000, without its commas, which the API doesn't take; anything else as it is */
export const ungrouped = (typed: string): string => (/^\s*-?\d{1,3}(?:,\d{3})+(?:\.\d*)?\s*$/.test(typed) ? typed.replaceAll(',', '') : typed)

export interface NumberProblems {
  min?: 'invalid'
  max?: 'invalid' | 'reversed'
}

/** What is wrong with a least and a most as typed, commas allowed; a blank end is none, and no problem */
export function numberProblems(min = '', max = ''): NumberProblems {
  const [low, high] = [ungrouped(min), ungrouped(max)]
  const wrong = (typed: string) => typed.trim() !== '' && !isFilterNumber(typed)
  return {
    min: wrong(low) ? 'invalid' : undefined,
    max: wrong(high) ? 'invalid' : isReversedNumbers(low, high) ? 'reversed' : undefined,
  }
}
