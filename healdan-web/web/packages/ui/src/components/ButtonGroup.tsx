// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import styles from './ButtonGroup.module.css'

export interface ButtonGroupProps {
  /** The group's name, for a screen reader */
  label?: string
  children: ReactNode
}

/**
 * Buttons joined into one outlined bar, as Preview, Open and Download (web polish spec §5.2): a shared edge between them
 * and rounded ends. Each stays a Tab stop of its own, as before.
 */
export function ButtonGroup({ label, children }: ButtonGroupProps) {
  return (
    <div role="group" aria-label={label} className={styles.group}>
      {children}
    </div>
  )
}
