// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link, useNavigate } from '@tanstack/react-router'
import { useMemo, useState } from 'react'
import { ApiError, type adminComponents } from '@healdan/api'
import { ErrorPanel, idFrom } from '@healdan/shell'
import { Button, formatCount, formatDateTime, formatSize, Icon, PageHead, StatusDot, Table, type TableSort, Tabs } from '@healdan/ui'
import { Crumbs } from '../frame/Crumbs'
import { matterHref, routes } from '../addresses'
import { Fact } from '../facts/Fact'
import type { SortOrder } from '../lists/usePagedList'
import { useListWidths } from '../lists/useListColumns'
import { useRowsHeight } from '../lists/useRowsHeight'
import { matterColumns, matterRowOf } from '../matters/columns'
import { NewMatterDialog } from '../matters/NewMatterDialog'
import { useMatterMenu } from '../matters/useMatterMenu'
import { isMatterSort, useMatterList, type MatterSort } from '../matters/useMatterList'
import { StaleNote } from '../people/StaleNote'
import { SwitchBackendDialog } from '../storage/SwitchBackendDialog'
import { DeleteStoreDialog } from '../stores/DeleteStoreDialog'
import { useStore } from '../stores/queries'
import { RenameStoreDialog } from '../stores/RenameStoreDialog'
import { StoreAccessPanel } from '../stores/StoreAccessPanel'
import { StoreStoragePanel } from '../stores/StoreStoragePanel'
import { backendLabel, filesState, readersOf } from '../stores/text'
import { plural, t } from '../strings'
import { EditsContext, useEditParts } from '../workspace/edits'
import { LeavePageQuestion } from '../workspace/LeavePageQuestion'
import clientStyles from '../clients/Clients.module.css'
import page from '../matters/MatterPage.module.css'
import styles from '../storage/Storage.module.css'
import pageStyles from './views.module.css'

type A = adminComponents['schemas']

/** A Store's page's tabs: its matters first, who can see it, and its storage where storage backends are in use */
export type StoreTab = 'matters' | 'access' | 'storage'

/** What a Store's matters sort by: any column of the Matters list but Store, as every one here is in this Store */
export type StoreMatterSort = Exclude<MatterSort, 'store'>

/** What a Store's page's address holds: the tab open, when it isn't Matters, and the order of its matters */
export interface StoreSearch {
  tab?: Exclude<StoreTab, 'matters'>
  sort?: StoreMatterSort
  order?: SortOrder
}

function isStoreMatterSort(value: unknown): value is StoreMatterSort {
  return value !== 'store' && isMatterSort(value)
}

/** The address's parameters the page reads; anything else, or anything that isn't what it should be, is left out */
export function storeSearch(search: Record<string, unknown>): StoreSearch {
  return {
    tab: search.tab === 'access' || search.tab === 'storage' ? search.tab : undefined,
    sort: isStoreMatterSort(search.sort) ? search.sort : undefined,
    order: search.order === 'asc' || search.order === 'desc' ? search.order : undefined,
  }
}

/**
 * A Store's page, at /admin/stores/{id} (spec 8.6): its name, its facts (its backend and the state of its files, its
 * matters, documents and size, who can read it), Rename, Change Backend, Delete and New Matter set to it, and its tabs:
 * its matters, as the Matters list shows them without the Store column; Who Can See It; and its storage, with its stuck
 * files and Retry. Leaving the page over a change to who can see it, unsaved or being saved, asks first, as the
 * Workspace Editor does (P3-R31). While a new read fails, the page and any dialog open on it stay, with a note that it
 * couldn't refresh (P4-R15). An address that names no live Store, LogicalDOC's Default workspace, the Templates
 * Store or the root among them, says so in the app's words.
 */
export function StoreView({ id, search }: { id: string; search: StoreSearch }) {
  const storeId = idFrom(id)
  return storeId === undefined ? <StoreNotFound /> : <StorePage id={storeId} search={search} />
}

