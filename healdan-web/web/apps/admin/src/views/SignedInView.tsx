// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useNavigate } from '@tanstack/react-router'
import { useCallback, useId, useMemo, useRef, useState } from 'react'
import { ApiError, apiPath, type adminComponents } from '@healdan/api'
import { ErrorPanel, FiltersBeside, FiltersFunnel, useApi, useFiltersBeside } from '@healdan/shell'
import { FilterChips, FiltersGroup, Note, PageHead, RadioChoices, Table, toast, type FilterChip, type TableSort } from '@healdan/ui'
import { routes, searchId } from '../addresses'
import { Confirm } from '../dialogs/Confirm'
import { useFocusWhenGone } from '../focus'
import type { SortOrder } from '../lists/usePagedList'
import { useChosen } from '../lists/useChosen'
import { useListWidths } from '../lists/useListColumns'
import { isSessionSort, isSessionThrough, sessionsChanged, sessionThroughs, useSessionList, type SessionSort } from '../monitoring/checkoutsAndSessions'
import { sessionColumns, sessionRowOf, throughWords } from '../monitoring/sessionColumns'
import { StaleNote } from '../people/StaleNote'
import { usePersonNamed } from '../pickers/named'
import { PersonPicker } from '../pickers/PersonPicker'
import { plural, t } from '../strings'
import styles from '../matters/Matters.module.css'
import people from '../people/People.module.css'

type A = adminComponents['schemas']

/** What Signed In's address holds: the person it filters by, by id, what they're signed in through, and its order */
export interface SignedInSearch {
  user?: number
  through?: A['SessionRow']['through']
  sort?: SessionSort
  order?: SortOrder
}

/** The address's parameters Signed In reads; anything else, or anything that isn't what it should be, is left out */
export function signedInSearch(search: Record<string, unknown>): SignedInSearch {
  return {
    user: searchId(search.user),
    through: isSessionThrough(search.through) ? search.through : undefined,
    sort: isSessionSort(search.sort) ? search.sort : undefined,
    order: search.order === 'asc' || search.order === 'desc' ? search.order : undefined,
  }
}

/**
 * Sign Out's question and what it does (Stage 2 spec 7.11): `DELETE /v1/admin/sessions/{key}`, which ends a browser's
 * session, or revokes a device's sign-in, as Revoke on the person's page does. A session that had ended meanwhile, or
 * before a restart, whose key the server no longer knows (`404`), is said in a toast and the list is read again, the
 * question closed; anything else, the refusal of the session the administrator is using among it, stays in the question.
 */
function SignOutQuestion({ session, onDone, onClose }: { session: A['SessionRow']; onDone: () => void; onClose: () => void }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const name = session.person.name
  const browser = session.through === 'browser'
  const device = throughWords(session)

  async function signOut() {
    try {
      await api.send('DELETE', apiPath`/v1/admin/sessions/${session.key}`)
      toast(browser ? t('admin.signedIn.doneBrowser', { name }) : t('admin.signedIn.doneDevice', { name, device }))
    } catch (failure) {
      if (!(failure instanceof ApiError && failure.status === 404)) throw failure
      toast(t('admin.signedIn.gone', { name }))
    } finally {
      sessionsChanged(queryClient, session.person.id)
      onDone()
    }
  }

  return (
    <Confirm
      title={browser ? t('admin.signedIn.titleBrowser', { name }) : t('admin.signedIn.titleDevice', { name, device })}
      confirm={t('admin.signedIn.confirm')}
      run={signOut}
      onClose={onClose}
    >
      <p className={people.line}>{browser ? t('admin.signedIn.lineBrowser', { name }) : t('admin.signedIn.lineDevice', { name, device })}</p>
    </Confirm>
  )
}

/**
 * Monitoring's Signed In, at /admin/signed-in (Stage 2 spec 7.11, 03-the-rest.html): the sessions open now on this
 * server, by person until another column is sorted by, on the server, 100 at a time, each with what it's signed in
 * through, when, how lately and from where; filtered, in the Filters pane, by a person, a search, and by what they're
 * signed in through, the filters and order in the address. Sign Out on a row asks first, then ends that one session; the administrator's own
 * has no button. Sign Out Everywhere stays on the person's page, which the note says. While a new read fails, the rows
 * it had stay, with a note.
 */
