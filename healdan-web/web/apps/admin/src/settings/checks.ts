// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { ApiError } from '@healdan/api'
import { fieldErrors } from '@healdan/shell'
import { formatCount } from '@healdan/ui'
import { t } from '../strings'

/** A number as a person types one: digits, with at most one decimal point, and nothing else */
const TYPED_NUMBER = /^(\d+(\.\d*)?|\.\d+)$/

/**
 * A number as typed in a Settings page or Raise…: NaN for nothing, or for what isn't digits with at most one decimal
 * point, so a sign, an exponent, hex and a thousands comma, which `Number` would read, are no number here
 */
export function typedNumber(text: string): number {
  const trimmed = text.trim()
  return TYPED_NUMBER.test(trimmed) ? Number(trimmed) : NaN
}

/** The most a whole number the server reads as an `int` holds; a page's number above it is a `400` with no field named */
export const INT_MAX = 2_147_483_647

/**
 * What's wrong with a number a save takes only whole, from `min` and up to `max` where there's one, in the page's words,
 * or undefined: nothing typed, or more or less than the range, says the range; a fraction says it must be whole. With no
 * `max`, a number is still at most `ceiling` (the server's `int`, unless the field is another), said as the range only
 * once it's above it.
 */
export function wholeProblem(value: number, min: number, max?: number, ceiling = INT_MAX): string | undefined {
  const atMost = max ?? ceiling
  const range = t('admin.settings.between', { min: formatCount(min), max: formatCount(atMost) })
  if (!Number.isFinite(value)) return max === undefined ? t('admin.settings.atLeast', { min: formatCount(min) }) : range
  if (!Number.isInteger(value)) return t('admin.settings.wholeNumber')
  if (value > atMost) return range
  return value < min ? (max === undefined ? t('admin.settings.atLeast', { min: formatCount(min) }) : range) : undefined
}

/** What's wrong with text a save takes trimmed, needed unless `optional`, and at most `max` characters long, or undefined */
export function textProblem(value: string, max: number, optional = false): string | undefined {
  const trimmed = value.trim()
  if (trimmed === '') return optional ? undefined : t('admin.settings.required')
  // In UTF-16 units, as the server's String.length() counts
  return trimmed.length > max ? t('admin.settings.tooLong', { max: formatCount(max) }) : undefined
}

/**
 * What a `422 validation` said of each field it named, for a Settings page and Raise… only: the server's sentence for it
 * (its `detail`), which Healdan's settings services write to be shown beside the field, as the Classic tab shows them, a
 * rule's sentence as a `409 refused`'s is (spec 6.2); else the catalogue's word for its code (`fieldErrors`). A field named
 * twice keeps its first. Every other form says a field's problem in the catalogue's words alone.
 */
export function fieldSentences(failure: unknown): Map<string, string> {
  const said = fieldErrors(failure)
  if (!(failure instanceof ApiError) || failure.code !== 'validation') return said
  const fields = (failure.body as { fields?: unknown } | null)?.fields
  if (!Array.isArray(fields)) return said
  // The first item for a field is what's said of it, as fieldErrors keeps the first
  const seen = new Set<string>()
  for (const item of fields as { field?: unknown; detail?: unknown }[]) {
    if (typeof item?.field !== 'string' || seen.has(item.field)) continue
    seen.add(item.field)
    if (typeof item.detail === 'string' && item.detail.trim() !== '') said.set(item.field, item.detail)
  }
  return said
}
