// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useCallback, useLayoutEffect, useMemo, useRef } from 'react'
import { ColumnsPanel, type ColumnsPanelProps, type TableColumnChoice, type TableResizing } from '@healdan/ui'
import type { ColumnLayoutState } from './columnLayouts'

/** What a Table takes so its columns resize, and Reset Columns puts them back */
export interface TableWidths {
  resizing: TableResizing
  onResetColumns: () => void
}

/** What a Table takes so its columns are chosen too */
export interface TableChoice extends TableWidths {
  choice: TableColumnChoice
}

/**
 * A layout's changes are made afresh at every render. These call the last ones, so they stay the same functions, and a
 * refetch draws the headings and the Columns panel as they were, the panel open and its focus where it was.
 */
function useSteady(layout: ColumnLayoutState) {
  const latest = useRef(layout)
  useLayoutEffect(() => {
    latest.current = layout
  })
  return {
    resized: useCallback((widths: Record<string, number>) => latest.current.resized(widths), []),
    resetWidth: useCallback((id: string) => latest.current.resetWidth(id), []),
    show: useCallback((id: string) => latest.current.show(id), []),
    hide: useCallback((id: string) => latest.current.hide(id), []),
    move: useCallback((id: string, to: number) => latest.current.move(id, to), []),
    reset: useCallback(() => latest.current.reset(), []),
  }
}

/** For a list whose columns are its own: only their widths are kept. Each prop stays the same object while nothing in it changes. */
export function useTableWidths(layout: ColumnLayoutState): TableWidths {
  const { resized, resetWidth, reset } = useSteady(layout)
  const { widths } = layout
  const resizing = useMemo<TableResizing>(() => ({ widths, onResizeEnd: resized, onReset: resetWidth }), [widths, resized, resetWidth])
  return { resizing, onResetColumns: reset }
}

/** The ids of the columns shown: the same array while the same columns show, as the layout works its list out afresh at every render */
export function useShownColumns(layout: ColumnLayoutState): string[] {
  const key = layout.shown.join(' ')
  return useMemo(() => key.split(' '), [key])
}

/**
 * For a list whose columns the person chooses, with its Columns panel. Each prop stays the same object while nothing in it
 * changes.
 *
 * @param shown the columns shown, from `useShownColumns`
 * @param names every column the list offers, by its heading, with its group in the panel's More Columns and its note there if it has them: the same array while they're the same
 * @param forLabel the panel's line under its title, such as "For Recent Documents"
 */
export function useTableChoice(layout: ColumnLayoutState, shown: string[], names: ColumnsPanelProps['offered'], forLabel: string): TableChoice {
  const { resized, resetWidth, show, hide, move, reset } = useSteady(layout)
  const { widths } = layout
  const resizing = useMemo<TableResizing>(() => ({ widths, onResizeEnd: resized, onReset: resetWidth }), [widths, resized, resetWidth])
  const choice = useMemo<TableColumnChoice>(
    () => ({
      onMove: move,
      onHide: hide,
      panel: <ColumnsPanel forLabel={forLabel} offered={names} shown={shown} onShow={show} onHide={hide} onMove={move} onReset={reset} />,
    }),
    [forLabel, names, shown, show, hide, move, reset],
  )
  return { resizing, choice, onResetColumns: reset }
}