function StorePage({ id, search }: { id: number; search: StoreSearch }) {
  const asked = useStore(id)
  if (asked.isError && asked.error instanceof ApiError && asked.error.status === 404) return <StoreNotFound />
  if (asked.data === undefined) {
    return <div className={page.page}>{asked.isError ? <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} /> : <p className={page.muted}>{t('common.loading')}</p>}</div>
  }
  // By its id, so another Store's page, by Back or Forward too, starts afresh: no dialog, tab or change carried over
  return <Store key={asked.data.id} store={asked.data} search={search} stale={asked.isError} onRetry={() => void asked.refetch()} />
}

type Dialog = 'rename' | 'backend' | 'delete' | 'matter'

function Store({ store, search, stale, onRetry }: { store: A['StoreInfo']; search: StoreSearch; stale: boolean; onRetry: () => void }) {
  const navigate = useNavigate({ from: routes.store })
  const [dialog, setDialog] = useState<Dialog | null>(null)
  const close = () => setDialog(null)
  // Its storage is its backend's: none to show on a server that doesn't use storage backends
  const storage = store.backend !== null
  const tab: StoreTab = search.tab === 'storage' && !storage ? 'matters' : (search.tab ?? 'matters')
  // Once opened, Who Can See It stays mounted behind the other tabs, with what's being changed in it and a save on its way
  const [accessOpened, setAccessOpened] = useState(tab === 'access')
  if (tab === 'access' && !accessOpened) setAccessOpened(true)
  // The figures come from the summary, which hasn't been worked out since the server started while they're null
  const pending = store.documents === null
  // Where Who Can See It stands (edits.ts), so leaving the page over a change unsaved, or a save on its way, asks first
  const { report, standing, changing } = useEditParts()

  function choose(next: string) {
    // A tab isn't a step of its own, as an order isn't
    void navigate({ to: routes.store, params: { id: String(store.id) }, search: (prev) => ({ ...prev, tab: next === 'access' || next === 'storage' ? next : undefined }), replace: true })
  }

  const tabs = [
    { id: 'matters', label: t('admin.store.tab.matters'), content: <StoreMatters store={store} search={search} /> },
    { id: 'access', label: t('admin.store.tab.access'), keepMounted: accessOpened, content: <StoreAccessPanel store={store} /> },
    ...(storage ? [{ id: 'storage', label: t('admin.store.tab.storage'), content: <StoreStoragePanel store={store} /> }] : []),
  ]

  return (
    <div className={page.page}>
      <Crumbs crumbs={[{ text: t('admin.stores.title'), to: routes.stores }, { text: store.name }]} />
      <PageHead
        title={store.name}
        actions={
          <>
            <Button onPress={() => setDialog('rename')}>
              <span className={page.withIcon}>
                <Icon name="pencil" size={14} />
                {t('admin.store.rename')}
              </span>
            </Button>
            {storage && (
              <Button onPress={() => setDialog('backend')}>
                <span className={page.withIcon}>
                  <Icon name="database" size={14} />
                  {t('admin.store.changeBackend')}
                </span>
              </Button>
            )}
            <Button onPress={() => setDialog('delete')}>
              <span className={page.withIcon}>
                <Icon name="trash" size={14} />
                {t('admin.store.delete')}
              </span>
            </Button>
            {/* Set to this Store, as a client's page sets its client (spec 8.2) */}
            <Button variant="default" onPress={() => setDialog('matter')}>
              <span className={page.withIcon}>
                <Icon name="plus" size={14} />
                {t('admin.matters.new')}
              </span>
            </Button>
          </>
        }
      />
      <StaleNote failed={stale} onRetry={onRetry} />
      <dl className={clientStyles.facts}>
        {store.backend !== null && <Fact term="admin.store.backend">{backendLabel(store.backend)}</Fact>}
        {store.pending !== null && (
          <Fact term="admin.store.files">
            <StatusDot status={filesState(store.pending).status}>{filesState(store.pending).words}</StatusDot>
          </Fact>
        )}
        <Fact term="admin.store.matters">{formatCount(store.matters)}</Fact>
        <Fact term="admin.store.documents">{pending ? t('admin.store.pending') : formatCount(store.documents ?? 0)}</Fact>
        <Fact term="admin.store.size">{pending || store.bytes === null ? t('admin.store.pending') : formatSize(store.bytes)}</Fact>
        <Fact term="admin.store.readers">{readersOf(store)}</Fact>
      </dl>
      {store.figuresAt !== null && <p className={clientStyles.figures}>{t('admin.stores.figuresAt', { when: formatDateTime(store.figuresAt) })}</p>}
      <EditsContext.Provider value={report}>
        <Tabs label={t('admin.store.tabs')} selected={tab} onSelect={choose} tabs={tabs} />
      </EditsContext.Provider>
      <LeavePageQuestion standing={standing} name={store.name} changing={changing} />
      {dialog === 'rename' && <RenameStoreDialog store={store} onClose={close} />}
      {dialog === 'backend' && store.backend !== null && <SwitchBackendDialog store={store} current={store.backend} onClose={close} />}
      {/* Off its page first, so nothing asks for it again; a change left in who could see it went with it, so without asking */}
      {dialog === 'delete' && <DeleteStoreDialog store={store} onDeleted={() => navigate({ to: routes.stores, ignoreBlocker: true })} onClose={close} />}
      {dialog === 'matter' && <NewMatterDialog storeId={store.id} onClose={close} />}
    </div>
  )
}

