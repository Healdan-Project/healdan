// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import { Icon } from '../icons'
import styles from './Notice.module.css'

export interface NoticeProps {
  /**
   * What it says: `refusal`, what was refused or failed, in the danger text's red (owner, 2026-12-12) and an alert, so a
   * screen reader says it as it comes; `caution`, what needs care, in the caution's words; `info`, what's worth knowing, in
   * the secondary text
   */
  tone?: 'refusal' | 'caution' | 'info'
  /** The warning sign (or, for `info`, the information sign) before the words */
  icon?: boolean
  /** The role, in place of the tone's: a refusal is an `alert`, the others none */
  role?: 'alert' | 'status'
  id?: string
  /** Space of the caller's around it; the line has no margin of its own */
  className?: string
  children: ReactNode
}

/**
 * A line said where something happened (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md §3.2):
 * the same line for a refusal in every app, form and dialog. React draws its words as text.
 */
export function Notice({ tone = 'refusal', icon = false, role, id, className, children }: NoticeProps) {
  const toneClass = { refusal: styles.noticeRefusal, caution: styles.noticeCaution, info: styles.noticeInfo }[tone]
  const classes = [styles.noticeLine, toneClass, className].filter(Boolean).join(' ')
  return (
    <p id={id} className={classes} role={role ?? (tone === 'refusal' ? 'alert' : undefined)}>
      {icon && <Icon name={tone === 'info' ? 'infoCircle' : 'alertTriangle'} size={16} />}
      {icon ? <span>{children}</span> : children}
    </p>
  )
}
