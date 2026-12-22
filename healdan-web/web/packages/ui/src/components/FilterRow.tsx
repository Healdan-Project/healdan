// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, type ReactNode } from 'react'
import { Button as AriaButton } from 'react-aria-components'
import { Icon } from '../icons'
import styles from './FilterRow.module.css'

export interface FilterRowProps {
  label: string
  /** What is set, in short, shown beside the name while the row is closed */
  summary: string | undefined
  open: boolean
  onOpenChange: (open: boolean) => void
  /** The filter's control, drawn only while the row is open */
  children: ReactNode
}

/** One filter as a row: its name, which opens to its control and closes again. */
export function FilterRow({ label, summary, open, onOpenChange, children }: FilterRowProps) {
  const id = useId()
  return (
    <div className={styles.filterRow}>
      <AriaButton className={styles.filterRowButton} aria-expanded={open} aria-controls={open ? id : undefined} onPress={() => onOpenChange(!open)}>
        <span className={styles.filterRowLabel}>{label}</span>{' '}
        <span className={styles.filterRowSummary}>{open ? undefined : summary}</span>
        <Icon name={open ? 'chevronDown' : 'chevronRight'} />
      </AriaButton>
      {open && (
        <div id={id} className={styles.filterRowContent}>
          {children}
        </div>
      )}
    </div>
  )
}
