// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactElement, ReactNode } from 'react'
import { IconButton, t } from '@healdan/ui'
import { Mark } from './Mark'
import styles from './TopBar.module.css'

/** The pane's button: where the focus goes back to when Esc closes the pane */
export const NAVIGATION_BUTTON = 'data-navigation-button'

/** The narrow window's Navigation button: whether the pane is open, and what a press does */
export interface NavigationButton {
  open: boolean
  onToggle: () => void
}

/** What the top bar gives the app's link to its start: spread them onto it */
export interface BrandLinkProps {
  className: string
  children: ReactNode
}

export interface TopBarProps {
  /** In a narrow window, the button behind which the left pane folds away; none in a wide one */
  navigation?: NavigationButton
  /** Draws the brand's link to the app's start, the app's router's, from the props given */
  brand: (props: BrandLinkProps) => ReactElement
  /** A tag after Healdan's name, white words in a white edge, as the Admin app's Admin */
  tag?: string
  /** The search or find, beside the brand */
  search?: ReactNode
  /** The buttons at the bar's end (Help, the person's menu), drawn in the bar's colours */
  controls: ReactNode
}

/**
 * The top bar every app draws (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md §3.1), in the
 * mark's blue: in a narrow window the Navigation button first; Healdan's mark and name, and the app's tag, as a link to
 * the app's start, as wide as the left pane so the search starts where the main area does; the search; and the app's
 * controls at its end.
 */
export function TopBar({ navigation, brand, tag, search, controls }: TopBarProps) {
  return (
    <header className={styles.topBar}>
      {navigation && (
        <span className={styles.topBarControls}>
          <IconButton icon="menu" label={t('frame.navigation')} aria-expanded={navigation.open} onPress={navigation.onToggle} {...{ [NAVIGATION_BUTTON]: true }} />
        </span>
      )}
      {brand({
        className: styles.topBarBrand ?? '',
        children: (
          <>
            <span className={styles.topBarMark}>
              <Mark />
            </span>
            <span>{t('app.name')}</span>
            {tag && (
              <>
                {' '}
                <span className={styles.topBarTag}>{tag}</span>
              </>
            )}
          </>
        ),
      })}
      {search}
      <div className={`${styles.topBarEnd} ${styles.topBarControls}`}>{controls}</div>
    </header>
  )
}
