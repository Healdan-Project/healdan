// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useId, useRef, type ReactNode } from 'react'
import { t } from '@healdan/ui'
import { focusInto } from './narrow'
import styles from './SideRegion.module.css'

export interface SideRegionProps {
  /** What it shows, which names it and its divider */
  label: string
  /** In a narrow window: over the list, at the window's right edge, taking the focus as it opens */
  over: boolean
  /** A page's width rather than the details' and Filters' */
  wide?: boolean
  /** The divider at its edge, in a wide window, given the region's id and the divider's name */
  divider?: (props: { controls: string; 'aria-label': string; boxClassName: string }) => ReactNode
  children: ReactNode
}

/**
 * The region beside a list that every app draws its filters in, and the User app its details and reading pane too. Its
 * width is `--right-width` (or, `wide`, `--preview-width`), which whoever draws the divider sets. The caller decides
 * whether it's there: it isn't, in either kind of window, when it has nothing to show.
 */
export function SideRegion({ label, over, wide = false, divider, children }: SideRegionProps) {
  const region = useRef<HTMLElement>(null)
  const id = useId()
  useEffect(() => {
    if (!over) return
    focusInto(region.current)
    // What the region holds is drawn when its data comes, which can replace the control that has the focus: until then, and
    // for a second at most, the focus is taken again if it ends up on the page
    const timer = setInterval(() => {
      if (document.activeElement === document.body) focusInto(region.current)
    }, 100)
    const stop = setTimeout(() => clearInterval(timer), 1000)
    return () => {
      clearInterval(timer)
      clearTimeout(stop)
    }
  }, [over])
  const classes = [styles.sideRegion, over && styles.sideRegionOver, wide && styles.sideRegionWide].filter(Boolean).join(' ')
  return (
    <>
      {!over && divider?.({ controls: id, 'aria-label': t('frame.resize', { name: label }), boxClassName: styles.sideRegionDivider! })}
      <section ref={region} id={id} className={classes} aria-label={label}>
        {children}
      </section>
    </>
  )
}

/** What the region says over a list when it has nothing to show */
export function SideRegionEmpty({ children }: { children: ReactNode }) {
  return <p className={styles.sideRegionEmpty}>{children}</p>
}
