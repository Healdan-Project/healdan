// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Confirm } from '../dialogs/Confirm'
import { plural, t } from '../strings'
import type { KeyMissing } from '../strings/refusals'
import styles from './SignIn.module.css'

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
