// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useCallback, useMemo } from 'react'
import type { components } from '@healdan/api'
import { directionOf, sortSearch, useBrowserSort as useSharedBrowserSort, useShownColumns, useTableChoice, type AddressSort, type OwnLayout } from '@healdan/shell'
import { t, type TableColumn, type TableColumnChoice, type TableResizing, type TableRow, type TableSort } from '@healdan/ui'
import { useColumnLayout, useListWidths as useSharedListWidths, type DocumentListKind, type ListKind } from './columnLayouts'
import { columnsFor, documentColumns, offeredFor, type ListRow } from './listColumns'
import { propertyColumn, type PropertyColumn } from './propertyColumns'
import { isPropertySort, type ListingOrder } from './useListing'

export type { AddressSort } from '@healdan/shell'

/** A list of documents' own kind: `beside` is a layout every list of documents uses beside the reading pane, not a list */
export type OwnDocumentListKind = Exclude<DocumentListKind, 'beside'>

/** A folder list's layout for its Class is kept as `columns.folder.class.<the Class's word, URI-encoded>` */
const CLASS = 'class.'

/**
 * The layout a folder's Class gives its list (columns by Class spec §6), from the folder's answer: none when the folder
 * has no Class, its Class has no layout, or no column in it is one this app offers; else the Class's columns, Title first,
 * kept under a name for the Class. `properties` are the folder's `propertyColumns`, offered beside the built-in ones.
 * The Class's word is URI-encoded in the name, so any word keeps and two never share a name.
 */
export function classLayout(listColumns: components['schemas']['FolderView']['listColumns'] | null, properties: readonly PropertyColumn[] = []): OwnLayout | undefined {
  const docClass = listColumns?.docClass
  const columns = listColumns?.columns
  if (docClass === null || docClass === undefined || columns === null || columns === undefined) return undefined
  // A column the server knows and this app doesn't, as from a later release, is dropped
  const offered = [...offeredFor('folder'), ...properties.map(({ id }) => id)]
  const known = columns.filter((id, at) => offered.includes(id) && columns.indexOf(id) === at)
  if (known.length === 0) return undefined
  return { name: CLASS + encodeURIComponent(docClass), defaults: ['title', ...known.filter((id) => id !== 'title')] }
}

/** The Class's word a `classLayout` was made for */
const classOf = (own: OwnLayout) => decodeURIComponent(own.name.slice(CLASS.length))

/** What a Table of documents takes for its columns: which show, their widths, and the person's changes to them */
export interface DocumentListColumns {
  columns: TableColumn<ListRow>[]
  resizing: TableResizing
  choice: TableColumnChoice
  onResetColumns: () => void
}

/** What a Table that isn't of documents takes for its columns: they're its own, and only their widths are kept */
export interface ListWidths<T extends TableRow> {
  /** The columns as given: the Table draws each at its kept width, through `resizing` */
  columns: TableColumn<T>[]
  resizing: TableResizing
  onResetColumns: () => void
}

/**
 * A list of documents' columns (spec 4.5, 4.8): the layout of its kind, or beside the reading pane the one layout of every
 * list there, `beside`, which skips a column this list doesn't offer. Resizing, hiding, moving and resetting change only
 * the layout in use. Each prop the Table takes stays the same object while nothing in it changes, so a refetch draws the
 * headings and the Columns panel as they were, the panel open and its focus where it was.
 *
 * @param serverSorted a paged list, which the server sorts: only the columns it sorts by (`SERVER_SORTS`) sort
 * @param properties the custom properties the list offers, after the built-in columns under a heading of their own: a folder's
 *   `propertyColumns`, or every one (`useAllPropertyColumns`), of which one limited to Classes names them in the panel
 * @param own a folder's layout for its Class (`classLayout`), in place of the kind's; not beside the reading pane
 */
