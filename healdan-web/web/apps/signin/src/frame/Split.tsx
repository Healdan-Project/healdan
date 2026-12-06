// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import { Mark } from '@healdan/shell'
import { t } from '../strings'
import styles from './Split.module.css'

/**
 * The page's frame (spec 5): a panel in the top bar's colour with the mark and the name, and the form's side beside it.
 * Below 600 pixels the panel is a band across the top, and the credits move under the form. `band` is a line across the
 * top of the form's side.
 */
export function Split({ children, band }: { children: ReactNode; band?: ReactNode }) {
  return (
    <div className={styles.page}>
      <header className={styles.panel}>
        <span className={styles.tile}>
          <Mark size={60} />
        </span>
        <span className={styles.word}>Healdan</span>
      </header>
      <main className={styles.side}>
        {band}
        <div className={styles.column}>{children}</div>
      </main>
      <footer className={styles.credits}>
        <div>{t('signin.credit.healdan')}</div>
        <div>{t('signin.credit.basedOn')}</div>
        <div>{t('signin.credit.logicaldoc')}</div>
        <a href="/app/notices.txt">{t('signin.notices')}</a>
      </footer>
    </div>
  )
}
