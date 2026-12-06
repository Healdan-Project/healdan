// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Icon } from '@healdan/ui'
import styles from './Form.module.css'

/**
 * A line above the form with an icon: a refusal on the danger tint, which a screen reader is told of at once, or a piece
 * of information (You've signed out) on the page's own tint
 */
export function Refusal({ children, kind = 'bad' }: { children: string; kind?: 'bad' | 'info' }) {
  return (
    <div className={`${styles.message} ${kind === 'bad' ? styles.bad : styles.info}`} role={kind === 'bad' ? 'alert' : 'status'}>
      <Icon name={kind === 'bad' ? 'alertTriangle' : 'check'} size={15} />
      <span>{children}</span>
    </div>
  )
}
