// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, type ReactNode } from 'react'
import { Button as AriaButton } from 'react-aria-components'
import { Icon } from '../icons'
import styles from './FilterRow.module.css'

export interface FilterRowProps {
  label: string
  /** What the name needs beside it to be understood, in a quieter colour; cut short with the name */
  labelNote?: string
  /** What is set, in short, shown beside the name while the row is closed */
  summary: string | undefined
  /** What the summary ends with, such as "+2": drawn whole however far a long summary is cut short */
  summaryMore?: string
  open: boolean
  onOpenChange: (open: boolean) => void
  /** The filter's control, drawn only while the row is open */
  children: ReactNode
}

/** One filter as a row: its name, which opens to its control and closes again. */
export function FilterRow({ label, labelNote, summary, summaryMore, open, onOpenChange, children }: FilterRowProps) {
  const id = useId()
  const beside = !open && summary !== undefined
  return (
    <div className={styles.filterRow}>
      <AriaButton className={styles.filterRowButton} aria-expanded={open} aria-controls={open ? id : undefined} onPress={() => onOpenChange(!open)}>
        <span className={beside ? `${styles.filterRowLabel} ${styles.filterRowLabelBeside}` : styles.filterRowLabel}>
          {label}
          {labelNote !== undefined && (
            <>
              {' '}
              <span className={styles.filterRowLabelNote}>{labelNote}</span>
            </>
          )}
        </span>
        {beside && (
          <>
            {' '}
            <span className={styles.filterRowSummary}>{summary}</span>
            {summaryMore !== undefined && (
              <>
                {' '}
                <span className={styles.filterRowMore}>{summaryMore}</span>
              </>
            )}
          </>
        )}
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
