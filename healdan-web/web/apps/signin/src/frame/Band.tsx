// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Icon } from '@healdan/ui'
import styles from './Split.module.css'

/** A line across the top of the form's side on the caution tint: a server that needs a restart, or that doesn't answer */
export function Band({ children }: { children: string }) {
  return (
    <div className={styles.band} role="status">
      <Icon name="alertTriangle" size={15} />
      <span>{children}</span>
    </div>
  )
}
