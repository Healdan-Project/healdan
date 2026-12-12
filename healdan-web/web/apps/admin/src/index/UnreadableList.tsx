// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId, useRef, useState } from 'react'
import { ApiError, type adminComponents } from '@healdan/api'
import { ErrorPanel, useApi } from '@healdan/shell'
import { Button, formatDateTime, PlainTable, TableBox, toast, VisuallyHidden } from '@healdan/ui'
import { useKeptFocus } from '../monitoring/useKeptFocus'
import { StaleNote } from '../people/StaleNote'
import { t } from '../strings'
import { RowRefusal } from './FailedList'
import { countsStale, indexChanged, isOutOfDate, retryText, useUnreadableText } from './queries'
import { docNumberHeader, documentWords, matterWords } from './text'
import { ShowMore } from './ShowMore'
import styles from './SearchIndex.module.css'

type A = adminComponents['schemas']

/** The table's columns: Doc #, Title, Matter, Reason, When and the row's button */
const COLUMNS = 6

/** What a row says under it: how Try Again went, or its refusal, with the row as it was when the button was pressed */
interface Said {
  outcome?: A['TextRetry']
  failure?: unknown
  against: string
}

/** A row's reason and when, which a later read of the file changes */
function rowState(row: A['IndexFailure']): string {
  return JSON.stringify([row.when, row.reason])
}

/**
 * Whether what a row says still holds: while the row is as it was when the button was pressed, and, for "still couldn't
 * be read", while the row gives the reason it answered with
 */
function stillSaid(said: Said | undefined, row: A['IndexFailure']): Said | undefined {
  if (said === undefined) return undefined
  if (rowState(row) === said.against) return said
  return said.outcome?.outcome === 'unreadable' && said.outcome.reason === row.reason ? said : undefined
}

/** How Try Again went, in the row */
function outcomeLine(outcome: A['TextRetry']): string {
  const reason = outcome.reason ?? t('admin.searchIndex.noReason')
  if (outcome.outcome === 'read') return t('admin.searchIndex.reread.read')
  if (outcome.outcome === 'unreadable') return t('admin.searchIndex.reread.unreadable', { reason })
  return t('admin.searchIndex.reread.failed', { reason })
}

/** How Try Again went, in a toast */
function outcomeToast(outcome: A['TextRetry'], name: string): string {
  if (outcome.outcome === 'read') return t('admin.searchIndex.readToast', { name })
  if (outcome.outcome === 'unreadable') return t('admin.searchIndex.stillUnreadableToast', { name })
  return t('admin.searchIndex.notIndexedToast', { name })
}

interface RowProps {
  row: A['IndexFailure']
  said: Said | undefined
  busy: boolean
  retry: (row: A['IndexFailure']) => void
}

function UnreadableRow({ row, said: kept, busy, retry }: RowProps) {
  const said = stillSaid(kept, row)
  const nameId = useId()
  const whyId = useId()
  const { document } = row
  // A document with no doc # can't be named by Try Again's route: why, which describes the button
  const why = document.docNumber === null ? { id: whyId, sentence: t('admin.searchIndex.noDocNumberText') } : undefined
  const outcome = said?.outcome
  return (
    <>
      <tr data-doc={document.id}>
        <th scope="row" id={nameId} tabIndex={-1} className={styles.name}>
          {docNumberHeader(document)}
        </th>
        <td className={styles.wraps}>{document.fileName}</td>
        <td>{matterWords(document)}</td>
        <td className={styles.wraps}>{row.reason ?? t('admin.searchIndex.noReason')}</td>
        <td>{row.when === null ? '' : <time dateTime={row.when}>{formatDateTime(row.when)}</time>}</td>
        <td>
          <div className={styles.actions}>
            <Button
              aria-label={t('admin.searchIndex.retryName', { name: documentWords(document) })}
              isDisabled={why !== undefined}
              aria-describedby={why?.id}
              isPending={busy}
              onPress={() => retry(row)}
              data-action="retry"
            >
              {t('admin.searchIndex.retry')}
            </Button>
          </div>
        </td>
      </tr>
      {(why !== undefined || outcome !== undefined || said?.failure !== undefined) && (
        <tr className={styles.more}>
          <td colSpan={COLUMNS} headers={nameId}>
            {why !== undefined && (
              <p id={why.id} className={styles.muted}>
                {why.sentence}
              </p>
            )}
            {outcome !== undefined && <p role="status">{outcomeLine(outcome)}</p>}
            {said?.failure !== undefined && <RowRefusal failure={said.failure} />}
          </td>
        </tr>
      )}
    </>
  )
}

