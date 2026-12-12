// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactElement, ReactNode } from 'react'
import { Icon } from '../icons'
import { t } from '../strings'
import styles from './Breadcrumbs.module.css'

const LINK = styles.breadcrumbsLink ?? ''

/** A crumb: its words, and where it goes, which the app's `link` turns into a link; a crumb with nowhere to go is text */
export interface Crumb<To> {
  text: ReactNode
  to?: To
  /** Its key among the crumbs, when the trail can change in its middle; else its place */
  key?: string
}

/** What a crumb gives the app's link: spread them onto it, with the link's own place */
export interface CrumbLinkProps {
  className: string
  children: ReactNode
}

export interface BreadcrumbsProps<To> {
  /** The trail, the page you're on last, which is never a link */
  crumbs: Crumb<To>[]
  /** Draws a crumb's link, the app's router's, to where it goes, from the props given, so this package needs no router */
  link: (to: To, props: CrumbLinkProps) => ReactElement
  /** The landmark's name */
  label?: string
  /**
   * `back` (the default): a page's way back to its list, a › between crumbs, the page's own crumb marked on its item;
   * `path`: where an item is, a chevron between crumbs, the place you're in marked on its words, in the text's colour
   */
  kind?: 'back' | 'path'
}

/**
 * The crumbs above a page's title (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md §3.2): a
 * navigation landmark holding a list, the last crumb the current page (aria-current).
 */
export function Breadcrumbs<To>({ crumbs, link, label = t('breadcrumb.label'), kind = 'back' }: BreadcrumbsProps<To>) {
  const path = kind === 'path'
  return (
    <nav aria-label={label} className={path ? `${styles.breadcrumbs} ${styles.breadcrumbsPath}` : styles.breadcrumbs}>
      <ol>
        {crumbs.map((crumb, i) => {
          const last = i === crumbs.length - 1
          const words = !last && crumb.to !== undefined ? link(crumb.to, { className: LINK, children: crumb.text }) : crumb.text
          return (
            <li key={crumb.key ?? i} aria-current={last && !path ? 'page' : undefined}>
              {path && i > 0 && <Icon name="chevronRight" size={12} />}
              {last && path ? (
                <span aria-current="page" className={styles.breadcrumbsHere}>
                  {words}
                </span>
              ) : (
                words
              )}
            </li>
          )
        })}
      </ol>
    </nav>
  )
}
