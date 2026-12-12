// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { ApiError } from '@healdan/api'
import { t } from './index'

// The rule's own sentence a refusal carries, and what every form and dialog says of one, are @healdan/shell's
export { ruleSentence, useRefusalFor } from '@healdan/shell'

/** What a `409 secret-key-missing` says: the server's sentence, and how many stored values the missing key sealed */
export interface KeyMissing {
  sentence: string
  sealed: number
}

/**
 * The facts of a `409 secret-key-missing` (Healdan's secret key file is missing as a secret is typed: a backend's
 * S3 secret, a sign-in provider's client secret), which each screen's new-key question says in its own words: the
 * server's sentence, or the catalogue's when it gives none, and how many stored values it sealed, at least 1. Undefined
 * for any other refusal.
 */
export function keyMissingOf(error: unknown): KeyMissing | undefined {
  if (!(error instanceof ApiError) || error.code !== 'secret-key-missing') return undefined
  const sealed = (error.body as { sealed?: unknown } | null)?.sealed
  return { sentence: error.detail.trim() === '' ? t('problems.secret-key-missing') : error.detail, sealed: typeof sealed === 'number' && sealed >= 1 ? sealed : 1 }
}
