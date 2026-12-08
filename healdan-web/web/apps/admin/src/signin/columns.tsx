// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link } from '@tanstack/react-router'
import type { adminComponents } from '@healdan/api'
import { Button, formatDateTime, type TableColumn, type TableRow } from '@healdan/ui'
import { routes } from '../addresses'
import { t } from '../strings'
import styles from './SignIn.module.css'

type A = adminComponents['schemas']

/** A row of a provider's Linked People: the person, keyed by their user id */
export interface LinkedTableRow extends TableRow {
  person: A['LinkedPerson']
}

export function linkedRowOf(person: A['LinkedPerson']): LinkedTableRow {
  return { id: String(person.userId), textValue: person.name, person }
}

/**
 * Linked People's columns (spec 7.1): Name, a link to the person's page; Username; Linked By (their email, to the account
 * they had, or a new account); when they were linked; their last sign-in through the provider; and Unlink…, named with the
 * person. None sorts: the server sends them by username, a page at a time. A link and a button in a row are reached by
 * the arrow keys, as a cell's control is, and by a click.
 *
 * @param onUnlink Unlink… was pressed for the person; the same function at every render
 */
export function linkedColumns(onUnlink: (person: A['LinkedPerson']) => void): TableColumn<LinkedTableRow>[] {
  return [
    {
      id: 'name',
      name: t('admin.linked.column.name'),
      isRowHeader: true,
      width: '2fr',
      minWidth: 160,
      cell: ({ person }) => (
        <Link to={routes.user} params={{ id: String(person.userId) }} className={styles.link}>
          {person.name}
        </Link>
      ),
    },
    { id: 'username', name: t('admin.linked.column.username'), width: '1.5fr', minWidth: 110, cell: ({ person }) => person.username },
    { id: 'how', name: t('admin.linked.column.how'), width: 130, cell: ({ person }) => t(`admin.linked.how.${person.how}`) },
    { id: 'linked', name: t('admin.linked.column.linked'), width: 170, cell: ({ person }) => formatDateTime(person.linked) },
    { id: 'lastSignIn', name: t('admin.linked.column.lastSignIn'), width: 170, cell: ({ person }) => (person.lastSignIn === null ? t('admin.linked.never') : formatDateTime(person.lastSignIn)) },
    {
      id: 'actions',
      name: t('admin.linked.column.actions'),
      width: 120,
      cell: ({ person }) => (
        <Button aria-label={t('admin.linked.unlinkName', { name: person.name })} onPress={() => onUnlink(person)}>
          {t('admin.linked.unlink')}
        </Button>
      ),
    },
  ]
}
