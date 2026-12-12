// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import styles from './DialogButtons.module.css'

/**
 * A dialog's buttons, at its end (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md §6.1): in every
 * app Cancel comes first and the action last, at the right (owner, 2026-12-12), as macOS and GNOME place them. The caller
 * gives them in that order; a dialog with one button (Close) gives it alone.
 */
export function DialogButtons({ children }: { children: ReactNode }) {
  return <div className={styles.dialogButtons}>{children}</div>
}
