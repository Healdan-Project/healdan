// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useCallback, useMemo } from 'react'
import { useBrowserSort, type AddressSort } from '@healdan/shell'
import type { TableColumn, TableRow, TableSort } from '@healdan/ui'
import { t } from '../strings'
import { useListColumns as useSharedListColumns, type ChosenKind } from './columnLayouts'

export { useListWidths } from './columnLayouts'

/** A list whose columns the person chooses (@healdan/shell's useListColumns), its Columns panel saying which list it's for */
export function useListColumns<T extends TableRow>(kind: ChosenKind, offered: TableColumn<T>[]) {
  return useSharedListColumns(kind, offered, t('columns.for', { list: t(`admin.columns.kind.${kind}`) }))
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
