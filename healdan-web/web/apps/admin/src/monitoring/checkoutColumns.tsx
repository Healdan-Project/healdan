// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link } from '@tanstack/react-router'
import type { adminComponents } from '@healdan/api'
import { Button, formatDateTime, StatusDot, type TableColumn, type TableRow } from '@healdan/ui'
import { routes } from '../addresses'
import { t } from '../strings'
import { isCheckoutSort } from './checkoutsAndSessions'
import styles from '../people/People.module.css'

type A = adminComponents['schemas']

/** A check-out older than this many days is marked (Stage 2 spec 7.10) */
export const OLD_DAYS = 30

const DAY_MS = 24 * 60 * 60 * 1000

/** A row of Checked Out: the check-out, keyed by its doc # */
export interface CheckoutTableRow extends TableRow {
  checkout: A['CheckoutRow']
}

export function checkoutRowOf(checkout: A['CheckoutRow']): CheckoutTableRow {
  return { id: String(checkout.docNumber), textValue: checkout.title, checkout }
}

/** What holds a check-out: the computer, as its token is named, with the app it named; or the browser, as none does */
export function heldBy(checkout: Pick<A['CheckoutRow'], 'device' | 'app'>): string {
  if (checkout.device === null) return t('admin.checkedOut.browser')
  return checkout.app === null ? checkout.device : t('admin.checkedOut.heldOn', { device: checkout.device, app: checkout.app })
}

/** How many whole days ago a moment was, at `now` */
export function daysSince(iso: string, now = Date.now()): number {
  return Math.floor((now - Date.parse(iso)) / DAY_MS)
}

/** Whether a check-out is marked: older than OLD_DAYS of 24 hours at `now`, as the server's Older Than counts */
export function isOld(iso: string, now = Date.now()): boolean {
  return now - Date.parse(iso) > OLD_DAYS * DAY_MS
}

/** Since: when it was checked out, and, past OLD_DAYS, how long ago, marked in words and the attention dot */
function Since({ since }: { since: string | null }) {
  if (since === null) return null
  // The words say the whole days
  const days = daysSince(since)
  if (!isOld(since)) return <span className={styles.cellText}>{formatDateTime(since)}</span>
  return <StatusDot status="attention">{t('admin.checkedOut.old', { when: formatDateTime(since), days })}</StatusDot>
}

/**
 * Checked Out's columns (Stage 2 spec 7.10, 03-the-rest.html): Doc #, Title, the matter (a link to its page), Checked Out
 * To (a link to the person's page), Held By, Since, and Release… named with the document. Doc #, Title, Checked Out To
 * and Since sort, on the server; Since newest first at first. A link and a button in a row are reached by the arrow keys,
 * as a cell's control is, and by a click.
 *
 * @param onRelease Release… was pressed for the row; the same function at every render
 */
export function checkoutColumns(onRelease: (checkout: A['CheckoutRow']) => void): TableColumn<CheckoutTableRow>[] {
  const columns: TableColumn<CheckoutTableRow>[] = [
    { id: 'docNumber', name: t('admin.checkedOut.column.docNumber'), width: 96, cell: ({ checkout }) => t('admin.checkedOut.docNumber', { n: checkout.docNumber }) },
    { id: 'title', name: t('admin.checkedOut.column.title'), isRowHeader: true, width: '2fr', minWidth: 160, cell: ({ checkout }) => <span className={styles.cellText}>{checkout.title}</span> },
    {
      id: 'matter',
      name: t('admin.checkedOut.column.matter'),
      width: '1.5fr',
      minWidth: 140,
      cell: ({ checkout }) =>
        checkout.matter === null ? null : (
          <Link to={routes.matter} params={{ id: String(checkout.matter.id) }} className={`${styles.link} ${styles.cellText}`}>
            {t('matter.label', { number: checkout.matter.number, name: checkout.matter.name })}
          </Link>
        ),
    },
    {
      id: 'checkedOutTo',
      name: t('admin.checkedOut.column.checkedOutTo'),
      width: '1fr',
      minWidth: 130,
      cell: ({ checkout }) => (
        <Link to={routes.user} params={{ id: String(checkout.checkedOutTo.id) }} className={`${styles.link} ${styles.cellText}`}>
          {checkout.checkedOutTo.name}
        </Link>
      ),
    },
    { id: 'heldBy', name: t('admin.checkedOut.column.heldBy'), width: '1.5fr', minWidth: 150, cell: ({ checkout }) => <span className={styles.cellText}>{heldBy(checkout)}</span> },
    { id: 'since', name: t('admin.checkedOut.column.since'), newestFirst: true, width: 230, cell: ({ checkout }) => <Since since={checkout.since} /> },
    {
      id: 'actions',
      name: t('admin.checkedOut.column.actions'),
      width: 110,
      cell: ({ checkout }) => (
        <Button aria-label={t('admin.checkedOut.releaseName', { title: checkout.title })} onPress={() => onRelease(checkout)}>
          {t('admin.checkedOut.release')}
        </Button>
      ),
    },
  ]
  return columns.map((column) => ({ ...column, allowsSorting: isCheckoutSort(column.id) }))
}
