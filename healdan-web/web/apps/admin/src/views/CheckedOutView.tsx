// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useNavigate } from '@tanstack/react-router'
import { useCallback, useId, useMemo, useRef, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { ErrorPanel, FiltersBeside, FiltersFunnel, useFiltersBeside } from '@healdan/shell'
import { Button, FilterChips, FiltersGroup, PageHead, RadioChoices, Table, type FilterChip, type TableSort } from '@healdan/ui'
import { routes, searchId } from '../addresses'
import { useFocusWhenGone } from '../focus'
import type { SortOrder } from '../lists/usePagedList'
import { useChosen } from '../lists/useChosen'
import { useListWidths } from '../lists/useListColumns'
import { checkoutColumns, checkoutRowOf } from '../monitoring/checkoutColumns'
import { checkoutsChanged, isCheckoutSort, olderThanDays, useCheckoutList, type CheckoutSort } from '../monitoring/checkoutsAndSessions'
import { releasableOf, ReleaseDialog, type Releasable } from '../monitoring/ReleaseDialog'
import { StaleNote } from '../people/StaleNote'
import { MatterPicker, matterLabel } from '../pickers/MatterPicker'
import { useMatterNamed, usePersonNamed } from '../pickers/named'
import { PersonPicker } from '../pickers/PersonPicker'
import { plural, t } from '../strings'
import styles from '../matters/Matters.module.css'

type A = adminComponents['schemas']

/** What Checked Out's address holds: the person and the matter it filters by, by id, how old, in days, and its order */
export interface CheckedOutSearch {
  user?: number
  matter?: number
  olderThan?: number
  sort?: CheckoutSort
  order?: SortOrder
}

/**
 * The address's parameters Checked Out reads; anything else, or anything that isn't what it should be (an age Older Than
 * doesn't offer among them), is left out. The ids may come as numbers, as the router validated them before.
 */
export function checkedOutSearch(search: Record<string, unknown>): CheckedOutSearch {
  const olderThan = searchId(search.olderThan)
  return {
    user: searchId(search.user),
    matter: searchId(search.matter),
    olderThan: olderThanDays.some((days) => days === olderThan) ? olderThan : undefined,
    sort: isCheckoutSort(search.sort) ? search.sort : undefined,
    order: search.order === 'asc' || search.order === 'desc' ? search.order : undefined,
  }
}

/**
 * Monitoring's Checked Out, at /admin/checked-out (Stage 2 spec 7.10, 03-the-rest.html): everyone's check-outs, oldest
 * first until another column is sorted by, on the server, 100 at a time, each with who has it checked out and what holds
 * it, one over 30 days old marked; filtered, in the Filters pane, by a person and a matter, each a search, and by Older
 * Than, the filters and order in the address. Release… on a row, or Release Chosen… on the rows chosen, asks first in the words a person's
 * page uses and releases each as that page does (`monitoring/ReleaseDialog`). While a new read fails, the rows it had
 * stay, with a note.
 */
export function CheckedOutView({ search }: { search: CheckedOutSearch }) {
  const navigate = useNavigate({ from: routes.checkedOut })
  const queryClient = useQueryClient()
  const headingId = useId()
  const heading = useRef<HTMLHeadingElement>(null)
  const [releasing, setReleasing] = useState<Releasable[]>()
  // The doc #s the last release took off the list, until the list is read without them
  const [released, setReleased] = useState<ReadonlySet<number>>(new Set())
  const [chosen, setChosen] = useState<Set<string>>(new Set())
  const onRelease = useCallback((checkout: A['CheckoutRow']) => setReleasing([releasableOf(checkout)]), [])
  const columns = useMemo(() => checkoutColumns(onRelease), [onRelease])
  const widths = useListWidths('checkouts', columns)
  const listing = useCheckoutList({ user: search.user, matter: search.matter, olderThan: search.olderThan, sort: search.sort, order: search.order })
  const filtered = search.user !== undefined || search.matter !== undefined || search.olderThan !== undefined

  // The person and the matter the address names, by name: as picked here, else as the server names them by id
  const [chosenPerson, choosePerson] = useChosen<A['PersonBrief']>(search.user)
  const [chosenMatter, chooseMatter] = useChosen<A['MatterBrief']>(search.matter)
  const namedPerson = usePersonNamed(search.user, chosenPerson === undefined)
  const namedMatter = useMatterNamed(search.matter, chosenMatter === undefined)
  const person = chosenPerson !== undefined ? chosenPerson : search.user === undefined ? null : namedPerson
  const matter = chosenMatter !== undefined ? chosenMatter : search.matter === undefined ? null : namedMatter

  /**
   * The address with `change` made, kept in place of the one before: an order or a filter isn't a step of its own. The
   * rows chosen are let go, as another list is coming.
   */
  function change(next: Partial<CheckedOutSearch>) {
    setChosen(new Set())
    void navigate({ to: routes.checkedOut, search: (prev) => ({ ...prev, ...next }), replace: true })
  }

  const rows = useMemo(() => listing.items.map(checkoutRowOf), [listing.items])
  // Once the rows released have gone from the list, the focus their Release had goes to the heading
  useFocusWhenGone(
    releasing === undefined && released.size > 0 && listing.total !== undefined && !listing.items.some((checkout) => released.has(checkout.docNumber)),
    heading,
  )
  // Only rows still listed stay chosen
  const chosenRows = listing.items.filter((checkout) => chosen.has(String(checkout.docNumber)))
  const shown: TableSort = { column: search.sort ?? 'since', direction: search.order === 'desc' ? 'descending' : 'ascending' }
  const kept = listing.total !== undefined

  function sortBy(next: TableSort) {
    if (!isCheckoutSort(next.column)) return
    change({ sort: next.column, order: next.direction === 'descending' ? 'desc' : 'asc' })
  }

  const empty = listing.isPending ? t('common.loading') : <p className={styles.empty}>{t(filtered ? 'admin.checkedOut.noneMatch' : 'admin.checkedOut.none')}</p>

  const filters = useFiltersBeside()
  const chips: FilterChip[] = []
  if (search.user !== undefined) chips.push({ id: 'user', name: t('admin.checkedOut.person'), text: person?.name ?? '…' })
  if (search.matter !== undefined) chips.push({ id: 'matter', name: t('admin.matterPicker.label'), text: matter === null ? '…' : matterLabel(matter) })
  if (search.olderThan !== undefined) chips.push({ id: 'olderThan', name: t('admin.checkedOut.olderThan'), text: t('admin.checkedOut.days', { n: search.olderThan }) })

  function remove(ids: readonly string[]) {
    if (ids.includes('user')) choosePerson(null)
    if (ids.includes('matter')) chooseMatter(null)
    change(Object.fromEntries(ids.map((id) => [id, undefined])))
  }

  const controls = (
    <>
      <FiltersGroup>
        {/* Over the Users list, so whoever matches is offered, those who have left too */}
        <PersonPicker
          label={t('admin.checkedOut.person')}
          accounts="users"
          value={person}
          onChange={(next) => {
            choosePerson(next)
            change({ user: next?.id })
          }}
        />
      </FiltersGroup>
      <FiltersGroup>
        <MatterPicker
          value={matter}
          onChange={(next) => {
            chooseMatter(next)
            change({ matter: next?.id })
          }}
        />
      </FiltersGroup>
      <FiltersGroup>
        <RadioChoices
          label={t('admin.checkedOut.olderThan')}
          choices={[{ value: '', label: t('admin.checkedOut.anyAge') }, ...olderThanDays.map((days) => ({ value: String(days), label: t('admin.checkedOut.days', { n: days }) }))]}
          value={search.olderThan === undefined ? '' : String(search.olderThan)}
          onChange={(value) => change({ olderThan: searchId(value) })}
        />
      </FiltersGroup>
    </>
  )

  return (
    <FiltersBeside filters={filters} controls={controls}>
      <div className={styles.view}>
        <PageHead
          title={t('admin.checkedOut.title')}
          titleId={headingId}
          titleRef={heading}
          count={!listing.isStale && listing.total !== undefined && plural('admin.checkedOut.count', listing.total)}
          actions={
            <>
              <Button isDisabled={chosenRows.length === 0} onPress={() => setReleasing(chosenRows.map(releasableOf))}>
                {t('admin.checkedOut.releaseChosen')}
              </Button>
              <FiltersFunnel filters={filters} active={chips.length} />
            </>
          }
        />
        <StaleNote failed={listing.isError && kept} onRetry={listing.refetch} />
        <FilterChips chips={chips} onRemove={(id) => remove([id])} onClear={() => remove(['user', 'matter', 'olderThan'])} onEmpty={filters.focusButton} />
        {listing.isError && !kept ? (
          <ErrorPanel error={listing.error} onRetry={listing.refetch} />
        ) : (
          <Table
            aria-labelledby={headingId}
            columns={columns}
            {...widths}
            rows={rows}
            selectionMode="multiple"
            selection={chosen}
            onSelectionChange={setChosen}
            sort={shown}
            onSort={sortBy}
            loadMore={listing.loadMore}
            isLoadingMore={listing.isLoadingMore}
            total={listing.total}
            empty={empty}
            busy={listing.isStale}
          />
        )}
        {releasing !== undefined && (
          <ReleaseDialog
            checkouts={releasing}
            onDone={(gone) => {
              const keys = new Set(gone.map((one) => String(one.docNumber)))
              setChosen((before) => new Set([...before].filter((key) => !keys.has(key))))
              setReleased(new Set(gone.map((one) => one.docNumber)))
              checkoutsChanged(
                queryClient,
                gone.map((one) => one.holder.id),
              )
            }}
            onClose={() => setReleasing(undefined)}
          />
        )}
      </div>
    </FiltersBeside>
  )
}