export function useDocumentListColumns(
  kind: OwnDocumentListKind,
  { beside, serverSorted, own, properties }: { beside: boolean; serverSorted: boolean; own?: OwnLayout; properties?: PropertyColumn[] },
): DocumentListColumns {
  const ofProperties = useMemo(() => (properties ?? []).map(propertyColumn), [properties])
  const offered = useMemo(() => [...offeredFor(kind), ...ofProperties.map(({ id }) => id)], [kind, ofProperties])
  // Both, at every render, as hooks can't be called by turns
  const listLayout = useColumnLayout(kind, offered, own)
  const besidePane = useColumnLayout('beside', offered)
  const layout = beside ? besidePane : listLayout
  const shown = useShownColumns(layout)
  // Matter's heading is the firm's word, which can come after the list first draws (setLabels): the columns are made again then
  const matterWord = t('list.matter')
  // eslint-disable-next-line react-hooks/exhaustive-deps -- matterWord is read inside columnsFor, through Matter's name
  const columns = useMemo(() => columnsFor(kind, shown, serverSorted, ofProperties), [kind, shown, serverSorted, ofProperties, matterWord])
  // The panel names every column the list offers by its heading
  const names = useMemo(
    () => [
      ...columnsFor(kind, offeredFor(kind), false).map(({ id, name }) => ({ id, name })),
      ...(properties ?? []).map(({ id, label, classes }) => ({ id, name: label, group: t('columns.properties'), ...(classes && { note: classes.join(', ') }) })),
    ],
    // eslint-disable-next-line react-hooks/exhaustive-deps -- as above
    [kind, properties, matterWord],
  )

  const list = beside ? t('columns.kind.beside') : own ? t('columns.kind.folderOfClass', { class: classOf(own) }) : t(`columns.kind.${kind}`)
  const forLabel = t('columns.for', { list })
  return { columns, ...useTableChoice(layout, shown, names, forLabel) }
}

/**
 * A list's columns that aren't of documents (spec 4.8): they keep their order and the list's own, and only the widths of
 * those resized are kept, for the kind. Each prop stays the same object while nothing in it changes, as for documents.
 */
export function useListWidths<T extends TableRow>(kind: ListKind, columns: TableColumn<T>[]): ListWidths<T> {
  return { columns, ...useSharedListWidths(kind, columns) }
}

/**
 * A route's `validateSearch` for a list of documents the browser sorts: a sort only by a column one of its lists has (`ids`),
 * or by a custom property, by its form alone, as only the list's own request says which are offered
 */
export function documentSortSearch(search: Record<string, unknown>, ids: readonly string[]): AddressSort {
  return sortSearch(search, isPropertySort(search.sort) ? [search.sort] : ids)
}

const newestFirst = (column: string) => Object.hasOwn(documentColumns, column) && documentColumns[column]!.newestFirst === true

/**
 * The direction of a sort the address names: its order, or with none the column's first sort, as a click's is (a date's
 * newest first). A property's with no order is ascending, as the server takes it: its type comes only with the
 * columns, which the list doesn't wait for, and a click always gives an order.
 */
export function addressDirection(column: string, order: ListingOrder | undefined): TableSort['direction'] {
  return directionOf(order, newestFirst(column))
}

/**
 * The sort of a list the server sends whole, which the browser sorts (spec 4.2): the address's, when it names one of the
 * list's columns (`ids`), else the list's own order (`own`), which is a column too, its arrow showing. Choosing the list's
 * own order again leaves the address without one, so a link from the left pane, which has none, opens the list in its own
 * order. Each sort replaces the address, as a search's does, so Back leaves the list.
 */
export function useBrowserSort(ids: readonly string[], own: TableSort, address: AddressSort): { sort: TableSort; onSort: (sort: TableSort) => void } {
  const navigate = useNavigate()
  const keep = useCallback((kept: AddressSort) => void navigate({ to: '.', replace: true, search: (prev) => ({ ...prev, ...kept }) }), [navigate])
  return useSharedBrowserSort({ ids, own, address, newestFirst, keep })
}
