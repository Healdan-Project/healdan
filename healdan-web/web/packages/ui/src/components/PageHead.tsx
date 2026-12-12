// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode, Ref } from 'react'
import styles from './PageHead.module.css'

export interface PageHeadProps {
  /** The page's title, its `<h1>` */
  title: ReactNode
  /** The heading's id, for a list or region the page names by it */
  titleId?: string
  /** The heading, which the page moves the focus to: given, the heading takes the focus (tabindex -1) */
  titleRef?: Ref<HTMLHeadingElement>
  /** A class of the page's for the heading, for a focus style of its own */
  titleClassName?: string
  /** How many the page lists, beside the title in the secondary colour; nothing is drawn for undefined, null or false */
  count?: ReactNode
  /** Anything else beside the title, after the count: a status, a time, a page's own buttons laid out its own way */
  children?: ReactNode
  /** The page's buttons, at the end of the heading's line; nothing is drawn for undefined, null or false */
  actions?: ReactNode
  /** Where the row's parts sit on it: on the title's `baseline` (the default) or its `center` */
  align?: 'baseline' | 'center'
  /** The space between the row's lines when it wraps: `small` (the default), `medium` or `large` */
  gap?: 'small' | 'medium' | 'large'
  /** The space below the row: `small` (the default), before filters, tabs or figures, or `large`, before sections */
  below?: 'small' | 'large'
}

const drawn = (node: ReactNode) => node !== undefined && node !== null && node !== false

/**
 * A page's heading row (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md §3.2): its title, a count,
 * anything else beside them, and its actions at the end of the line, as every page of the Admin app has.
 */
export function PageHead({ title, titleId, titleRef, titleClassName, count, children, actions, align = 'baseline', gap = 'small', below = 'small' }: PageHeadProps) {
  const classes = [
    styles.pageHead,
    align === 'center' && styles.pageHeadCentre,
    gap === 'medium' && styles.pageHeadGapMedium,
    gap === 'large' && styles.pageHeadGapLarge,
    below === 'large' && styles.pageHeadBelowLarge,
  ]
  return (
    <div className={classes.filter(Boolean).join(' ')}>
      <h1 id={titleId} ref={titleRef} tabIndex={titleRef === undefined ? undefined : -1} className={[styles.pageHeadTitle, titleClassName].filter(Boolean).join(' ')}>
        {title}
      </h1>
      {drawn(count) && <span className={styles.pageHeadCount}>{count}</span>}
      {children}
      {drawn(actions) && <div className={styles.pageHeadActions}>{actions}</div>}
    </div>
  )
}