/** The rows the list shows before it scrolls, and asks for more as its end comes into view */
const ROWS_SHOWN = 12

/** The Store's matters, through the Matters list's own route, sorted by any column but Store, the order in the address */
function StoreMatters({ store, search }: { store: A['StoreInfo']; search: StoreSearch }) {
  const navigate = useNavigate({ from: routes.store })
  const listing = useMatterList({ storeId: [store.id], sort: search.sort, order: search.order })
  // Built when the list first draws, so the firm's own word for a matter heads its column, and kept
  const columns = useMemo(() => matterColumns(['store']), [])
  const widths = useListWidths('storeMatters', columns)
  const menu = useMatterMenu(listing.matters)
  const rows = useMemo(() => listing.matters.map(matterRowOf), [listing.matters])
  const shown: TableSort = { column: search.sort ?? 'number', direction: search.order === 'desc' ? 'descending' : 'ascending' }
  const { boxRef, height } = useRowsHeight(rows.length, ROWS_SHOWN)

  function sortBy(next: TableSort) {
    if (!isStoreMatterSort(next.column)) return
    const order = next.direction === 'descending' ? 'desc' : 'asc'
    // An order isn't a step of its own
    void navigate({ to: routes.store, params: { id: String(store.id) }, search: (prev) => ({ ...prev, sort: next.column as StoreMatterSort, order }), replace: true })
  }

  return (
    <div className={styles.matters}>
      {listing.isError ? (
        <ErrorPanel error={listing.error} onRetry={listing.refetch} />
      ) : (
        <>
          {!listing.isStale && listing.total !== undefined && <p className={clientStyles.count}>{plural('matters', listing.total)}</p>}
          <div ref={boxRef} className={styles.list} style={{ height }}>
            <Table
              aria-label={t('admin.store.mattersOf', { name: store.name })}
              columns={columns}
              {...widths}
              rows={rows}
              selectionMode="none"
              sort={shown}
              onSort={sortBy}
              contextMenu={menu.contextMenu}
              onOpen={(key) => {
                const id = idFrom(key)
                if (id !== undefined) void navigate({ href: matterHref(id) })
              }}
              loadMore={listing.loadMore}
              isLoadingMore={listing.isLoadingMore}
              total={listing.total}
              empty={<p className={clientStyles.empty}>{listing.isPending ? t('common.loading') : t('admin.store.noMatters')}</p>}
              busy={listing.isStale}
            />
          </div>
        </>
      )}
      {menu.dialogs}
    </div>
  )
}

/** No Store at the address: in the app's words, with the way to the Stores list */
function StoreNotFound() {
  return (
    <div className={pageStyles.view}>
      <h1 className={pageStyles.title}>{t('admin.store.notFound.title')}</h1>
      <p className={pageStyles.line}>{t('admin.store.notFound.message')}</p>
      <Link to={routes.stores} className={pageStyles.link}>
        {t('admin.store.notFound.stores')}
      </Link>
    </div>
  )
}
