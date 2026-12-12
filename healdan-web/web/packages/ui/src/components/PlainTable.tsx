// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useLayoutEffect, type ReactNode, type Ref, type TableHTMLAttributes } from 'react'
import { useObjectRef } from 'react-aria'
import styles from './PlainTable.module.css'

export interface PlainTableProps extends TableHTMLAttributes<HTMLTableElement> {
  ref?: Ref<HTMLTableElement>
  /** Space above and below each cell: `compact` (the default) or `roomy` */
  density?: 'compact' | 'roomy'
  /** Space at both sides of each cell, for a table inside an edge of its own; else the cells are flush at the start */
  inset?: boolean
  /** Where a cell's content sits in its row: `middle` (the default), or `top` for rows whose cells wrap */
  verticalAlign?: 'middle' | 'top'
  /**
   * How a cell's text wraps: `words`, the browser's own (the default); `never`, every cell on one line; `headings`, only
   * the headings wrap; `anywhere`, a data cell's long text breaks even inside a word
   */
  wrap?: 'words' | 'never' | 'headings' | 'anywhere'
  /** The headings' weight: `bold` (the default) or `medium` */
  headings?: 'bold' | 'medium'
}

const WRAPS = { words: undefined, never: styles.plainTableNever, headings: styles.plainTableHeadings, anywhere: styles.plainTableAnywhere }

/**
 * A plain `<table>` (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md §3.2): a short list drawn
 * whole, with a line under each row and its headings small and secondary, as the Admin app's tabs and the User app's
 * devices have. The place writes its rows, and may add a class of its own for its columns. A long list that scrolls,
 * sorts or selects is `Table`.
 */
export function PlainTable({ density = 'compact', inset = false, verticalAlign = 'middle', wrap = 'words', headings = 'bold', className, ...props }: PlainTableProps) {
  const classes = [
    styles.plainTable,
    density === 'roomy' && styles.plainTableRoomy,
    inset && styles.plainTableInset,
    verticalAlign === 'top' && styles.plainTableTop,
    WRAPS[wrap],
    headings === 'medium' && styles.plainTableMediumHeadings,
    className,
  ]
  return <table {...props} className={classes.filter(Boolean).join(' ')} />
}

/**
 * While the box is narrower than what it holds, so it scrolls sideways, a Tab stop of its own, which the arrow keys then
 * scroll (WCAG 2.1.1), and a region named `name`, so a screen reader says what the stop is; none otherwise. Set on the
 * element, which React draws with no tabindex, role or name, as it's what the browser has laid out.
 */
function markStop(box: HTMLElement, name: string) {
  if (box.scrollWidth > box.clientWidth) {
    box.tabIndex = 0
    box.setAttribute('role', 'region')
    box.setAttribute('aria-label', name)
  } else {
    box.removeAttribute('tabindex')
    box.removeAttribute('role')
    box.removeAttribute('aria-label')
  }
}

export interface TableBoxProps {
  /**
   * The name of the region the box is while it scrolls sideways, as the Search Index's tables at 768 pixels: given, the
   * box is then a Tab stop too (markStop), looked at after each render, as rows come and go, and whenever its size or the
   * table's changes, as its width follows the window's. It must be unique among the page's regions.
   */
  name?: string
  /** Framed, as in a dialog: an edge round it, at most half the window high, its headings kept in view as it scrolls */
  framed?: boolean
  className?: string
  ref?: Ref<HTMLDivElement>
  children: ReactNode
}

/** The box a PlainTable scrolls sideways in when the window is narrower than it, so the page never does */
export function TableBox({ name, framed = false, className, ref, children }: TableBoxProps) {
  const box = useObjectRef(ref)
  useLayoutEffect(() => {
    if (name !== undefined && box.current) markStop(box.current, name)
  })
  useLayoutEffect(() => {
    const element = box.current
    if (name === undefined || element === null || typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(() => markStop(element, name))
    observer.observe(element)
    // And what it holds: a box at the window's width keeps its size as the table in it widens
    if (element.firstElementChild) observer.observe(element.firstElementChild)
    return () => observer.disconnect()
  }, [box, name])
  return (
    <div ref={box} className={[styles.plainTableBox, framed && styles.plainTableBoxFramed, className].filter(Boolean).join(' ')}>
      {children}
    </div>
  )
}
