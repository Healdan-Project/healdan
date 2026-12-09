// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { CopyButton } from '@healdan/ui'
import { t } from '../strings'
import styles from './People.module.css'

type A = adminComponents['schemas']

/**
 * The password, with Copy. A copy the browser refuses (no permission, or the page not in front) says so beside it, and
 * the password stays to be written down; it never goes into what's said. `label` names it, Temporary Password unless
 * given, as where several are shown each names its person; `autoFocus` puts the focus on its Copy, the dialog's first stop.
 */
export function PasswordText({ password, label = t('admin.password.label'), autoFocus = true }: { password: string; label?: string; autoFocus?: boolean }) {
  return (
    <div className={styles.row}>
      <p role="group" aria-label={label} className={styles.password}>
        {password}
      </p>
      {/* The dialog's first stop, so Enter never closes it, and its password, unseen */}
      <CopyButton text={password} label={t('admin.password.copy')} copied={t('admin.password.copied')} refused={t('admin.password.copyFailed')} autoFocus={autoFocus} />
    </div>
  )
}

/** Why a temporary password the person was to be emailed wasn't, as the server says (`notEmailed`) */
function whyNotEmailed(why: A['TemporaryPassword']['notEmailed']): string {
  if (why === 'not-set-up') return t('admin.password.reasonNotSetUp')
  if (why === 'no-email') return t('admin.password.reasonNoEmail')
  return t('admin.password.reasonNotTaken')
}

export interface PasswordShownProps {
  person: A['User']
  /** What the create or the reset answered: the password, or that it was emailed */
  answer: Pick<A['TemporaryPassword'], 'temporaryPassword' | 'emailed' | 'notEmailed'>
  /** Whether it was to be emailed, so a password shown says why it wasn't */
  asked: boolean
}

/**
 * A temporary password just made (P4-R7): that it was emailed, and to where, with nothing shown; or the password itself,
 * once, with Copy, and why it wasn't emailed when it was to be; or, with no password and not emailed, that there's
 * none to show. It lives only in the dialog's state that holds the answer,
 * and goes as the dialog closes: never in the query cache, the address or the browser's storage.
 */
export function PasswordShown({ person, answer, asked }: PasswordShownProps) {
  // Emailed only when the answer says so: a password missing from an answer that wasn't emailed is said as missing
  if (answer.emailed) return <p className={styles.line}>{t('admin.password.emailed', { name: person.name, email: person.email ?? '' })}</p>
  if (answer.temporaryPassword === null) return <p className={styles.line}>{t('admin.password.missing', { name: person.name })}</p>
  return (
    <>
      <p className={styles.line}>
        {asked ? t('admin.password.notEmailed', { reason: whyNotEmailed(answer.notEmailed), name: person.name }) : t('admin.password.give', { name: person.name })}
      </p>
      <PasswordText password={answer.temporaryPassword} />
      <p className={styles.note}>{t('admin.password.onlyHere')}</p>
    </>
  )
}
