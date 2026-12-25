// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useId, useMemo, useRef } from 'react'
import { ApiError } from '@healdan/api'
import type { PropertyColumn } from '@healdan/shell'
import { folderIcon, Icon, Menu, MenuItem, t, Table, type TableSort } from '@healdan/ui'
import { FilterChips } from '../filters/FilterChips'
import { FiltersButton } from '../filters/FiltersButton'
import { FiltersPanel } from '../filters/FiltersPanel'
import { useAuthorNames } from '../filters/useAuthorNames'
import { useFacets, useUnfilteredDocuments } from '../filters/useFacets'
import { useFilters } from '../filters/useFilters'
import { useMatterNames } from '../filters/useMatterNames'
import { usePeopleNames } from '../filters/usePeopleNames'
import { usePropertyRows } from '../filters/usePropertyRows'
import { ErrorPanel } from '../frame/ErrorPanel'
import { RightRegionView, useRegionKind, useRightRegion } from '../frame/RightRegion'
import { useFolder } from '../queries'
import { FavoriteStar } from '../actions/FavoriteStar'
import { movingFolder } from '../actions/folders'
import { SelectionActions } from '../actions/SelectionActions'
import { useOpenKey } from '../actions/useOpenKey'
import { placeOf } from '../filing/dropTargets'
import { FolderChangeItems, PermissionsItems, ZipItem } from '../menus/ContextMenus'
import { NewFolderButton } from '../organising/NewFolder'
import { useOrganising } from '../organising/OrganisingProvider'
import { FolderName } from '../organising/RenameField'
import { useOrganisingTable } from '../organising/useOrganisingTable'
import { useFiling } from '../filing/FilingProvider'
import { UploadButton } from '../filing/UploadButton'
import { useDropZone } from '../filing/useDropZone'
import filingStyles from '../filing/filing.module.css'
import { Breadcrumb } from './Breadcrumb'
import { DetailsPanel } from '../details/DetailsPanel'
import { QuickLook } from '../preview/QuickLook'
import { ReadingPane } from '../preview/ReadingPane'
import { documentsOf, usePreviewKey } from '../preview/usePreviewKey'
import { NotFound } from './NotFound'
import { Toolbar, type ListCount } from './Toolbar'
import { rowOf } from './listColumns'
import { isUnofferedSort } from './propertyColumns'
import { useAllPropertyColumns } from './useAllPropertyColumns'
import { addressDirection, classLayout, useDocumentListColumns } from './useListColumns'
import { useRowSelection } from './useRowSelection'
import { childKey, isPropertySort, isSortColumn, useListing, type Listing, type ListingOrder, type ListSort } from './useListing'
import styles from './views.module.css'

// One array for every render, so what is made from it is made once
const NO_PROPERTIES: PropertyColumn[] = []

export interface FolderViewProps {
  folderId: number
  sort?: ListSort
  order?: ListingOrder
}

