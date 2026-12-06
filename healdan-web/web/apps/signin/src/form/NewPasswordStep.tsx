// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createApi } from '@healdan/api'
import { t } from '../strings'
import styles from './Form.module.css'
import { NewPasswordForm } from './NewPasswordForm'

/**
 * Choose a New Password (spec 6.2): where a sign-in with the right password that has to change goes. The new password
 * and its confirmation go with the current one and the username to `POST /v1/session/password`, which changes it and
 * signs the person in (the fields and their refusals are NewPasswordForm's). The current password lives only in the
 * props the form passes down: never in storage or the address, and Cancel drops it.
 */
export function NewPasswordStep({ username, currentPassword, onCancel }: { username: string; currentPassword: string; onCancel: () => void }) {
  return (
    <>
      <h1 className={styles.title}>{t('signin.change.title')}</h1>
      <p className={styles.lead}>{t('signin.change.lead')}</p>
      <NewPasswordForm
        as={t('signin.change.as', { username })}
        submit={t('signin.change.submit')}
        send={(newPassword) => createApi().send<{ landing: string }>('POST', '/v1/session/password', { username, currentPassword, newPassword })}
      >
        <a
          className={styles.link}
          href="#cancel"
          onClick={(event) => {
            event.preventDefault()
            onCancel()
          }}
        >
          {t('signin.change.cancel')}
        </a>
      </NewPasswordForm>
    </>
  )
}
