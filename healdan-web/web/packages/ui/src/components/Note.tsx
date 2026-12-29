// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import styles from './Note.module.css'

export interface NoteProps {
  /** `p` by default; `span` inside a line or a cell, `li` in a list */
  as?: 'p' | 'span' | 'li'
  id?: string
  /** `status` for one that comes while the page is open, so a screen reader says it */
  role?: 'status'
  title?: string
  /** Its place in the page, such as the space under it; never its type */
  className?: string
  children: ReactNode
}

/** A small, quiet line that says more of what's beside it: what a setting is for, that something is still loading. */
export function Note({ as: As = 'p', className, children, ...props }: NoteProps) {
  return (
    <As {...props} className={className ? `${styles.quietNote} ${className}` : styles.quietNote}>
      {children}
    </As>
  )
}

/** A word or two marking a row or a title, such as You or Default */
export function Tag({ className, children }: { className?: string; children: ReactNode }) {
  return <span className={className ? `${styles.wordTag} ${className}` : styles.wordTag}>{children}</span>
}
