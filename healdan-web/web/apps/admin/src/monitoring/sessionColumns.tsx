// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link } from '@tanstack/react-router'
import type { adminComponents } from '@healdan/api'
import { Button, formatDateTime, type TableColumn, type TableRow } from '@healdan/ui'
import { routes } from '../addresses'
import { t } from '../strings'
import { isSessionSort } from './checkoutsAndSessions'
import styles from '../people/People.module.css'

type A = adminComponents['schemas']

/** A row of Signed In: the session, keyed by its own key */
export interface SessionTableRow extends TableRow {
  session: A['SessionRow']
}

export function sessionRowOf(session: A['SessionRow']): SessionTableRow {
  return { id: session.key, textValue: session.person.name, session }
}

/** What a session is signed in through: the browser, or the device, as its token is named */
export function throughWords(session: Pick<A['SessionRow'], 'through' | 'device'>): string {
  return session.through === 'browser' ? t('admin.signedIn.browser') : (session.device ?? t('admin.signedIn.aDevice'))
}

/** A moment, or Not Known for none */
function when(iso: string | null) {
  return iso === null ? <span className={styles.muted}>{t('admin.signedIn.notKnown')}</span> : <span className={styles.cellText}>{formatDateTime(iso)}</span>
}

/** Sign Out's name: the person, and the browser or the device, as a person can have several */
export function signOutName(session: A['SessionRow']): string {
  return session.through === 'browser'
    ? t('admin.signedIn.signOutBrowser', { name: session.person.name })
    : t('admin.signedIn.signOutDevice', { name: session.person.name, device: throughWords(session) })
}

/**
 * Signed In's columns (Stage 2 spec 7.11, 03-the-rest.html): the person (a link to their page, and You on the
 * administrator's own session), Through, Signed In, Last Active, From, and Sign Out, named with the person and what
 * they're signed in through, on every row but the administrator's own. Every column but the last sorts, on the server;
 * Signed In and Last Active newest first at first.
 *
 * @param onSignOut Sign Out was pressed for the row; the same function at every render
 */
export function sessionColumns(onSignOut: (session: A['SessionRow']) => void): TableColumn<SessionTableRow>[] {
  const columns: TableColumn<SessionTableRow>[] = [
    {
      id: 'person',
      name: t('admin.signedIn.column.person'),
      isRowHeader: true,
      width: '2fr',
      minWidth: 160,
      cell: ({ session }) => (
        <span className={styles.cellText}>
          <Link to={routes.user} params={{ id: String(session.person.id) }} className={styles.link}>
            {session.person.name}
          </Link>
          {session.own && (
            <>
              {' '}
              <span className={styles.tag}>{t('admin.signedIn.you')}</span>
            </>
          )}
        </span>
      ),
    },
    { id: 'through', name: t('admin.signedIn.column.through'), width: '2fr', minWidth: 160, cell: ({ session }) => <span className={styles.cellText}>{throughWords(session)}</span> },
    { id: 'signedIn', name: t('admin.signedIn.column.signedIn'), newestFirst: true, width: 170, cell: ({ session }) => when(session.signedIn) },
    { id: 'lastActive', name: t('admin.signedIn.column.lastActive'), newestFirst: true, width: 170, cell: ({ session }) => when(session.lastActive) },
    {
      id: 'address',
      name: t('admin.signedIn.column.address'),
      width: 150,
      cell: ({ session }) => (session.address === null ? <span className={styles.muted}>{t('admin.signedIn.notKnown')}</span> : <span className={styles.cellText}>{session.address}</span>),
    },
    {
      id: 'actions',
      name: t('admin.signedIn.column.actions'),
      width: 120,
      cell: ({ session }) =>
        session.own ? null : (
          <Button aria-label={signOutName(session)} onPress={() => onSignOut(session)}>
            {t('admin.signedIn.signOut')}
          </Button>
        ),
    },
  ]
  return columns.map((column) => ({ ...column, allowsSorting: isSessionSort(column.id) }))
}
