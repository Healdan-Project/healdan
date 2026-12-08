// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useCallback, useId, useMemo, useRef, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { ErrorPanel } from '@healdan/shell'
import { Button, formatCount, Table, TextField } from '@healdan/ui'
import { useFocusWhenGone } from '../focus'
import { useListWidths } from '../lists/useListColumns'
import { useRowsHeight } from '../lists/useRowsHeight'
import { StaleNote } from '../people/StaleNote'
import { typed, useDebounced } from '../pickers/typing'
import { t } from '../strings'
import { linkedColumns, linkedRowOf } from './columns'
import { useLinkedPeople } from './queries'
import { providerName } from './text'
import { UnlinkDialog, UnlinkEveryoneDialog } from './UnlinkDialog'
import styles from './SignIn.module.css'

type A = adminComponents['schemas']

/** The rows the list shows before it scrolls inside */
const ROWS_SHOWN = 12

/**
 * A provider's Linked People (spec 7.1): each person linked to it, by username as the server sorts them, 100 at a time, the
 * next as the end of the list comes into view, with how they were linked, when, and their last sign-in through it, their
 * name opening their page; found by the words typed (a name or a username), on the server. Unlink… on a row and Unlink
 * Everyone… above ask first (spec 7.2). Once the person unlinked has gone from the list, the focus goes to the section's
 * heading. While a new read fails, the list it had stays, with a note.
 */
export function LinkedPeople({ provider }: { provider: Pick<A['SignInProvider'], 'id' | 'label' | 'linked'> }) {
  const headingId = useId()
  const heading = useRef<HTMLHeadingElement>(null)
  const [text, setText] = useState('')
  const words = useDebounced(typed(text))
  const listing = useLinkedPeople(provider.id, words)
  const [unlinking, setUnlinking] = useState<A['LinkedPerson']>()
  const [everyone, setEveryone] = useState(false)
  const [unlinked, setUnlinked] = useState<number>()
  const people = listing.items
  const kept = listing.total !== undefined
  useFocusWhenGone(unlinking === undefined && !everyone && unlinked !== undefined && kept && !people.some((person) => person.userId === unlinked), heading)
  const onUnlink = useCallback((person: A['LinkedPerson']) => setUnlinking(person), [])
  const columns = useMemo(() => linkedColumns(onUnlink), [onUnlink])
  const widths = useListWidths('linkedPeople', columns)
  const rows = useMemo(() => people.map(linkedRowOf), [people])
  const { boxRef, height } = useRowsHeight(rows.length, ROWS_SHOWN)
  const name = providerName(provider.label)

  function list() {
    if (listing.isError && !kept) return <ErrorPanel error={listing.error} onRetry={listing.refetch} />
    if (listing.isPending) return <p className={styles.note}>{t('common.loading')}</p>
    if (people.length === 0) return <p className={styles.line}>{t(words === '' ? 'admin.linked.none' : 'admin.linked.noneMatch')}</p>
    return (
      <div ref={boxRef} className={styles.peopleList} style={{ height }}>
        <Table
          aria-label={t('admin.linked.list', { name })}
          columns={columns}
          {...widths}
          rows={rows}
          selectionMode="none"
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
      <h2 id={headingId} ref={heading} tabIndex={-1}>
        {t('admin.provider.tab.people', { n: provider.linked })}
      </h2>
      <StaleNote failed={listing.isError && kept} onRetry={listing.refetch} />
      <div className={styles.peopleHead}>
        <div role="group" aria-label={t('admin.linked.filters')}>
          <TextField label={t('admin.linked.text')} value={text} onChange={setText} />
        </div>
        {provider.linked > 0 && <Button onPress={() => setEveryone(true)}>{t('admin.linked.unlinkAll')}</Button>}
      </div>
      {list()}
      {listing.loadMore !== undefined && <p className={styles.note}>{t('admin.linked.shown', { shown: formatCount(people.length), total: formatCount(listing.total ?? people.length) })}</p>}
      <p className={styles.note}>{t('admin.linked.note')}</p>
      {unlinking !== undefined && (
        <UnlinkDialog
          person={{ id: unlinking.userId, name: unlinking.name }}
          provider={{ id: provider.id, label: provider.label }}
          onDone={() => {
            setUnlinked(unlinking.userId)
            setUnlinking(undefined)
          }}
        />
      )}
      {everyone && <UnlinkEveryoneDialog provider={{ id: provider.id, label: provider.label }} linked={provider.linked} onDone={() => setEveryone(false)} />}
    </section>
  )
}