/**
 * The Text Couldn't Be Read tab (issue #336): each document indexed though its file couldn't be read, the latest failure
 * first, with its doc #, title, matter, the reader's reason and when, and Try Again, which reads the file again now and
 * says how it went in its row and a toast. Such a document is indexed by its properties, so it's found by its name, doc #
 * and properties, and nothing waits on it: there's no Skip. As FailedList does, the list is a plain table, a page at a
 * time with Show More; after Try Again the list, the counts and the Dashboard are read again; a refusal stays in the row,
 * and one that says the row is out of date has only the counts read again, so the row stays to say so until the list is
 * next read. When the row goes, the focus goes to the row that comes to its place. While a new read fails, the rows it had
 * stay, with a note (P4-R15).
 */
export function UnreadableList({ poll }: { poll: boolean }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const listing = useUnreadableText(poll)
  const about = useRef<HTMLParagraphElement>(null)
  const table = useRef<HTMLTableElement>(null)
  const [said, setSaid] = useState<Record<number, Said>>({})
  // The rows whose Try Again is on its way
  const [busy, setBusy] = useState<ReadonlySet<number>>(new Set())
  useKeptFocus(table, about, { attribute: 'doc', toNextRow: true })

  const say = (row: A['IndexFailure'], next: Omit<Said, 'against'> | undefined) =>
    setSaid((all) => {
      const rest = { ...all }
      if (next === undefined) delete rest[row.document.id]
      else rest[row.document.id] = { ...next, against: rowState(row) }
      return rest
    })

  async function retry(row: A['IndexFailure']) {
    const docNumber = row.document.docNumber
    const id = row.document.id
    if (docNumber === null || busy.has(id)) return
    setBusy((all) => new Set(all).add(id))
    say(row, undefined)
    try {
      const outcome = await retryText(api, docNumber)
      say(row, { outcome })
      toast(outcomeToast(outcome, documentWords(row.document)))
      indexChanged(queryClient)
    } catch (error) {
      say(row, { failure: error })
      // One with no answer from the server may have been read meanwhile: everything is read again
      if (!(error instanceof ApiError)) indexChanged(queryClient)
      else if (isOutOfDate(error)) countsStale(queryClient)
    } finally {
      setBusy((all) => {
        const left = new Set(all)
        left.delete(id)
        return left
      })
    }
  }

  let body
  if (listing.isError && listing.total === undefined) body = <ErrorPanel error={listing.error} onRetry={listing.refetch} />
  else if (listing.items.length === 0) body = <p className={styles.muted}>{listing.isPending ? t('common.loading') : t('admin.searchIndex.unreadable.none')}</p>
  else {
    body = (
      <>
        <TableBox className={styles.tableBox}>
          <PlainTable ref={table} className={styles.table} aria-label={t('admin.searchIndex.tab.unreadable')} wrap="never">
            <thead>
              <tr>
                <th scope="col">{t('admin.searchIndex.column.docNumber')}</th>
                <th scope="col">{t('admin.searchIndex.column.title')}</th>
                <th scope="col">{t('admin.searchIndex.column.matter')}</th>
                <th scope="col">{t('admin.searchIndex.column.reason')}</th>
                <th scope="col">{t('admin.searchIndex.column.when')}</th>
                <th scope="col">
                  <VisuallyHidden>{t('admin.searchIndex.column.actions')}</VisuallyHidden>
                </th>
              </tr>
            </thead>
            <tbody>
              {listing.items.map((row) => (
                <UnreadableRow key={row.document.id} row={row} said={said[row.document.id]} busy={busy.has(row.document.id)} retry={(one) => void retry(one)} />
              ))}
            </tbody>
          </PlainTable>
        </TableBox>
        <ShowMore listing={listing} fallback={about} />
      </>
    )
  }

  return (
    <div className={styles.tab}>
      <p ref={about} tabIndex={-1} className={styles.about}>
        {t('admin.searchIndex.unreadable.about')}
      </p>
      <StaleNote failed={listing.isError && listing.total !== undefined} onRetry={listing.refetch} />
      {body}
    </div>
  )
}