export function SignedInView({ search }: { search: SignedInSearch }) {
  const navigate = useNavigate({ from: routes.signedIn })
  const headingId = useId()
  const heading = useRef<HTMLHeadingElement>(null)
  const [signingOut, setSigningOut] = useState<A['SessionRow']>()
  // The session the last Sign Out was for, until the list is read without it
  const [signedOut, setSignedOut] = useState<string>()
  const onSignOut = useCallback((session: A['SessionRow']) => setSigningOut(session), [])
  const columns = useMemo(() => sessionColumns(onSignOut), [onSignOut])
  const widths = useListWidths('sessions', columns)
  const listing = useSessionList({ user: search.user, through: search.through, sort: search.sort, order: search.order })
  const filtered = search.user !== undefined || search.through !== undefined

  const [chosenPerson, choosePerson] = useChosen<A['PersonBrief']>(search.user)
  const namedPerson = usePersonNamed(search.user, chosenPerson === undefined)
  const person = chosenPerson !== undefined ? chosenPerson : search.user === undefined ? null : namedPerson

  /** The address with `change` made, kept in place of the one before: an order or a filter isn't a step of its own */
  function change(next: Partial<SignedInSearch>) {
    void navigate({ to: routes.signedIn, search: (prev) => ({ ...prev, ...next }), replace: true })
  }

  const rows = useMemo(() => listing.items.map(sessionRowOf), [listing.items])
  // Once the session signed out has gone from the list, the focus its Sign Out had goes to the heading
  useFocusWhenGone(signingOut === undefined && signedOut !== undefined && listing.total !== undefined && !listing.items.some((session) => session.key === signedOut), heading)
  const shown: TableSort = { column: search.sort ?? 'person', direction: search.order === 'desc' ? 'descending' : 'ascending' }
  const kept = listing.total !== undefined

  function sortBy(next: TableSort) {
    if (!isSessionSort(next.column)) return
    change({ sort: next.column, order: next.direction === 'descending' ? 'desc' : 'asc' })
  }

  const empty = listing.isPending ? t('common.loading') : <p className={styles.empty}>{t(filtered ? 'admin.signedIn.noneMatch' : 'admin.signedIn.none')}</p>

  const filters = useFiltersBeside()
  const throughName = (through: A['SessionRow']['through']) => t(through === 'browser' ? 'admin.signedIn.throughBrowser' : 'admin.signedIn.throughDevice')
  const chips: FilterChip[] = []
  if (search.user !== undefined) chips.push({ id: 'user', name: t('admin.signedIn.person'), text: person?.name ?? '…' })
  if (search.through !== undefined) chips.push({ id: 'through', name: t('admin.signedIn.through'), text: throughName(search.through) })

  function remove(ids: readonly string[]) {
    if (ids.includes('user')) choosePerson(null)
    change(Object.fromEntries(ids.map((id) => [id, undefined])))
  }

  const controls = (
    <>
      <FiltersGroup>
        <PersonPicker
          label={t('admin.signedIn.person')}
          accounts="users"
          value={person}
          onChange={(next) => {
            choosePerson(next)
            change({ user: next?.id })
          }}
        />
      </FiltersGroup>
      <FiltersGroup>
        <RadioChoices
          label={t('admin.signedIn.through')}
          choices={[{ value: '', label: t('admin.signedIn.throughAny') }, ...sessionThroughs.map((through) => ({ value: through, label: throughName(through) }))]}
          value={search.through ?? ''}
          onChange={(value) => change({ through: isSessionThrough(value) ? value : undefined })}
        />
      </FiltersGroup>
    </>
  )

  return (
    <FiltersBeside filters={filters} controls={controls}>
      <div className={styles.view}>
        <PageHead
          title={t('admin.signedIn.title')}
          titleId={headingId}
          titleRef={heading}
          count={!listing.isStale && listing.total !== undefined && plural('admin.signedIn.count', listing.total)}
          actions={<FiltersFunnel filters={filters} active={chips.length} />}
        />
        <StaleNote failed={listing.isError && kept} onRetry={listing.refetch} />
        <FilterChips chips={chips} onRemove={(id) => remove([id])} onClear={() => remove(['user', 'through'])} onEmpty={filters.focusButton} />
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
            loadMore={listing.loadMore}
            isLoadingMore={listing.isLoadingMore}
            total={listing.total}
            empty={empty}
            busy={listing.isStale}
          />
        )}
        <Note>{t('admin.signedIn.note')}</Note>
        {signingOut !== undefined && <SignOutQuestion session={signingOut} onDone={() => setSignedOut(signingOut.key)} onClose={() => setSigningOut(undefined)} />}
      </div>
    </FiltersBeside>
  )
}
