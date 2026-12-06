// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createElement, type ReactNode } from 'react'
import { ApiError } from '@healdan/api'
import { strings, t, type StringKey } from '@healdan/ui'
import styles from './passwordRefusals.module.css'

// What the server says of a refused new password, shared by Change Password and the sign-in page's forced change

/** The members of `PasswordChange` a refusal can name, in the form's order */
export type Field = 'currentPassword' | 'newPassword'
export const FIELDS: readonly Field[] = ['currentPassword', 'newPassword']

/** What the server refused: each field's sentences, said under it, and a line for anything else, said at the top */
export interface PasswordRefusal {
  fields: Partial<Record<Field, string[]>>
  line?: string
}

/**
 * What the server said of a refusal, in its own words, as the rules are the firm's (its password policy) and each
 * problem's `detail` is a sentence to show as it is: a `422`'s fields by name (`weak` with one entry for each rule the new
 * password breaks, `used-before` saying when, `wrong` for the current password), and anything else, a `429`'s wait
 * included, as a line. A failure that isn't the server's answer, or a server error, is said in the catalogue's words.
 */
export function refusalOf(error: unknown, messageFor: (error: unknown) => string): PasswordRefusal {
  const said = error instanceof ApiError && error.code !== 'server-error' && error.detail.trim() !== '' ? error.detail : messageFor(error)
  if (!(error instanceof ApiError) || error.code !== 'validation') return { fields: {}, line: said }
  const listed = (error.body as { fields?: unknown } | null)?.fields
  const fields: Partial<Record<Field, string[]>> = {}
  let unnamed = false
  for (const item of Array.isArray(listed) ? (listed as { field?: unknown; code?: unknown; detail?: unknown }[]) : []) {
    const field = FIELDS.find((one) => one === item?.field)
    if (!field) {
      unnamed = true
      continue
    }
    const key = `fields.${String(item.code)}`
    const sentence = typeof item.detail === 'string' && item.detail.trim() !== '' ? item.detail : Object.hasOwn(strings, key) ? t(key as StringKey) : t('problems.validation')
    ;(fields[field] ??= []).push(sentence)
  }
  // A refusal that names none of the form's fields is said at the top, as any other
  if (Object.keys(fields).length === 0) return { fields, line: said }
  return { fields, line: unnamed ? said : undefined }
}

/** A field's sentences: one as itself, several (the rules a new password breaks) as a list */
export function said(sentences: string[] | undefined): ReactNode {
  if (!sentences || sentences.length === 0) return undefined
  if (sentences.length === 1) return sentences[0]
  return createElement(
    'ul',
    { className: styles.rules },
    sentences.map((sentence, i) => createElement('li', { key: i }, sentence)),
  )
}

/**
 * Whether Confirm New Password is worth saying is wrong yet: once it isn't the start of the new password, or is as long as
 * it and still different, so nothing is said while it's being typed right
 */
export function mismatched(next: string, confirm: string): boolean {
  return confirm !== '' && confirm !== next && (confirm.length >= next.length || !next.startsWith(confirm))
}
