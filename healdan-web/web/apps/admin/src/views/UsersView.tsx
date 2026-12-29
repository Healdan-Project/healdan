// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery } from '@tanstack/react-query'
import { useNavigate } from '@tanstack/react-router'
import { useId, useMemo, useState } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { ErrorPanel, FiltersBeside, idFrom, shownSort, useApi, useFiltersBeside } from '@healdan/shell'
import { Button, FilterChips, FiltersGroup, Icon, PageHead, RadioChoices, Table, TextField, type FilterChip, type TableSort } from '@healdan/ui'
import { groupIdFrom, routes, userHref } from '../addresses'
import type { SortOrder } from '../lists/usePagedList'
import { ListTools } from '../lists/ListFilters'
import { useChosen } from '../lists/useChosen'
import { useListColumns } from '../lists/useListColumns'
import { useWords } from '../lists/useWords'
import { userColumns, userRowOf } from '../people/columns'
import { NewUserDialog } from '../people/NewUserDialog'
import { isUserSort, isUserStatus, useUserList, userStatuses, type UserSort } from '../people/queries'
import { StaleNote } from '../people/StaleNote'
import { useUserMenu } from '../people/useUserMenu'
import { GroupPicker } from '../pickers/GroupPicker'
import { typed } from '../pickers/typing'
import { adminKeys } from '../queries'
import { plural, t } from '../strings'
import styles from '../matters/Matters.module.css'

type A = adminComponents['schemas']

/** What the Users list's address holds: its words, the group and status it filters by, and its order */
export interface UsersSearch {
  q?: string
  group?: number
  status?: A['UserStatus']
  sort?: UserSort
  order?: SortOrder
}

/**
 * The address's parameters the list reads; anything else, or anything that isn't what it should be, is left out. The
 * router validates what it validated before too, as it builds the next address from it, so an id may come as a number.
 */
export function usersSearch(search: Record<string, unknown>): UsersSearch {
  const group = search.group
  const q = typeof search.q === 'string' ? typed(search.q) : ''
  return {
    q: q === '' ? undefined : q,
    // A group's id, which is negative for LogicalDOC's own groups
    group: groupIdFrom(typeof group === 'number' || typeof group === 'string' ? group : undefined),
    status: isUserStatus(search.status) ? search.status : undefined,
    sort: isUserSort(search.sort) ? search.sort : undefined,
    order: search.order === 'asc' || search.order === 'desc' ? search.order : undefined,
  }
}

/**
 * The group the address filters by, by name: as picked here, else as a row names it, else as the server does, asked only
 * once the rows for these filters have come and none of them names it
 */
function useGroupNamed(id: number | undefined, chosen: A['GroupBrief'] | null | undefined, rows: A['UserRow'][], settled: boolean): A['GroupBrief'] | null {
  const api = useApi()
  const fromRow = id === undefined ? undefined : rows.flatMap((row) => row.groups).find((group) => group.id === id)
  const asked = useQuery({
    queryKey: [...adminKeys.groups, id ?? -1],
    queryFn: ({ signal }) => api.get<A['GroupDetail']>(apiPath`/v1/admin/groups/${id ?? -1}`, undefined, { signal }),
    enabled: id !== undefined && chosen === undefined && fromRow === undefined && settled,
  })
  if (chosen !== undefined) return chosen
  if (id === undefined) return null
  if (fromRow !== undefined) return fromRow
  if (asked.data?.id === id) return { id: asked.data.id, name: asked.data.name }
  // By its id when the server can't name it, as for one that has gone, so the filter still says what it holds
  return asked.isError ? { id, name: t('admin.users.groupById', { id }) } : null
}

/**
 * The Users list, at /admin/users (spec 8.7): each person with their username, groups, how they sign in, status, last
 * sign-in and devices, sorted by any column, found by the words typed (a name, a username or an
 * email) and filtered, in the Filters pane, by a group and a status, 100 rows at a time. The address keeps the order and the filters, so Back from a person's
 * page comes back to the same list. Selecting a row opens the person's page, and New User adds a password account, then
 * opens theirs. While a new read fails, the rows it had stay, with a note that it couldn't refresh (P4-R15).
 */
