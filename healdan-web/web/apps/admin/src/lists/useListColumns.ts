// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useCallback, useMemo } from 'react'
import { useBrowserSort, useShownColumns, useTableChoice, useTableWidths, type AddressSort, type TableChoice, type TableWidths } from '@healdan/shell'
import type { TableColumn, TableRow, TableSort } from '@healdan/ui'
import { t } from '../strings'
import { useColumnLayout, type ChosenKind, type ListKind } from './columnLayouts'

/** A list whose columns are its own: what its Table takes so they resize, the widths kept for the kind. Its columns are the same array at every render. */
export function useListWidths<T extends TableRow>(kind: ListKind, columns: TableColumn<T>[]): TableWidths {
  const ids = useMemo(() => columns.map(({ id }) => id), [columns])
  return useTableWidths(useColumnLayout(kind, ids))
}

/**
 * A list whose columns the person chooses: those shown, in their order, and what its Table takes for the rest. Its first
 * column is always shown, and always first.
 *
 * @param offered every column the list offers, the same array at every render
 */
export function useListColumns<T extends TableRow>(kind: ChosenKind, offered: TableColumn<T>[]): TableChoice & { columns: TableColumn<T>[] } {
  const names = useMemo(() => offered.map(({ id, name }) => ({ id, name })), [offered])
  const ids = useMemo(() => offered.map(({ id }) => id), [offered])
  const layout = useColumnLayout(kind, ids)
  const shown = useShownColumns(layout)
  const columns = useMemo(() => shown.flatMap((id) => offered.find((column) => column.id === id) ?? []), [shown, offered])
  const choice = useTableChoice(layout, shown, names, t('columns.for', { list: t(`admin.columns.kind.${kind}`) }))
  return { columns, ...choice }
}

const isNewestFirst = (columns: TableColumn<never>[], id: string) => columns.some((column) => column.id === id && column.newestFirst === true)

/**
 * The sort of a list the server sends whole: the address's, else the list's own order (`own`), or with none the server's,
 * which no column shows. Each sort replaces the address, so Back leaves the list.
 */
export function useListSort<T extends TableRow>(columns: TableColumn<T>[], own: TableSort | undefined, address: AddressSort) {
  const navigate = useNavigate()
  const ids = useMemo(() => columns.map(({ id }) => id), [columns])
  const newestFirst = useCallback((id: string) => isNewestFirst(columns as TableColumn<never>[], id), [columns])
  const keep = useCallback((kept: AddressSort) => void navigate({ to: '.', replace: true, search: (prev) => ({ ...prev, ...kept }) }), [navigate])
  return useBrowserSort({ ids, own, address, newestFirst, keep })
}
