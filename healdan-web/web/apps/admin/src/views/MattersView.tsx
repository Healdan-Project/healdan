// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useId, useMemo, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { ErrorPanel, FiltersBeside, idFrom, shownSort, useFiltersBeside } from '@healdan/shell'
import { Button, FilterChips, formatDateTime, formatList, Icon, PageHead, Table, TextField, type FilterChip, type TableSort } from '@healdan/ui'
import { matterHref, routes, searchId } from '../addresses'
import { matterColumns, matterRowOf } from '../matters/columns'
import { MatterFilters } from '../matters/MatterFilters'
import { NewMatterDialog } from '../matters/NewMatterDialog'
import { useMatterMenu } from '../matters/useMatterMenu'
import { isMatterSort, useMatterList, type MatterListQuery, type MatterSort, type SortOrder } from '../matters/useMatterList'
import { ListTools } from '../lists/ListFilters'
import { useChosen } from '../lists/useChosen'
import { useListColumns } from '../lists/useListColumns'
import { useWords } from '../lists/useWords'
import { usePersonNamed } from '../pickers/named'
import { typed } from '../pickers/typing'
import { useClient, useStores } from '../queries'
import { plural, t } from '../strings'
import styles from '../matters/Matters.module.css'

type A = adminComponents['schemas']

/** What the Matters list's address holds: its words, the ids it filters by, and its order. Never a name (spec 6.3). */
export interface MattersSearch {
  q?: string
  client?: number
  /** The Stores whose matters are kept (`?store=4&store=7`), each once; every Store without it */
  store?: number[]
  owner?: number
  sort?: MatterSort
  order?: SortOrder
}

/**
 * The address's parameters the list reads; anything else, or anything that isn't what it should be, is left out. The
 * router validates what it validated before too, as it builds the next address from it, so an id may come as a number.
 */
export function mattersSearch(search: Record<string, unknown>): MattersSearch {
  const id = (name: string) => searchId(search[name])
  const q = typeof search.q === 'string' ? typed(search.q) : ''
  const listed: unknown[] = Array.isArray(search.store) ? search.store : [search.store]
  const stores = [...new Set(listed.map(searchId).filter((one) => one !== undefined))]
  return {
    q: q === '' ? undefined : q,
    client: id('client'),
    store: stores.length === 0 ? undefined : stores,
    owner: id('owner'),
    sort: isMatterSort(search.sort) ? search.sort : undefined,
    order: search.order === 'asc' || search.order === 'desc' ? search.order : undefined,
  }
}

/**
 * The Matters list, at /admin/matters (spec 8.3), the one place that lists every matter: each with its number, name,
 * client, Store, owner, template and figures, sorted by any column, found by the words typed and filtered, in the Filters
 * pane, by Stores, a client and an owner, 100 rows at a time. The address keeps the order and the filters, by id, so Back from a matter's page comes back
 * to the same list. Selecting a row opens the matter's page, and New Matter makes one, then opens its page.
 */
