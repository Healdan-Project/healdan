// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link } from '@tanstack/react-router'
import type { adminComponents } from '@healdan/api'
import { Button, StatusDot, type TableColumn, type TableRow } from '@healdan/ui'
import { routes } from '../addresses'
import { t } from '../strings'
import { isMemberSort } from './groupQueries'
import { statusDot, statusWords } from './text'
import styles from './People.module.css'

type A = adminComponents['schemas']

/** A row of a group's members: the person, keyed by their id, with what the server would refuse in place of their Remove */
export interface MemberTableRow extends TableRow {
  member: A['GroupMember']
  /** Why the person stays in the group, said in place of Remove; undefined when they can be taken out */
  lock: string | undefined
}

export function memberRowOf(member: A['GroupMember'], lock: string | undefined): MemberTableRow {
  return { id: String(member.id), textValue: member.name, member, lock }
}

/**
 * A group's members' columns (spec 8.7): Name, a link to the person's page, marking a read-only account; Username; Status;
 * and, for a group whose members change here, Remove, or why the person stays, in a column of its own. The first three
 * sort, on the server, under their ids. A link and a button in a row are reached by the arrow keys, as a cell's control
 * is, and by a click.
 *
 * @param onRemove Remove was pressed for the member; the same function at every render
 */
export function memberColumns(changes: boolean, onRemove: (member: A['GroupMember']) => void): TableColumn<MemberTableRow>[] {
  const columns: TableColumn<MemberTableRow>[] = [
    {
      id: 'name',
      name: t('admin.groupMembers.name'),
      isRowHeader: true,
      width: '2fr',
      minWidth: 180,
      cell: ({ member }) => (
        <span className={styles.cellText}>
          <Link to={routes.user} params={{ id: String(member.id) }} className={styles.link}>
            {member.name}
          </Link>
          {member.readOnly && (
            <>
              {' '}
              <span className={styles.tag}>{t('admin.users.readOnly')}</span>
            </>
          )}
        </span>
      ),
    },
    { id: 'username', name: t('admin.groupMembers.username'), width: '1.5fr', minWidth: 120, cell: ({ member }) => member.username },
    {
      id: 'status',
      name: t('admin.groupMembers.status'),
      width: 130,
      cell: ({ member }) => <StatusDot status={statusDot(member.status)}>{statusWords({ status: member.status, blockedUntil: null })}</StatusDot>,
    },
  ]
  if (changes) {
    columns.push({
      id: 'actions',
      name: t('admin.groupMembers.actions'),
      width: '2fr',
      minWidth: 120,
      cell: ({ member, lock }) =>
        lock !== undefined ? (
          // The whole sentence is its name for a screen reader, and shows when pointed at, should the column cut it short
          <span className={`${styles.cellText} ${styles.note}`} title={lock}>
            {lock}
          </span>
        ) : (
          <Button aria-label={t('admin.groupMembers.removeName', { name: member.name })} onPress={() => onRemove(member)}>
            {t('admin.groupMembers.remove')}
          </Button>
        ),
    })
  }
  return columns.map((column) => ({ ...column, allowsSorting: isMemberSort(column.id) }))
}
