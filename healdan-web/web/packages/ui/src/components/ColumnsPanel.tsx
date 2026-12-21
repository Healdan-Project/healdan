// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Heading, Text } from 'react-aria-components'
import { t } from '../strings'
import { Button } from './Button'
import { ColumnsChooser } from './ColumnsChooser'
import styles from './ColumnsPanel.module.css'

export interface ColumnsPanelProps {
  /** "For Recent Documents" */
  forLabel: string
  /** Every column the list offers, in spec §4.7's order */
  offered: { id: string; name: string }[]
  /** The shown columns' ids, in their order: Title's first, then only ids `offered` has (any other isn't drawn) */
  shown: string[]
  onShow: (id: string) => void
  onHide: (id: string) => void
  /** Moves a shown column to the index it ends at among the shown ones, never 0 (Title's) */
  onMove: (id: string, to: number) => void
  onReset: () => void
}

/**
 * The content of a list's Columns popover (spec §4.5), a dialog's: its title names the dialog, and the line under it, the
 * list it's for, describes it as the `description` slot wherever the dialog gives that slot an id, as Table's does. Under
 * them are the `ColumnsChooser`'s two lists and Move buttons, and Reset to Default.
 */
export function ColumnsPanel({ forLabel, offered, shown, onShow, onHide, onMove, onReset }: ColumnsPanelProps) {
  return (
    <div className={styles.panel}>
      <div className={styles.heading}>
        <Heading slot="title" className={styles.title}>
          {t('columns.title')}
        </Heading>
        <Text slot="description" elementType="p" className={styles.for}>
          {forLabel}
        </Text>
      </div>
      <ColumnsChooser offered={offered} shown={shown} onShow={onShow} onHide={onHide} onMove={onMove} />
      <div className={styles.foot}>
        <Button onPress={onReset}>{t('columns.resetToDefault')}</Button>
      </div>
    </div>
  )
}
