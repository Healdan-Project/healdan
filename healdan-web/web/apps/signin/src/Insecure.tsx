// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { pathUnder, secureAddressOf } from '@healdan/shell'
import { Split } from './frame/Split'
import styles from './form/Form.module.css'
import { useServerInfo } from './server'
import { t } from './strings'
import { t as shared } from '@healdan/ui'

/**
 * The page at an address that isn't secure, where the web session's routes refuse every call (R91): it takes no
 * password, offers this page at the server's secure address (from `GET /v1/server`, which is public) and, with none,
 * asks the person to contact their administrator. No form, and no link to the Classic Interface, which would take one.
 */
export function Insecure() {
  const { info, failed } = useServerInfo()
  const secure = secureAddressOf(info?.secureAddress)
  const answered = info !== undefined || failed
  const here = window.location
  const target = secure ? `${secure}${pathUnder(secure, here.pathname)}${here.search}${here.hash}` : undefined
  return (
    <Split>
      <h1 className={styles.title}>{t('signin.insecure.title')}</h1>
      <p className={styles.lead}>{t('signin.insecure.detail')}</p>
      {answered && !secure && <p className={styles.lead}>{shared('insecure.askAdmin')}</p>}
      {target && (
        <>
          <a className={styles.provider} href={target}>
            {t('signin.insecure.open')}
          </a>
          <div className={styles.address}>{target}</div>
        </>
      )}
    </Split>
  )
}
