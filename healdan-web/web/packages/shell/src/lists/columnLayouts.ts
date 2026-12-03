// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import type { TableColumn, TableRow } from '@healdan/ui'
import type { Preferences } from '../preferences'
import { useShownColumns, useTableChoice, useTableWidths, type TableChoice, type TableWidths } from './useTableColumns'

// A column layout for each kind of list, kept in this browser: the ids of the columns shown, in order, and the widths in
// pixels of those resized. Both are kept as `columns.<kind>` under the app's own prefix, as JSON with a version. Each app
// names its kinds of list and their default columns; the rules here are every app's.

export interface ColumnLayout {
  /** The columns shown, in order; absent until the person has chosen columns, so the kind's defaults apply */
  shown?: string[]
  /** The widths in pixels of the columns resized */
  widths: Record<string, number>
}

/** A layout in use, and the changes the table's headings and the Columns panel make to it */
export interface ColumnLayoutState {
  shown: string[]
  widths: Record<string, number>
  resized(widths: Record<string, number>): void
  resetWidth(id: string): void
  show(id: string): void
  hide(id: string): void
  move(id: string, to: number): void
  reset(): void
}

export interface ColumnLayoutOptions<Kind extends string, Choosable extends Kind> {
  /** Where the app keeps its preferences */
  preferences: Preferences
  /**
   * The columns each kind whose columns are chosen starts with. The first is always shown and always first. A kind that
   * isn't here keeps its widths alone.
   */
  defaults: Record<Choosable, string[]>
  /** Changes the widths read for a kind, where a column's id has changed since they were kept */
  migrate?: (kind: Kind, widths: Record<string, number>) => void
}

const VERSION = 1

