// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useCallback, useId, useMemo, useRef, useState } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { ErrorPanel, useApi, useMe } from '@healdan/shell'
import { Button, formatCount, Icon, Table, TextField, toast, type TableSort } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { useFocusWhenGone } from '../focus'
import { useListWidths } from '../lists/useListColumns'
import { useRowsHeight } from '../lists/useRowsHeight'
import { typed, useDebounced } from '../pickers/typing'
import { plural, t } from '../strings'
import page from '../matters/MatterPage.module.css'
import { AddMemberDialog } from './AddMemberDialog'
import { isMemberSort, membersChanged, useGroupMembers, type MemberSort } from './groupQueries'
import { isEveryone, mappersOf, memberLock } from './groupText'
import { memberColumns, memberRowOf } from './memberColumns'
import { StaleNote } from './StaleNote'
import groupStyles from './Groups.module.css'
import styles from './People.module.css'

type A = adminComponents['schemas']

/** The rows the list shows before it scrolls inside */
const ROWS_SHOWN = 12

/**
 * A group's members, on its page (spec 8.7): each person in it, by name, with their username and status, their name
 * opening their page; found by the words typed (a name, a username or an email), 100 at a time, the next as the end of
 * the list, which scrolls inside, comes into view, with how many are shown of how many under it. It's the shared Table:
 * its columns resize, their widths kept in this browser, and Name, Username and Status sort, on the server, as the
 * browser may hold only some of the members (by name until a heading is chosen). Add Member adds
 * someone found by name, and Remove takes one out, asking first. What the server would refuse is said in place of a
 * member's Remove: a read-only account stays in `guest`, and the `admin` account and the person signed in here in `admin`.
 * Everyone keeps everyone, so it offers neither. A member's name and Remove are reached by a click, or by the arrow keys
 * along their row. Remove's question stays until the list has been read again without the member taken out, and then
 * the focus goes to the section's heading. While a new read fails, the list it had stays, with a note (P4-R15).
 */
export function MembersPanel({ group }: { group: A['GroupDetail'] }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const headingId = useId()
  const heading = useRef<HTMLHeadingElement>(null)
  const own = useMe().data?.id
  const [text, setText] = useState('')
  const words = useDebounced(typed(text))
  // None until a heading is chosen: the server's own order, by name
  const [sort, setSort] = useState<{ sort: MemberSort; order: 'asc' | 'desc' }>()
  const listing = useGroupMembers(group.id, { q: words === '' ? undefined : words, ...sort })
  const [adding, setAdding] = useState(false)
  const [removing, setRemoving] = useState<A['GroupMember']>()
  const [removed, setRemoved] = useState<number>()
  const members = listing.items
  // Once Remove's question has closed, the member it took out having gone with their Remove
  useFocusWhenGone(
    removing === undefined && removed !== undefined && listing.total !== undefined && !members.some((member) => member.id === removed),
    heading,
  )
  // Every account but a read-only one is in Everyone, and a read-only one is in no group but its own and guest
  const changes = !isEveryone(group)
  const kept = listing.total !== undefined
  // Built once for the group, and kept, so a new page doesn't draw every row again
  const onRemove = useCallback((member: A['GroupMember']) => setRemoving(member), [])
  const columns = useMemo(() => memberColumns(changes, onRemove), [changes, onRemove])
  const widths = useListWidths('groupMembers', columns)
  const rows = useMemo(() => members.map((member) => memberRowOf(member, memberLock(group, member, own))), [members, group, own])
  const shown: TableSort = { column: sort?.sort ?? 'name', direction: sort?.order === 'desc' ? 'descending' : 'ascending' }
  const { boxRef, height } = useRowsHeight(rows.length, ROWS_SHOWN)

  function sortBy(next: TableSort) {
    if (!isMemberSort(next.column)) return
    setSort({ sort: next.column, order: next.direction === 'descending' ? 'desc' : 'asc' })
  }

  async function remove(member: A['GroupMember']) {
    await api.send<void>('DELETE', apiPath`/v1/admin/groups/${group.id}/members/${member.id}`)
    toast(t('admin.removeMember.done', { name: member.name, group: group.name }))
    // The list is read again before the question closes, so the member's row, and their Remove the dialog would put the
    // focus back on, have gone by then: the focus goes to the heading, not to the next member's Remove
    await membersChanged(queryClient)
    setRemoved(member.id)
  }

  function list() {
    if (listing.isError && !kept) return <ErrorPanel error={listing.error} onRetry={listing.refetch} />
    if (listing.isPending) return <p className={styles.note}>{t('common.loading')}</p>
    if (members.length === 0) return <p className={styles.line}>{t(words === '' ? 'admin.groupMembers.none' : 'admin.groupMembers.noneMatch')}</p>
    return (
      <div ref={boxRef} className={groupStyles.list} style={{ height }}>
        <Table
          aria-label={t('admin.groupMembers.list', { name: group.name })}
          columns={columns}
          {...widths}
          rows={rows}
          selectionMode="none"
          sort={shown}
          onSort={sortBy}
          loadMore={listing.loadMore}
          isLoadingMore={listing.isLoadingMore}
          total={listing.total}
          busy={listing.isStale}
        />
      </div>
    )
  }

  return (
    <section aria-labelledby={headingId} className={`${styles.section} ${styles.wide}`}>
      <div className={groupStyles.head}>
        <h2 id={headingId} ref={heading} tabIndex={-1} className={styles.sectionTitle}>
          {t('admin.group.members')}
        </h2>
        {changes && (
          <Button onPress={() => setAdding(true)}>
            <span className={page.withIcon}>
              <Icon name="plus" size={14} />
              {t('admin.groupMembers.add')}
            </span>
          </Button>
        )}
      </div>
      <StaleNote failed={listing.isError && kept} onRetry={listing.refetch} />
      <div role="group" aria-label={t('admin.groupMembers.filters')} className={groupStyles.filter}>
        <TextField label={t('admin.groupMembers.text')} value={text} onChange={setText} />
      </div>
      {list()}
      {listing.loadMore !== undefined && (
        <div className={groupStyles.more}>
          <span className={styles.note}>{t('admin.groupMembers.shown', { shown: formatCount(members.length), total: formatCount(listing.total ?? members.length) })}</span>
        </div>
      )}
      {adding && <AddMemberDialog group={group} onClose={() => setAdding(false)} />}
      {removing !== undefined && (
        <Confirm
          title={t('admin.removeMember.title', { name: removing.name, group: group.name })}
          confirm={t('admin.removeMember.confirm')}
          run={() => remove(removing)}
          onClose={() => setRemoving(undefined)}
        >
          <p className={styles.line}>{t('admin.removeMember.line', { group: group.name })}</p>
          {group.admin && <p className={styles.line}>{t('admin.removeMember.admin')}</p>}
          {group.mappedBy.length > 0 && <p className={styles.line}>{plural('admin.addMember.mapped', group.mappedBy.length, { providers: mappersOf(group), group: group.name })}</p>}
        </Confirm>
      )}
    </section>
  )
}
