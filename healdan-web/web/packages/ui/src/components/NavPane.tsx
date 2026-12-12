// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, type ReactElement, type ReactNode, type Ref } from 'react'
import { t } from '../strings'
import { VisuallyHidden } from './VisuallyHidden'
import styles from './NavPane.module.css'

/**
 * An app's left pane (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md §3.1): its sections, and a
 * foot below them, as the User app's Trash is. Each app fills it with its own sections and entries, and it scrolls when
 * they're longer than the window.
 */
export function NavPane({ label = t('pane.label'), foot, children }: { label?: string; foot?: ReactNode; children: ReactNode }) {
  return (
    <nav className={styles.navPane} aria-label={label}>
      {/* In a box of their own, so the foot sits at the pane's end when they leave room, else after them */}
      <div className={styles.navSections}>{children}</div>
      {foot && <div className={styles.navFoot}>{foot}</div>}
    </nav>
  )
}

/** A section of the pane: its heading, an optional action beside it (a small IconButton), then its list or tree */
export function NavSection({ title, action, children }: { title: string; action?: ReactNode; children: ReactNode }) {
  const id = useId()
  return (
    <section aria-labelledby={id} className={styles.navSection}>
      <div className={styles.navHeadingRow}>
        <h2 id={id} className={styles.navHeading}>
          {title}
        </h2>
        {action}
      </div>
      {children}
    </section>
  )
}

/** A list of entries, each in its own `<li>`, which the app writes, as an entry may give way to a field */
export function NavList({ children, ref }: { children?: ReactNode; ref?: Ref<HTMLUListElement> }) {
  return (
    <ul ref={ref} className={styles.navList}>
      {children}
    </ul>
  )
}

/** What an entry gives the app's link: spread them onto it, with the link's own place and any attributes of the app's */
export interface NavLinkProps {
  className: string
  'aria-current': 'page' | undefined
  children: ReactNode
}

interface NavEntryBase {
  /** Draws the entry's link, the app's router's, from the props given, so this package needs no router */
  link: (props: NavLinkProps) => ReactElement
  icon: ReactNode
  /** The entry's words, cut short with an ellipsis when the pane is too narrow for them */
  children: ReactNode
  /** Whether the entry is the open place: its own face, and a bar at its start */
  current?: boolean
  /** Extra space or styles of the app's, on the link */
  className?: string
}

/** An entry with a count: its name comes from countLabel alone, as its words and badge are hidden, so it has to be given */
interface NavEntryCounted {
  /** How many, drawn as a badge after the words when it's 1 or more */
  count: number
  /** The entry's name while it has a count, read in place of its words and number: "Errors, 14 need attention" */
  countLabel: string
  /**
   * The badge's look: `attention`, the caution's words in a caution edge, for what needs someone to act (the Admin app's
   * counts); `count`, the accent fill, for a plain number (Checked Out to Me's)
   */
  tone?: 'attention' | 'count'
}

interface NavEntryUncounted {
  count?: undefined
  countLabel?: undefined
  tone?: undefined
}

export type NavEntryProps = NavEntryBase & (NavEntryCounted | NavEntryUncounted)

/** An entry of the pane: a link with its icon and words, the open one marked, and a count where there is one */
export function NavEntry({ link, icon, children, current = false, count = 0, countLabel, tone = 'count', className }: NavEntryProps) {
  const counted = count >= 1
  return link({
    className: [styles.navEntry, className].filter(Boolean).join(' '),
    'aria-current': current ? 'page' : undefined,
    children: (
      <>
        {icon}
        {counted ? (
          <>
            {/* With a count the name is one string, read in place of the drawn words and number */}
            <span className={styles.navText} aria-hidden="true">
              {children}
            </span>
            <VisuallyHidden>{countLabel}</VisuallyHidden>
            <span className={`${styles.navBadge} ${tone === 'attention' ? styles.navBadgeAttention : styles.navBadgeCount}`} aria-hidden="true" data-count>
              {count}
            </span>
          </>
        ) : (
          <span className={styles.navText}>{children}</span>
        )}
      </>
    ),
  })
}

/** A line in a section in place of its list: Loading…, None, or what went wrong */
export function NavNote({ children }: { children: ReactNode }) {
  return <p className={styles.navNote}>{children}</p>
}
