// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { DragEvent } from 'react'
import { Heading, Text } from 'react-aria-components'
import { t } from '../strings'
import { Button } from './Button'
import { ColumnsChooser, type ColumnsChooserProps } from './ColumnsChooser'
import styles from './ColumnsPanel.module.css'

export interface ColumnsPanelProps {
  /** "For Recent Documents" */
  forLabel: string
  /**
   * Every column the list offers, in spec §4.7's order. Those of a `group`, which follow each other, stand under its name in
   * More Columns. A `note` is what the name needs beside it to be understood, such as the Classes a property is limited to.
   */
  offered: ColumnsChooserProps['offered']
  /** The shown columns' ids, in their order: Title's first, then only ids `offered` has (any other isn't drawn) */
  shown: string[]
  onShow: (id: string) => void
  onHide: (id: string) => void
  /** Moves a shown column to the index it ends at among the shown ones, never 0 (Title's) */
  onMove: (id: string, to: number) => void
  onReset: () => void
}

/**
 * A drag that starts in the panel outside the chooser (its title, the "For" line, Reset: text dragged as text) is
 * cancelled, and the list or tree the panel is drawn over never hears of it, as its own drag would take it. The
 * chooser's columns stop their own drags before they get here.
 */
function cancelDrag(event: DragEvent<HTMLDivElement>) {
  event.stopPropagation()
  event.preventDefault()
}

/**
 * The content of a list's Columns popover (spec §4.5), a dialog's: its title names the dialog, and the line under it, the
 * list it's for, describes it as the `description` slot wherever the dialog gives that slot an id, as Table's does. Under
 * them are the `ColumnsChooser`'s two lists, where a click on a shown column chooses it and only its tick box hides it,
 * and Reset to Default.
 */
export function ColumnsPanel({ forLabel, offered, shown, onShow, onHide, onMove, onReset }: ColumnsPanelProps) {
  return (
    <div className={styles.panel} onDragStart={cancelDrag}>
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