export function MattersView({ search }: { search: MattersSearch }) {
  const navigate = useNavigate({ from: routes.matters })
  const headingId = useId()
  const [adding, setAdding] = useState(false)
  // Built again only when the firm's own word for a matter, which heads a column, comes after the list first draws
  // (setLabels), so typing in the filters doesn't draw every row again
  const matterWord = t('admin.matters.column.number')
  // eslint-disable-next-line react-hooks/exhaustive-deps -- matterWord is read inside matterColumns, through Matter's name
  const offered = useMemo(() => matterColumns(), [matterWord])
  const { columns, ...columnProps } = useListColumns('matters', offered)
  const { sort, order } = shownSort(columns, search)
  const query: MatterListQuery = { q: search.q, clientId: search.client, storeId: search.store, ownerId: search.owner, sort, order }
  const listing = useMatterList(query)
  const filtered = search.q !== undefined || search.client !== undefined || search.store !== undefined || search.owner !== undefined

  /** The address with `change` made, kept in place of the one before: an order or a filter isn't a step of its own */
  function change(next: Partial<MattersSearch>) {
    void navigate({ to: routes.matters, search: (prev) => ({ ...prev, ...next }), replace: true })
  }

  const words = useWords(search.q ?? '', (q) => change({ q: q === '' ? undefined : q }))

  // The client and the owner the address filters by, by name: as picked here, else as a row names them, else as the server
  // does
  const [chosenClient, chooseClient] = useChosen<A['ClientBrief']>(search.client)
  const [chosenOwner, chooseOwner] = useChosen<A['PersonBrief']>(search.owner)
  const rowClient = search.client === undefined ? undefined : listing.matters.find((matter) => matter.client.id === search.client)?.client
  // Asked only once the rows for these filters have come, and none of them names it
  const asked = useClient(search.client, chosenClient === undefined && rowClient === undefined && !listing.isPending && !listing.isStale)
  // By its id when the server can't name it, as for one that has gone, so the filter still says what it holds
  const unnamed = search.client !== undefined && asked.isError ? { id: search.client, name: t('admin.client.byId', { id: search.client }) } : null
  const client =
    chosenClient !== undefined ? chosenClient : search.client === undefined ? null : (rowClient ?? (asked.data?.id === search.client ? asked.data : undefined) ?? unnamed)
  const rowOwner = search.owner === undefined ? undefined : listing.matters.find((matter) => matter.owner?.id === search.owner)?.owner
  const namedOwner = usePersonNamed(search.owner, chosenOwner === undefined && !rowOwner && !listing.isPending && !listing.isStale)
  const owner = chosenOwner !== undefined ? chosenOwner : (rowOwner ?? namedOwner)

  const filters = useFiltersBeside()
  const listed = useStores()
  const stores = listed.data ?? []
  // By its id only once the Stores have been read, or couldn't be: until then its name is still to come
  const storeName = (id: number) => stores.find((store) => store.id === id)?.name ?? (listed.isPending ? '…' : t('admin.matters.storeById', { id }))
  const chips: FilterChip[] = []
  if (search.store !== undefined)
    chips.push({ id: 'store', name: t('admin.matters.store'), text: formatList(search.store.map(storeName)) })
  if (search.client !== undefined) chips.push({ id: 'client', name: t('admin.client.field'), text: client?.name ?? '…' })
  if (search.owner !== undefined) chips.push({ id: 'owner', name: t('admin.matters.owner'), text: owner?.name ?? '…' })

  function remove(ids: readonly string[]) {
    if (ids.includes('client')) chooseClient(null)
    if (ids.includes('owner')) chooseOwner(null)
    change(Object.fromEntries(ids.map((id) => [id, undefined])))
  }

  const menu = useMatterMenu(listing.matters)
  const rows = useMemo(() => listing.matters.map(matterRowOf), [listing.matters])
  const shown: TableSort = { column: sort ?? 'number', direction: order === 'desc' ? 'descending' : 'ascending' }

  function sortBy(next: TableSort) {
    if (!isMatterSort(next.column)) return
    change({ sort: next.column, order: next.direction === 'descending' ? 'desc' : 'asc' })
  }

  const empty = listing.isPending ? t('common.loading') : <p className={styles.empty}>{t(filtered ? 'admin.matters.noneMatch' : 'admin.matters.none')}</p>

  const controls = (
    <MatterFilters
      client={client}
      onClientChange={(next) => {
        chooseClient(next)
        change({ client: next?.id })
      }}
      stores={stores}
      storeName={storeName}
      storeIds={search.store ?? []}
      onStoresChange={(ids) => change({ store: ids.length === 0 ? undefined : ids })}
      owner={owner}
      onOwnerChange={(next) => {
        chooseOwner(next)
        change({ owner: next?.id })
      }}
    />
  )

  return (
    <FiltersBeside filters={filters} controls={controls}>
      <div className={styles.view}>
        <PageHead
          title={t('admin.matters.title')}
          titleId={headingId}
          count={!listing.isStale && listing.total !== undefined && plural('matters', listing.total)}
          actions={
            <Button variant="default" onPress={() => setAdding(true)}>
              <Icon name="plus" size={14} /> {t('admin.matters.new')}
            </Button>
          }
        />
        {listing.figuresAt !== undefined && (
          <p className={styles.figures}>{listing.figuresAt === null ? t('admin.matters.figuresPending') : t('admin.matters.figuresAt', { when: formatDateTime(listing.figuresAt) })}</p>
        )}
        <ListTools find={<TextField label={t('admin.matters.text')} value={words.text} onChange={words.type} />} filters={filters} active={chips.length} />
        <FilterChips chips={chips} onRemove={(id) => remove([id])} onClear={() => remove(['store', 'client', 'owner'])} onEmpty={filters.focusButton} />
        {listing.isError ? (
          <ErrorPanel error={listing.error} onRetry={listing.refetch} />
        ) : (
          <Table
            aria-labelledby={headingId}
            columns={columns}
            {...columnProps}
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
            empty={empty}
            busy={listing.isStale}
          />
        )}
        {menu.dialogs}
        {adding && <NewMatterDialog onClose={() => setAdding(false)} />}
      </div>
    </FiltersBeside>
  )
}
