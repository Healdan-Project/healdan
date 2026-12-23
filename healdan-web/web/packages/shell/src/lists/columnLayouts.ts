// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import type { TableColumn, TableRow } from '@healdan/ui'
import type { Preferences } from '../preferences'
import { useShownColumns, useTableChoice, useTableWidths, type TableChoice, type TableWidths } from './useTableColumns'

// A column layout for each kind of list, kept in this browser: the ids of the columns shown, in order, and the widths in
// pixels of those resized. Both are kept as `columns.<kind>` under the app's own prefix, as JSON with a version. Each app
// names its kinds of list and their default columns; the rules here are every app's. A list can also have a layout of its
// own within its kind, such as a folder's for its Class, kept as `columns.<kind>.<name>`, with defaults of its own.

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

/**
 * A layout of a list's own within its kind, such as a folder list's for the folder's Class: kept apart from the kind's, as
 * `columns.<kind>.<name>`, and starting with its own defaults in place of the kind's
 */
export interface OwnLayout {
  /** The name it's kept under, after the kind's: one for each own layout, such as a Class's URI-encoded word */
  name: string
  /** The columns it starts with: never empty, the first always shown and always first */
  defaults: string[]
}

const VERSION = 1

/** An app's column layouts: reading, keeping and forgetting one, and the hooks a list draws from */
export function createColumnLayouts<Kind extends string, Choosable extends Kind>({ preferences, defaults, migrate }: ColumnLayoutOptions<Kind, Choosable>) {
  const { readJson, keepJson, forget } = preferences

  /** The kind's default columns; undefined for a kind with none to choose */
  const defaultsOf = (kind: Kind): string[] | undefined => (Object.hasOwn(defaults, kind) ? (defaults as Record<string, string[]>)[kind] : undefined)

  /** The defaults in use: the own layout's, or the kind's */
  const defaultsFor = (kind: Kind, own?: OwnLayout): string[] | undefined => (own ? own.defaults : defaultsOf(kind))

  const name = (kind: Kind, own?: OwnLayout) => (own ? `columns.${kind}.${own.name}` : `columns.${kind}`)

  /** The layout kept for the kind, or its own layout, or one with no columns chosen and no widths when nothing usable is kept */
  function readLayout(kind: Kind, own?: OwnLayout): ColumnLayout {
    const none: ColumnLayout = { widths: {} }
    const value = readJson(name(kind, own))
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
    return shown === undefined || defaultsFor(kind, own) === undefined ? { widths: kept } : { shown: [...(shown as string[])], widths: kept }
  }

  /** Keeps the layout for the kind, or as its own layout, with `shown` only when it has one */
  function keepLayout(kind: Kind, layout: ColumnLayout, own?: OwnLayout): void {
    keepJson(name(kind, own), layout.shown === undefined ? { v: VERSION, widths: layout.widths } : { v: VERSION, shown: layout.shown, widths: layout.widths })
  }

  /** Forgets the layout kept for the kind, or its own layout alone, so its defaults come back */
  function forgetLayout(kind: Kind, own?: OwnLayout): void {
    forget(name(kind, own))
  }

  /**
   * The ids to show, in order: the defaults' first column first; unknown or unoffered ids dropped; the defaults (the own
   * layout's, or the kind's) when `shown` is absent
   */
  function shownIds(kind: Kind, offered: string[], layout: ColumnLayout, own?: OwnLayout): string[] {
    const defaults = defaultsFor(kind, own)
    if (defaults === undefined) return offered
    const first = defaults[0] as string
    const ids = [first, ...(layout.shown ?? defaults).filter((id) => id !== first)]
    return ids.filter((id, at) => offered.includes(id) && ids.indexOf(id) === at)
  }

  /**
   * The layout for a kind of list, or its own layout within the kind, and the changes the table's headings and the Columns
   * panel make to it. An own layout is compared by its name and defaults, so one made again at each render changes nothing.
   */
  function useColumnLayout(kind: Kind, offered: string[], own?: OwnLayout): ColumnLayoutState {
    const ownKey = own && `${own.name}\n${own.defaults.join('\n')}`
    // eslint-disable-next-line react-hooks/exhaustive-deps -- own is compared by its name and defaults, ownKey
    const steady = useMemo(() => own, [ownKey])
    // The name it's kept under: the kind's, or the own layout's within it
    const storage = name(kind, steady)
    const [state, setState] = useState(() => ({ storage, layout: readLayout(kind, steady) }))
    // Calls in one event see each other's changes, which the state alone wouldn't show them until the next render
    const latest = useRef(state)
    const offeredRef = useRef(offered)
    // As each render commits, before any later event: a change made just after the layout in use changed starts from the new one's
    useLayoutEffect(() => {
      latest.current = state
      offeredRef.current = offered
    })
    let current = state
    if (state.storage !== storage) {
      // The kind or the own layout changed: read the one now in use, rather than draw the last one
      current = { storage, layout: readLayout(kind, steady) }
      setState(current)
    }

    // Another tab changed the layout in use: this one draws it too, so its next change starts from it and loses none of it.
    // The browser tells every tab but the one that made the change. The kind's layout and an own one within it are apart:
    // neither name ends with the other's. Another own name that ends as this one does (a Class's word can hold dots) only
    // reads the layout in use again, which changes nothing.
    useEffect(() => {
      const onStorage = (event: StorageEvent) => {
        if (event.key !== null && !event.key.endsWith(`.${name(kind, steady)}`)) return
        latest.current = { storage: name(kind, steady), layout: readLayout(kind, steady) }
        setState(latest.current)
      }
      window.addEventListener('storage', onStorage)
      return () => window.removeEventListener('storage', onStorage)
    }, [kind, steady])

    const change = useCallback(
      (make: (layout: ColumnLayout) => ColumnLayout | undefined) => {
        const layout = latest.current.layout
        const next = make(layout)
        if (next === undefined) return
        keepLayout(kind, next, steady)
        latest.current = { storage: name(kind, steady), layout: next }
        setState(latest.current)
      },
      [kind, steady],
    )
    /** The kept columns, or the defaults when none were chosen; undefined for a kind with none to choose */
    const base = (layout: ColumnLayout) => {
      const defaults = defaultsFor(kind, steady)
      return defaults && (layout.shown ?? defaults)
    }
    /** The column that's always shown, and always first */
    const first = defaultsFor(kind, steady)?.[0]
    // The same array while nothing it's made from changes
    const shown = useMemo(() => shownIds(kind, offered, current.layout, steady), [kind, offered, current.layout, steady])

    return {
      shown,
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
          if (!kept || shownIds(kind, offeredRef.current, layout, steady).includes(id) || kept.includes(id)) return undefined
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
          const list = shownIds(kind, offeredRef.current, layout, steady)
          if (!list.includes(id)) return undefined
          const others = list.filter((one) => one !== id)
          const at = Math.min(Math.max(to, 1), others.length)
          const before = others[at - 1] as string
          const rest = kept.filter((one) => one !== id)
          const place = rest.indexOf(before) + 1
          const moved = [...rest.slice(0, place), id, ...rest.slice(place)]
          // A drag that ends where it began changes nothing, so the defaults still apply
          if (moved.every((one, at) => one === kept[at])) return undefined
          return { ...layout, shown: moved }
        }),
      reset: () => {
        forgetLayout(kind, steady)
        latest.current = { storage, layout: { widths: {} } }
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
