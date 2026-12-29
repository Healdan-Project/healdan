// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import { t } from '../strings'
import { IconButton } from './IconButton'
import styles from './Filters.module.css'

/**
 * A list's filters, in the region at its side: the heading Filters with Close Filters, then the app's own controls, each
 * in a `FiltersGroup`.
 */
export function FiltersPane({ onClose, children }: { onClose: () => void; children: ReactNode }) {
  return (
    <div className={styles.filtersPane}>
      <div className={styles.filtersHead}>
        <h2 className={styles.filtersTitle}>{t('filters.title')}</h2>
        <IconButton variant="quiet" icon="close" label={t('filters.close')} onPress={onClose} />
      </div>
      {children}
    </div>
  )
}

/** One filter's place in the pane, with a line under it */
export function FiltersGroup({ children }: { children: ReactNode }) {
  return <div className={styles.filtersGroup}>{children}</div>
}

/** A line in the pane that says something of the filters, such as that their counts are on their way */
export function FiltersNote({ children }: { children: ReactNode }) {
  return <p className={styles.filtersNote}>{children}</p>
}