// /folders/{id}: a folder, a search folder or a matter's top level (spec section 6.1), with Filters or the selected
// document's details beside it. Tasks 14, 16 and 19 add the details, the preview and filing by drop to it.
export function FolderView({ folderId, sort, order }: FolderViewProps) {
  const folder = useFolder(folderId)
  const view = folder.data
  const store = view?.kind === 'store'
  const searchFolder = view?.kind === 'searchFolder'
  const asked = sort && { column: sort, direction: addressDirection(sort, order) }
  // The folder and its list are asked for at once: the list doesn't wait for the folder. But while the address holds a filter
  // by a property, everything that takes the filters waits (`waiting`), as only the folder says which it offers. A search
  // folder offers none: the server ignores a filter by a property there.
  const offered = view && ((searchFolder ? undefined : view.propertyColumns) ?? NO_PROPERTIES)
  const { filters, active, waiting, change, remove, clear, clears } = useFilters(offered)
  const listing = useListing({ folderId, sort: asked, filters, enabled: !store && !waiting, searchFolder })
  const region = useRightRegion()
  const funnel = useRef<HTMLButtonElement>(null)
  const filtersOpen = region.show === 'filters'
  const { rows: propertyRows, openProperties } = usePropertyRows({ columns: offered ?? NO_PROPERTIES, known: offered !== undefined, filters, region })
  // The options' counts only while the panel shows them; "of 7" only while a filter leaves some out
  const facets = useFacets({ folderId, filters, openProperties, enabled: filtersOpen && !store && !waiting })
  const unfiltered = useUnfilteredDocuments({ folderId, enabled: active > 0 && !store && !waiting })
  const navigate = useNavigate()
  const headingId = useId()
  const { selected, selection, change: changeSelection } = useRowSelection(listing.rows)
  const { startRename } = useOrganising()
  const organising = useOrganisingTable(listing.rows, selection, changeSelection)
  // What was just filed flashes in the list, and the row the files are over is lit
  const { fresh } = useFiling()
  const place = useMemo(() => (view ? placeOf(view) : { id: folderId, kind: 'store' as const, matterId: null }), [view, folderId])
  // By key, as a drag asks at every dragover which row it is over
  const byKey = useMemo(() => new Map(listing.rows.map((item) => [childKey(item), item])), [listing.rows])
  const zone = useDropZone(place, (key) => {
    const found = byKey.get(key)
    if (found?.type === 'document') return { document: found }
    return found?.type === 'folder' ? { place: placeOf(found) } : undefined
  })
  // The rows are made once for each listing; a flash or a drag over a row changes only that row, so the others keep the
  // object the Table drew them from and aren't drawn again
  const listed = useMemo(() => listing.rows.map(rowOf), [listing.rows])
  const rows = useMemo(
    () =>
      fresh.size === 0 && zone.overRow === undefined
        ? listed
        : listed.map((row) => {
            const flash = row.item.type === 'document' && fresh.has(row.item.docNumber)
            const dropping = zone.overRow === row.id
            return flash || dropping ? { ...row, flash, dropping } : row
          }),
    [listed, fresh, zone.overRow],
  )
  const documents = useMemo(() => documentsOf(listing.rows), [listing.rows])
  const preview = usePreviewKey(changeSelection)
  const openDocument = useOpenKey(documents, changeSelection)
  // A folder's layout, its Class's where the Class has one (columns by Class spec §6), or beside the reading pane the one
  // every list there has (spec 4.8). The server sorts the list, so only by the columns it sorts by yet
  const beside = useRegionKind({ preview: !store, details: selected !== undefined }) === 'preview'
  // A search folder's documents come from anywhere, so its columns are every property, asked for once it's known to be one
  const every = useAllPropertyColumns(searchFolder)
  const properties = searchFolder ? every : view?.propertyColumns
  const own = searchFolder ? undefined : classLayout(view?.listColumns, properties)
  const { columns, resizing, choice, onResetColumns } = useDocumentListColumns('folder', { beside, serverSorted: true, own, properties })
  const authors = useAuthorNames(listing.rows, facets.data)
  const { clients, matters } = useMatterNames(listing.rows, facets.data)
  const people = usePeopleNames(listing.rows, facets.data)

  if (folder.isError) {
    if (folder.error instanceof ApiError && folder.error.status === 404) return <NotFound />
    return (
      <section className={styles.view}>
        <ErrorPanel error={folder.error} onRetry={() => void folder.refetch()} />
      </section>
    )
  }
  if (!view)
    return (
      <section className={styles.view}>
        <p className={styles.empty}>{t('common.loading')}</p>
      </section>
    )

  // The server's own order is by title, but for a search folder's, newest change first, which no column shows.
  // Nor does one show for a property the folder doesn't offer, as in an old link: the server answers its usual order.
  const shown: TableSort | undefined = isUnofferedSort(sort, properties) ? undefined : asked ?? (searchFolder ? undefined : { column: 'title', direction: 'ascending' })

  function sortBy(next: TableSort) {
    if (!isSortColumn(next.column) && !isPropertySort(next.column)) return
    const column = next.column
    void navigate({
      to: '/folders/$id',
      params: { id: String(folderId) },
      search: (prev) => ({ ...prev, sort: column, order: next.direction === 'descending' ? 'desc' : 'asc' }),
      replace: true,
    })
  }

  // A folder opens; a document opens in its app (or downloads, if the helper doesn't open its kind), and is selected
  function open(key: string) {
    if (key.startsWith('f')) void navigate({ to: '/folders/$id', params: { id: key.slice(1) } })
    else openDocument(key)
  }

  const selectedRow = selected === undefined ? undefined : listing.rows.find((item) => item.type === 'document' && item.docNumber === selected)

  function toggleFilters() {
    if (filtersOpen) region.close()
    else region.open('filters')
  }

  return (
    <section className={styles.withRegion} aria-labelledby={headingId}>
      <div className={`${styles.view} ${styles.folder} ${filingStyles.zone}`} data-dropping={zone.dropping || undefined} {...zone.props}>
        <Breadcrumb folder={view} />
        <div className={styles.heading}>
          <h1 id={headingId} className={styles.title}>
            {/* The folder's kind: a folder, a search folder, or a matter's briefcase (web polish spec 4.3) */}
            <Icon {...folderIcon(view.kind)} size={22} />
            <FolderName folder={view} place="heading" />
          </h1>
          {/* A matter goes in My Matters (the + in the left pane), not in Favorites */}
          {view.kind !== 'matter' && !store && <FavoriteStar what={{ folderId }} add={t('favorites.add')} remove={t('favorites.remove')} />}
          {/* Rename is greyed out where the server says it can't be done: a matter's own folder, a top-level folder for someone who isn't an admin. Move To… and Delete aren't offered for a matter's own folder at all */}
          {!store && (
            <span data-rename-menu={`f${view.id}`}>
              <Menu variant="quiet" icon="dots" aria-label={t('folder.more', { name: view.name })}>
                <MenuItem id="rename" icon="edit" isDisabled={!view.canRename} onAction={() => startRename(`f${view.id}`, 'heading')}>
                  {t('rename.menu')}
                </MenuItem>
                {/* A matter's own folder can't be moved, copied or deleted here, but can be downloaded whole */}
                {view.kind === 'matter' ? <ZipItem items={{ documents: [], folders: [movingFolder(view)] }} /> : <FolderChangeItems folder={view} />}
                <PermissionsItems folder={view} />
              </Menu>
            </span>
          )}
        </div>
        {store ? (
          <p>{t('problems.not-browsable')}</p>
        ) : listing.isError ? (
          <ErrorPanel error={listing.error} onRetry={listing.refetch} />
        ) : (
          <>
            <Toolbar
              label={t('folder.actions')}
              count={listing.isStale ? undefined : countOf(listing, active > 0, unfiltered)}
              end={<FiltersButton ref={funnel} open={filtersOpen} active={active} onPress={toggleFilters} />}
            >
              <UploadButton place={place} />
              <NewFolderButton place={place} />
              <span className={styles.separator} aria-hidden="true" />
              <SelectionActions document={selectedRow?.type === 'document' ? selectedRow : undefined} selected={organising.selected} folders={organising.folders} />
            </Toolbar>
            <FilterChips filters={filters} authors={authors} clients={clients} matters={matters} columns={offered} people={people} onRemove={remove} onClear={clear} onEmpty={() => funnel.current?.focus()} />
            <Table
              aria-labelledby={headingId}
              columns={columns}
              rows={rows}
              sort={shown}
              onSort={sortBy}
              resizing={resizing}
              choice={choice}
              onResetColumns={onResetColumns}
              selectionMode="multiple"
              selection={selection}
              onSelectionChange={changeSelection}
              onOpen={open}
              onPreview={preview}
              {...organising.tableProps}
              contextMenu={organising.contextMenu}
              loadMore={listing.loadMore}
              isLoadingMore={listing.isLoadingMore}
              total={listing.total}
              empty={listing.isPending ? t('common.loading') : active > 0 ? t('filters.empty') : t('folder.empty')}
              busy={listing.isStale}
            />
          </>
        )}
      </div>
      {!store && (
        <RightRegionView
          filters={
            <FiltersPanel
              filters={filters}
              facets={facets.data}
              unavailable={facets.isError}
              busy={facets.isPlaceholderData}
              context="folder"
              properties={{ ...propertyRows, people, clears }}
              onChange={change}
              onClose={() => {
                region.close()
                // The panel's close button goes with it; the funnel is where focus belongs.
                funnel.current?.focus()
              }}
            />
          }
          details={selected !== undefined && <DetailsPanel key={selected} docNumber={selected} row={selectedRow?.type === 'document' ? selectedRow : undefined} onGone={() => changeSelection(new Set())} />}
          preview={<ReadingPane docNumber={selected} row={selectedRow?.type === 'document' ? selectedRow : undefined} />}
        />
      )}
      <QuickLook documents={documents} total={listing.documents} loadMore={listing.loadMore} />
    </section>
  )
}

/**
 * What the count says: all the documents, or, with filters in use, how many pass of how many there are. Where a search
 * folder has more than it lists, those are the newest, which the count says even when it can't say how many they are.
 */
function countOf({ documents, more }: Pick<Listing, 'documents' | 'more'>, filtered: boolean, unfiltered: { data?: number; isError: boolean }): ListCount | undefined {
  if (documents === undefined) return undefined
  if (!filtered) return { documents, more }
  // Nothing says "3 of ?" while the other count comes; if it never does, the count is the filtered one alone
  if (unfiltered.data === undefined) {
    if (!unfiltered.isError) return undefined
    return more ? { ofNewest: documents } : { documents }
  }
  return { documents, of: unfiltered.data, more }
}

