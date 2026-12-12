// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useId, useRef, useState, type ReactElement, type ReactNode } from 'react'
import { focusInto, isInnermost, openLayer, useNarrow } from './narrow'
import { NAVIGATION_BUTTON, type NavigationButton } from './TopBar'
import styles from './FrameLayout.module.css'

/** What the layout gives the app's own frame element, when it draws one: spread them onto it */
export interface FrameRootProps {
  className: string
  children: ReactNode
}

export interface FrameLayoutProps {
  /** The address's path, so a link followed in the open pane closes it */
  pathname: string
  /** The app's top bar, given the Navigation button in a narrow window */
  topBar: (navigation: NavigationButton | undefined) => ReactNode
  /** The app's left pane, a NavPane */
  pane: ReactNode
  /** The pane cell's id, for what names it as what it controls (the User app's divider); one is made when not given */
  paneId?: string
  /** The main area's content: the route's view, and anything the app draws above it */
  children: ReactNode
  /** The app's own styles for the main area, added to the layout's */
  mainClassName?: string
  /**
   * The app's own frame element, as the User app's PaneFrame, which sets --left-width as its divider moves; a `<div>`
   * when not given. An app with a fixed pane sets --left-width on `className` instead.
   */
  root?: (props: FrameRootProps) => ReactElement
  className?: string
}

/**
 * The frame every app draws (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md §3.1): the top bar,
 * the left pane and the main area, the pane --left-width wide (248 pixels unless the app sets it). In a narrow window
 * (narrow.ts) the left pane folds away behind the top bar's Navigation button and opens over the main area, where Esc
 * closes it, the focus going back to the button, and following a link in it does too. A menu or tree popup in it takes
 * Esc for itself.
 */
export function FrameLayout({ pathname, topBar, pane, paneId, children, mainClassName, root, className }: FrameLayoutProps) {
  const narrow = useNarrow()
  // The address the pane was opened at: following a link in it goes to a view that has the width now, so the pane closes
  const [openedAt, setOpenedAt] = useState<string>()
  const paneOpen = openedAt === pathname
  const over = useRef<HTMLDivElement>(null)
  const madeId = useId()
  const setPaneOpen = (open: boolean) => setOpenedAt(open ? pathname : undefined)

  useEffect(() => {
    if (!narrow || !paneOpen) return
    const closeLayer = openLayer('pane')
    focusInto(over.current)
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || event.defaultPrevented || !isInnermost('pane')) return
      event.preventDefault()
      setPaneOpen(false)
      document.querySelector<HTMLElement>(`[${NAVIGATION_BUTTON}]`)?.focus()
    }
    document.addEventListener('keydown', onKeyDown)
    return () => {
      closeLayer()
      document.removeEventListener('keydown', onKeyDown)
    }
    // setPaneOpen is made from the address each render
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [narrow, paneOpen])

  const open = narrow && paneOpen
  const content = (
    <>
      {topBar(narrow ? { open, onToggle: () => setPaneOpen(!paneOpen) } : undefined)}
      {(!narrow || open) && (
        <div ref={over} id={paneId ?? madeId} className={narrow ? styles.frameOver : styles.framePane}>
          {pane}
        </div>
      )}
      <main className={mainClassName ? `${styles.frameMain} ${mainClassName}` : styles.frameMain}>{children}</main>
    </>
  )
  const frameClass = [styles.frameLayout, narrow ? styles.frameNarrow : '', className ?? ''].filter(Boolean).join(' ')
  return root ? root({ className: frameClass, children: content }) : <div className={frameClass}>{content}</div>
}
