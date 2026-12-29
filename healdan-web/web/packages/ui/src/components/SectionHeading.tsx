// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode, Ref } from 'react'
import styles from './SectionHeading.module.css'

const LOOKS = { section: styles.headingSection, panel: styles.headingPanel, group: styles.headingGroup }

export interface SectionHeadingProps {
  /** 2 by default: a page's title is the only 1 (PageHead) */
  level?: 2 | 3
  /**
   * `section`, the default, for a part of a page; `panel` for a panel, a card or the details inside one; and `group`, small
   * capitals, for a few facts or fields together, as a filter's name is
   */
  look?: 'section' | 'panel' | 'group'
  id?: string
  /** For moving the focus to it, as when what had it goes: with one, it can take the focus, though Tab passes it by */
  ref?: Ref<HTMLHeadingElement>
  /** It can take the focus with no `ref`, for a page that finds it otherwise, as by `data-name` */
  focusable?: boolean
  'data-name'?: boolean
  /** Its place in the page, such as the space under it; never its type */
  className?: string
  children: ReactNode
}

/** A heading below a page's title, in one of three looks, so every page's headings match. */
export function SectionHeading({ level = 2, look = 'section', id, ref, focusable = ref !== undefined, className, children, ...data }: SectionHeadingProps) {
  const Tag = `h${level}` as const
  return (
    <Tag id={id} ref={ref} tabIndex={focusable ? -1 : undefined} {...data} className={[styles.sectionHeading, LOOKS[look], className].filter(Boolean).join(' ')}>
      {children}
    </Tag>
  )
}