export function UsersView({ search }: { search: UsersSearch }) {
  const navigate = useNavigate({ from: routes.users })
  const headingId = useId()
  const [adding, setAdding] = useState(false)
  // Built when the list first draws, and kept, so typing in the filters doesn't draw every row again
  const offered = useMemo(() => userColumns(), [])
  const { columns, ...columnProps } = useListColumns('users', offered)
  const { sort, order } = shownSort(columns, search)
  const listing = useUserList({ q: search.q, groupId: search.group, status: search.status, sort, order })
  const filtered = search.q !== undefined || search.group !== undefined || search.status !== undefined
  const [chosenGroup, chooseGroup] = useChosen<A['GroupBrief']>(search.group)
  const group = useGroupNamed(search.group, chosenGroup, listing.items, !listing.isPending && !listing.isStale)

  /** The address with `change` made, kept in place of the one before: an order or a filter isn't a step of its own */
  function change(next: Partial<UsersSearch>) {
    void navigate({ to: routes.users, search: (prev) => ({ ...prev, ...next }), replace: true })
  }

  const words = useWords(search.q ?? '', (q) => change({ q: q === '' ? undefined : q }))

  const menu = useUserMenu(listing.items)
  const rows = useMemo(() => listing.items.map(userRowOf), [listing.items])
  const shown: TableSort = { column: sort ?? 'name', direction: order === 'desc' ? 'descending' : 'ascending' }
  // A page came, so its rows stay while a new read fails
  const kept = listing.total !== undefined

  function sortBy(next: TableSort) {
    if (!isUserSort(next.column)) return
    change({ sort: next.column, order: next.direction === 'descending' ? 'desc' : 'asc' })
  }

  const empty = listing.isPending ? t('common.loading') : <p className={styles.empty}>{t(filtered ? 'admin.users.noneMatch' : 'admin.users.none')}</p>

  const filters = useFiltersBeside()
  const chips: FilterChip[] = []
  if (search.group !== undefined) chips.push({ id: 'group', name: t('admin.users.group'), text: group?.name ?? '…' })
  if (search.status !== undefined) chips.push({ id: 'status', name: t('admin.users.status'), text: t(`admin.user.status.${search.status}`) })

  function remove(ids: readonly string[]) {
    if (ids.includes('group')) chooseGroup(null)
    change(Object.fromEntries(ids.map((id) => [id, undefined])))
  }

  const controls = (
    <>
      <FiltersGroup>
        <GroupPicker
          label={t('admin.users.group')}
          value={group}
          onChange={(next) => {
            chooseGroup(next)
            change({ group: next?.id })
          }}
        />
      </FiltersGroup>
      <FiltersGroup>
        <RadioChoices
          label={t('admin.users.status')}
          choices={[{ value: '', label: t('admin.users.allStatuses') }, ...userStatuses.map((status) => ({ value: status, label: t(`admin.user.status.${status}`) }))]}
          value={search.status ?? ''}
          onChange={(value) => change({ status: isUserStatus(value) ? value : undefined })}
        />
      </FiltersGroup>
    </>
  )

  return (
    <FiltersBeside filters={filters} controls={controls}>
      <div className={styles.view}>
        <PageHead
          title={t('admin.users.title')}
          titleId={headingId}
          count={!listing.isStale && listing.total !== undefined && plural('admin.users.count', listing.total)}
          actions={
            <Button variant="default" onPress={() => setAdding(true)}>
              <Icon name="plus" size={14} /> {t('admin.users.new')}
            </Button>
          }
        />
        <StaleNote failed={listing.isError && kept} onRetry={listing.refetch} />
        <ListTools find={<TextField label={t('admin.users.text')} value={words.text} onChange={words.type} />} filters={filters} active={chips.length} />
        <FilterChips chips={chips} onRemove={(id) => remove([id])} onClear={() => remove(['group', 'status'])} onEmpty={filters.focusButton} />
        {listing.isError && !kept ? (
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
              if (id !== undefined) void navigate({ href: userHref(id) })
            }}
            loadMore={listing.loadMore}
            isLoadingMore={listing.isLoadingMore}
            total={listing.total}
            empty={empty}
            busy={listing.isStale}
          />
        )}
        {menu.dialogs}
        {adding && <NewUserDialog onCreated={(user) => void navigate({ href: userHref(user.id) })} onClose={() => setAdding(false)} />}
      </div>
    </FiltersBeside>
  )
}
