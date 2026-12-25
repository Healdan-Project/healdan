// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import { formatCount, plural, t } from '@healdan/ui'
import styles from './views.module.css'

/**
 * What a list's count says: all its documents, some of them once filters leave some out, "more than" a floor, or the
 * Trash's items, which are folders and documents. With `more`, a search folder's, they are the newest of more; and
 * `ofNewest` is how many of those pass the filters, when how many there are can't be had.
 */
export type ListCount = { documents: number; of?: number; more?: boolean } | { ofNewest: number } | { atLeast: number } | { items: number }

export function countText(count: ListCount): string {
  if ('atLeast' in count) return plural('documentsMoreThan', count.atLeast)
  if ('ofNewest' in count) return t('list.count.ofNewestCut', { count: formatCount(count.ofNewest) })
  if ('items' in count) return plural('trash.items', count.items)
  if (count.more) {
    if (count.of === undefined) return t('list.count.newestOf', { count: formatCount(count.documents) })
    return t('list.count.ofNewest', { shown: formatCount(count.documents), count: formatCount(count.of) })
  }
  if (count.of !== undefined) return plural('documentsOf', count.of, { shown: count.documents })
  return plural('documents', count.documents)
}

export interface ToolbarProps {
  /** The toolbar's name for a screen reader, once it holds controls */
  label: string
  /** Undefined until the list has answered */
  count?: ListCount
  /** The view's controls; later tasks add them (spec section 6.1) */
  children?: ReactNode
  /** What follows the count, at the bar's right end: the Filters button */
  end?: ReactNode
}

// The bar above a list: the view's controls, then the count, at the end. The count is a status, so a screen reader
// hears it when sorting or filtering changes it.
export function Toolbar({ label, count, children, end }: ToolbarProps) {
  const status = (
    <span role="status" className={styles.count}>
      {count && countText(count)}
    </span>
  )
  if (!children && !end) return <div className={styles.toolbar}>{status}</div>
  return (
    <div role="toolbar" aria-label={label} className={styles.toolbar}>
      {children}
      {status}
      {end}
    </div>
  )
}
