// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import { FiltersFunnel, type FiltersBesideState } from '@healdan/shell'
import styles from './ListFilters.module.css'

export interface ListToolsProps {
  /** The box that finds rows by words, which stays above the list */
  find: ReactNode
  filters: FiltersBesideState
  /** How many filters are in use */
  active: number
}

/** The line above a list with a Filters pane: the box that finds rows by words, and the funnel at the line's end */
export function ListTools({ find, filters, active }: ListToolsProps) {
  return (
    <div className={styles.listTools}>
      <div className={styles.listFind}>{find}</div>
      <FiltersFunnel filters={filters} active={active} />
    </div>
  )
}

/** Several controls of one filter, one under the other in the pane, as From Date and To Date */
export function FilterStack({ children }: { children: ReactNode }) {
  return <div className={styles.filterStack}>{children}</div>
}
