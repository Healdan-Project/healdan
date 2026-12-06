// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import styles from '../form/Form.module.css'
import { t } from '../strings'

/**
 * This Link Has Expired (spec 6.3, step 5): a link used, older than 15 minutes, or without its token. Send Another Link
 * is drawn as the page's main button, as the mockup draws it, with the accent button's look on a link.
 */
export function LinkExpired() {
  return (
    <>
      <h1 className={styles.title}>{t('signin.expired.title')}</h1>
      <p className={styles.lead}>{t('signin.expired.detail')}</p>
      <a className={styles.provider} href="/signin/forgot">
        {t('signin.expired.again')}
      </a>
      <a className={styles.link} href="/signin/">
        {t('signin.forgot.back')}
      </a>
    </>
  )
}
