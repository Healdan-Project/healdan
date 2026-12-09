// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { ApiError } from '@healdan/api'
import { fieldErrors } from '@healdan/shell'
import { formatCount } from '@healdan/ui'
import { t } from '../strings'

/**
 * What's wrong with a number a save takes only whole, from `min` and up to `max` where there's one, in the page's words,
 * or undefined: nothing typed, or more or less than the range, says the range; a fraction says it must be whole.
 */
export function wholeProblem(value: number, min: number, max?: number): string | undefined {
  const range = max === undefined ? t('admin.settings.atLeast', { min: formatCount(min) }) : t('admin.settings.between', { min: formatCount(min), max: formatCount(max) })
  if (!Number.isFinite(value)) return range
  if (!Number.isInteger(value)) return t('admin.settings.wholeNumber')
  return value < min || (max !== undefined && value > max) ? range : undefined
}

/** What's wrong with text a save takes trimmed, needed unless `optional`, and at most `max` characters long, or undefined */
export function textProblem(value: string, max: number, optional = false): string | undefined {
  const trimmed = value.trim()
  if (trimmed === '') return optional ? undefined : t('admin.settings.required')
  return [...trimmed].length > max ? t('admin.settings.tooLong', { max: formatCount(max) }) : undefined
}

/**
 * What a `422 validation` said of each field it named: the server's sentence for it, which the Settings routes write to be
 * shown beside the field (the page's own rule, as a `409 refused`'s is), else the catalogue's word for its code.
 */
export function fieldSentences(failure: unknown): Map<string, string> {
  const said = fieldErrors(failure)
  if (!(failure instanceof ApiError) || failure.code !== 'validation') return said
  const fields = (failure.body as { fields?: unknown } | null)?.fields
  if (!Array.isArray(fields)) return said
  for (const item of fields as { field?: unknown; detail?: unknown }[]) {
    if (typeof item?.field === 'string' && typeof item.detail === 'string' && item.detail.trim() !== '') said.set(item.field, item.detail)
  }
  return said
}
