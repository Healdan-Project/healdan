// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createContext, useContext, useMemo, useRef, useState, type CSSProperties, type ReactNode, type RefObject } from 'react'
import { FiltersButton, FiltersPane, Splitter, t } from '@healdan/ui'
import type { Preferences } from '../preferences'
import { useLayerEsc, useNarrow } from './narrow'
import { SideRegion } from './SideRegion'
import { RIGHT, rightLimits, useWindowWidth, within } from './sideWidths'
import styles from './FiltersBeside.module.css'

/** The preference the pane's width is kept under (the app's preferences add its prefix), the User app's name for it */
const WIDTH = 'pane.right'

interface Kept {
  open: boolean
  setOpen: (open: boolean) => void
  /** The width the person chose, if any */
  width: number | undefined
  setWidth: (width: number | undefined) => void
  leftWidth: number
}

const Context = createContext<Kept | null>(null)

export interface FiltersProviderProps {
  /** The app's, which keep the pane's width in the browser */
  preferences: Preferences
  /** The app's left pane's width, which the pane leaves room for */
  leftWidth: number
  children: ReactNode
}

/**
 * Keeps, for an app whose lists have nothing but filters at their side (the User app's region has the details too, and is
 * its own), whether the Filters pane is open, so it stays open from one list to the next, and its width.
 */
export function FiltersProvider({ preferences, leftWidth, children }: FiltersProviderProps) {
  const [open, setOpen] = useState(false)
  const [width, keepWidth] = useState(() => preferences.readNumber(WIDTH))
  const value = useMemo<Kept>(
    () => ({
      open,
      setOpen,
      width,
      setWidth(next) {
        keepWidth(next)
        if (next === undefined) preferences.forget(WIDTH)
        else preferences.keepNumber(WIDTH, next)
      },
      leftWidth,
    }),
    [open, width, leftWidth, preferences],
  )
  return <Context.Provider value={value}>{children}</Context.Provider>
}

function useKept(): Kept {
  const kept = useContext(Context)
  if (!kept) throw new Error('A list with filters needs a FiltersProvider')
  return kept
}

/** A list's Filters pane, as the list's funnel and the pane itself use it */
export interface FiltersBesideState {
  open: boolean
  toggle: () => void
  /** Closes the pane, and gives the focus its close button had to the funnel */
  close: () => void
  /** The funnel's, which `FiltersFunnel` gives it */
  button: RefObject<HTMLButtonElement | null>
  /** Gives the funnel the focus, as when the last chip has gone */
  focusButton: () => void
}

/**
 * Whether the list's Filters pane is open. In a wide window that's kept for every list; in a narrow one the pane covers the
 * list, so it opens for this list alone, and Esc closes it.
 */
export function useFiltersBeside(): FiltersBesideState {
  const kept = useKept()
  const narrow = useNarrow()
  const [over, setOver] = useState(false)
  const button = useRef<HTMLButtonElement>(null)
  const open = narrow ? over : kept.open
  const setOpen = narrow ? setOver : kept.setOpen
  const focusButton = () => button.current?.focus()
  const close = () => {
    setOpen(false)
    focusButton()
  }
  useLayerEsc('region', narrow && over, close)
  return { open, toggle: () => setOpen(!open), close, button, focusButton }
}

/** The funnel that opens and closes a list's Filters pane, counting the filters in use */
export function FiltersFunnel({ filters, active }: { filters: FiltersBesideState; active: number }) {
  const { button, open, toggle } = filters
  return <FiltersButton ref={button} open={open} active={active} onPress={toggle} />
}

export interface FiltersBesideProps {
  filters: FiltersBesideState
  /** The pane's controls, each in a `FiltersGroup` */
  controls: ReactNode
  /** The list's page */
  children: ReactNode
}

/**
 * A list's page with its Filters pane beside it, from the top bar down, as the User app's are: in a wide window a divider
 * at the pane's edge resizes it, and in a narrow one the pane opens over the page.
 */
export function FiltersBeside({ filters, controls, children }: FiltersBesideProps) {
  const kept = useKept()
  const narrow = useNarrow()
  const limits = rightLimits(useWindowWidth(), kept.leftWidth)
  const width = within(kept.width ?? RIGHT.initial, limits)
  const element = useRef<HTMLDivElement>(null)
  return (
    <div ref={element} className={styles.filtersBeside} style={narrow ? undefined : ({ '--right-width': `${width}px` } as CSSProperties)}>
      <div className={styles.filtersBesidePage}>{children}</div>
      {filters.open && (
        <SideRegion
          label={t('filters.region')}
          over={narrow}
          divider={({ boxClassName, ...props }) => (
            <div className={boxClassName}>
              <Splitter
                {...props}
                pane="end"
                value={width}
                minValue={limits.min}
                maxValue={limits.max}
                // A drag sets the width on the element as it goes, so the list isn't drawn again until it ends
                onResize={(next) => element.current?.style.setProperty('--right-width', `${next}px`)}
                onResizeEnd={kept.setWidth}
                onReset={() => kept.setWidth(undefined)}
              />
            </div>
          )}
        >
          <FiltersPane onClose={filters.close}>{controls}</FiltersPane>
        </SideRegion>
      )}
    </div>
  )
}
