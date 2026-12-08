// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { ApiError } from '@healdan/api'
import { Confirm } from '../dialogs/Confirm'
import { plural, t } from '../strings'
import styles from './SignIn.module.css'

/** What a `409 secret-key-missing` says: the server's sentence, and how many stored values the missing key sealed */
export interface KeyMissing {
  sentence: string
  sealed: number
}

/** The question's facts, when the refusal is a `409 secret-key-missing`; undefined for any other */
export function keyMissingOf(error: unknown): KeyMissing | undefined {
  if (!(error instanceof ApiError) || error.code !== 'secret-key-missing') return undefined
  const sealed = (error.body as { sealed?: unknown } | null)?.sealed
  return { sentence: error.detail.trim() === '' ? t('problems.secret-key-missing') : error.detail, sealed: typeof sealed === 'number' && sealed >= 1 ? sealed : 1 }
}

export interface NewKeyQuestionProps extends KeyMissing {
  /** Saves again with `newKey`: the administrator chose a new key. A refusal it throws stays in the question. */
  run: () => Promise<void>
  onClose: () => void
}

/**
 * Whether to make a new secret key (spec 7.1), asked when a typed client secret was refused because Healdan's secret key
 * file is missing while stored values are sealed with it, and nothing was saved. In the words of the Classic Interface's
 * NewKeyQuestion: what's lost (each value sealed with the missing key, to be entered again), and that restoring the file
 * loses nothing. Only a yes, Make a New Key, saves again with `newKey`.
 */
export function NewKeyQuestion({ sentence, sealed, run, onClose }: NewKeyQuestionProps) {
  return (
    <Confirm title={t('admin.newKey.title')} confirm={t('admin.newKey.confirm')} run={run} onClose={onClose}>
      <p className={styles.line}>{sentence}</p>
      <p className={styles.line}>{plural('admin.newKey.loses', sealed)}</p>
      <p className={styles.line}>{t('admin.newKey.restore')}</p>
    </Confirm>
  )
}