/** An app's column layouts: reading, keeping and forgetting one, and the hooks a list draws from */
export function createColumnLayouts<Kind extends string, Choosable extends Kind>({ preferences, defaults, migrate }: ColumnLayoutOptions<Kind, Choosable>) {
  const { readJson, keepJson, forget } = preferences

  /** The kind's default columns; undefined for a kind with none to choose */
  const defaultsOf = (kind: Kind): string[] | undefined => (Object.hasOwn(defaults, kind) ? (defaults as Record<string, string[]>)[kind] : undefined)

  const name = (kind: Kind) => `columns.${kind}`

  /** The layout kept for the kind, or one with no columns chosen and no widths when nothing usable is kept */
  function readLayout(kind: Kind): ColumnLayout {
    const none: ColumnLayout = { widths: {} }
    const value = readJson(name(kind))
    if (typeof value !== 'object' || value === null || Array.isArray(value)) return none
    const { v, shown, widths } = value as Record<string, unknown>
    if (v !== VERSION) return none
    if (shown !== undefined && !(Array.isArray(shown) && shown.every((id) => typeof id === 'string'))) return none
    if (typeof widths !== 'object' || widths === null || Array.isArray(widths)) return none
    const sizes = widths as Record<string, unknown>
    for (const id of Object.keys(sizes)) {
      const size = sizes[id]
      if (typeof size !== 'number' || !Number.isFinite(size) || size <= 0) return none
    }
    const kept = { ...(sizes as Record<string, number>) }
    migrate?.(kind, kept)
    return shown === undefined || defaultsOf(kind) === undefined ? { widths: kept } : { shown: [...(shown as string[])], widths: kept }
  }

  /** Keeps the layout for the kind, with `shown` only when it has one */
  function keepLayout(kind: Kind, layout: ColumnLayout): void {
    keepJson(name(kind), layout.shown === undefined ? { v: VERSION, widths: layout.widths } : { v: VERSION, shown: layout.shown, widths: layout.widths })
  }

  /** Forgets the layout kept for the kind, so its defaults come back */
  function forgetLayout(kind: Kind): void {
    forget(name(kind))
  }

  /** The ids to show, in order: the kind's first column first; unknown or unoffered ids dropped; the kind's defaults when `shown` is absent */
  function shownIds(kind: Kind, offered: string[], layout: ColumnLayout): string[] {
    const own = defaultsOf(kind)
    if (own === undefined) return offered
    const first = own[0] as string
    const ids = [first, ...(layout.shown ?? own).filter((id) => id !== first)]
    return ids.filter((id, at) => offered.includes(id) && ids.indexOf(id) === at)
  }

  /** The layout for a kind of list and the changes the table's headings and the Columns panel make to it */
  function useColumnLayout(
    kind: Kind,
    offered: string[],
  ): ColumnLayoutState {
    const [state, setState] = useState(() => ({ kind, layout: readLayout(kind) }))
    // Calls in one event see each other's changes, which the state alone wouldn't show them until the next render
    const latest = useRef(state)
    const offeredRef = useRef(offered)
    // As each render commits, before any later event: a change made just after the kind changed starts from the new kind's
    useLayoutEffect(() => {
      latest.current = state
      offeredRef.current = offered
    })
    let current = state
    if (state.kind !== kind) {
      // The kind changed: read its layout now, rather than draw the last kind's
      current = { kind, layout: readLayout(kind) }
      setState(current)
    }

    // Another tab changed the kind's layout: this one draws it too, so its next change starts from it and loses none of it.
    // The browser tells every tab but the one that made the change.
    useEffect(() => {
      const onStorage = (event: StorageEvent) => {
        if (event.key !== null && !event.key.endsWith(`.${name(kind)}`)) return
        latest.current = { kind, layout: readLayout(kind) }
        setState(latest.current)
      }
      window.addEventListener('storage', onStorage)
      return () => window.removeEventListener('storage', onStorage)
    }, [kind])

    const change = useCallback(
      (make: (layout: ColumnLayout) => ColumnLayout | undefined) => {
        const layout = latest.current.layout
        const next = make(layout)
        if (next === undefined) return
        keepLayout(kind, next)
        latest.current = { kind, layout: next }
        setState(latest.current)
      },
      [kind],
    )
    /** The kept columns, or the kind's defaults when none were chosen; undefined for a kind with none to choose */
    const base = (layout: ColumnLayout) => {
      const own = defaultsOf(kind)
      return own && (layout.shown ?? own)
    }
    /** The column that's always shown, and always first */
    const first = defaultsOf(kind)?.[0]

    return {
      shown: shownIds(kind, offered, current.layout),
      widths: current.layout.widths,
      resized: (widths) => change((layout) => ({ ...layout, widths: { ...layout.widths, ...widths } })),
      resetWidth: (id) =>
        change((layout) => {
          const rest = { ...layout.widths }
          delete rest[id]
          return { ...layout, widths: rest }
        }),
      show: (id) =>
        change((layout) => {
          const kept = base(layout)
          if (!kept || shownIds(kind, offeredRef.current, layout).includes(id) || kept.includes(id)) return undefined
          return { ...layout, shown: [...kept, id] }
        }),
      hide: (id) =>
        change((layout) => {
          const kept = base(layout)
          if (!kept || id === first || !kept.includes(id)) return undefined
          return { ...layout, shown: kept.filter((one) => one !== id) }
        }),
      move: (id, to) =>
        change((layout) => {
          const kept = base(layout)
          if (!kept || id === first) return undefined
          const list = shownIds(kind, offeredRef.current, layout)
          if (!list.includes(id)) return undefined
          const others = list.filter((one) => one !== id)
          const at = Math.min(Math.max(to, 1), others.length)
          const before = others[at - 1] as string
          const rest = kept.filter((one) => one !== id)
          const place = rest.indexOf(before) + 1
          const moved = [...rest.slice(0, place), id, ...rest.slice(place)]
          // A drag that ends where it began changes nothing, so the kind's defaults still apply
          if (moved.every((one, at) => one === kept[at])) return undefined
          return { ...layout, shown: moved }
        }),
      reset: () => {
        forgetLayout(kind)
        latest.current = { kind, layout: { widths: {} } }
        setState(latest.current)
      },
    }
  }

  /** For a list whose columns are its own: what its Table takes so they resize, the widths kept for the kind. Its columns are the same array at every render. */
  function useListWidths<T extends TableRow>(kind: Kind, columns: TableColumn<T>[]): TableWidths {
    const ids = useMemo(() => columns.map(({ id }) => id), [columns])
    return useTableWidths(useColumnLayout(kind, ids))
  }

  /**
   * For a list whose columns the person chooses: those shown, in their order, and what its Table takes for the rest. Its
   * first column is always shown, and always first.
   *
   * @param offered every column the list offers, the same array at every render
   * @param forLabel the panel's line under its title, such as "For Users"
   */
  function useListColumns<T extends TableRow>(kind: Choosable, offered: TableColumn<T>[], forLabel: string): TableChoice & { columns: TableColumn<T>[] } {
    const names = useMemo(() => offered.map(({ id, name }) => ({ id, name })), [offered])
    const ids = useMemo(() => offered.map(({ id }) => id), [offered])
    const layout = useColumnLayout(kind, ids)
    const shown = useShownColumns(layout)
    const columns = useMemo(() => shown.flatMap((id) => offered.find((column) => column.id === id) ?? []), [shown, offered])
    return { columns, ...useTableChoice(layout, shown, names, forLabel) }
  }

  return { readLayout, keepLayout, forgetLayout, shownIds, useColumnLayout, useListWidths, useListColumns }
}
