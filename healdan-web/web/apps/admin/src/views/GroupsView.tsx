// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useId, useMemo, useState } from 'react'
import { ErrorPanel } from '@healdan/shell'
import { Button, Icon, PageHead, Table, type TableSort, TextField } from '@healdan/ui'
import { groupHref, groupIdFrom, routes } from '../addresses'
import { useListWidths } from '../lists/useListColumns'
import type { SortOrder } from '../lists/usePagedList'
import { useWords } from '../lists/useWords'
import { groupColumns, groupRowOf } from '../people/groupColumns'
import { NewGroupDialog } from '../people/GroupDialogs'
import { isGroupSort, useGroupList, type GroupSort } from '../people/groupQueries'
import { StaleNote } from '../people/StaleNote'
import { useGroupMenu } from '../people/useGroupMenu'
import { typed } from '../pickers/typing'
import { plural, t } from '../strings'
import styles from '../matters/Matters.module.css'

/** What the Groups list's address holds: its words and its order */
export interface GroupsSearch {
  q?: string
  sort?: GroupSort
  order?: SortOrder
}

/** The address's parameters the list reads; anything else, or anything that isn't what it should be, is left out */
export function groupsSearch(search: Record<string, unknown>): GroupsSearch {
  const q = typeof search.q === 'string' ? typed(search.q) : ''
  return {
    q: q === '' ? undefined : q,
    sort: isGroupSort(search.sort) ? search.sort : undefined,
    order: search.order === 'asc' || search.order === 'desc' ? search.order : undefined,
  }
}

/**
 * The Groups list, at /admin/groups (spec 8.7): every group but the people's own, with its description and how many people
 * are in it, a fixed group and one a sign-in provider's group map names marked as such, sorted by any column, by name at
 * first, found by the words of its name, 100 rows at a time. The address keeps the words and the order, so Back from a
 * group's page comes back to the same list. Selecting a row opens the group's page, and New Group makes one, then opens its page. While a new read fails, the rows
 * it had stay, with a note that it couldn't refresh (P4-R15).
 */
export function GroupsView({ search }: { search: GroupsSearch }) {
  const navigate = useNavigate({ from: routes.groups })
  const headingId = useId()
  const [adding, setAdding] = useState(false)
  const listing = useGroupList({ q: search.q, sort: search.sort, order: search.order })

  /** The address with `change` made, kept in place of the one before: the words and the order aren't a step of their own */
  function change(next: Partial<GroupsSearch>) {
    void navigate({ to: routes.groups, search: (prev) => ({ ...prev, ...next }), replace: true })
  }

  const words = useWords(search.q ?? '', (q) => change({ q: q === '' ? undefined : q }))

  // Built when the list first draws, and kept, so typing in the words doesn't draw every row again
  const columns = useMemo(() => groupColumns(), [])
  const widths = useListWidths('groups', columns)
  const menu = useGroupMenu(listing.items)
  const rows = useMemo(() => listing.items.map(groupRowOf), [listing.items])
  const shown: TableSort = { column: search.sort ?? 'name', direction: search.order === 'desc' ? 'descending' : 'ascending' }

  function sortBy(next: TableSort) {
    if (!isGroupSort(next.column)) return
    change({ sort: next.column, order: next.direction === 'descending' ? 'desc' : 'asc' })
  }

  // A page came, so its rows stay while a new read fails
  const kept = listing.total !== undefined

  const empty = listing.isPending ? t('common.loading') : <p className={styles.empty}>{t(search.q === undefined ? 'admin.groups.none' : 'admin.groups.noneMatch')}</p>

  return (
    <div className={styles.view}>
      <PageHead
        title={t('admin.groups.title')}
        titleId={headingId}
        count={!listing.isStale && listing.total !== undefined && plural('admin.groups.count', listing.total)}
        actions={
          <Button variant="default" onPress={() => setAdding(true)}>
            <Icon name="plus" size={14} /> {t('admin.groups.new')}
          </Button>
        }
      />
      <StaleNote failed={listing.isError && kept} onRetry={listing.refetch} />
      <div role="group" aria-label={t('admin.groups.filters')} className={styles.filters}>
        <div className={styles.words}>
          <TextField label={t('admin.groups.text')} value={words.text} onChange={words.type} />
        </div>
      </div>
      {listing.isError && !kept ? (
        <ErrorPanel error={listing.error} onRetry={listing.refetch} />
      ) : (
        <Table
          aria-labelledby={headingId}
          columns={columns}
          {...widths}
          rows={rows}
          selectionMode="none"
          sort={shown}
          onSort={sortBy}
          contextMenu={menu.contextMenu}
          onOpen={(key) => {
            // A row's key is its group's id, which is negative for LogicalDOC's own groups
            const id = groupIdFrom(key)
            if (id !== undefined) void navigate({ href: groupHref(id) })
          }}
          loadMore={listing.loadMore}
          isLoadingMore={listing.isLoadingMore}
          total={listing.total}
          empty={empty}
          busy={listing.isStale}
        />
      )}
      {menu.dialogs}
      {adding && <NewGroupDialog onCreated={(group) => void navigate({ href: groupHref(group.id) })} onClose={() => setAdding(false)} />}
    </div>
  )
}
