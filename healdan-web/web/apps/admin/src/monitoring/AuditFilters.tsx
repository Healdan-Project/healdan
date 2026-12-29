// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState, type ReactNode } from 'react'
import type { adminComponents } from '@healdan/api'
import { idFrom } from '@healdan/shell'
import { CheckGroup, DatePicker, daysText, FiltersGroup, formatList, TextField, type FilterChip } from '@healdan/ui'
import { FilterStack } from '../lists/ListFilters'
import { useChosen } from '../lists/useChosen'
import { useWords } from '../lists/useWords'
import { MatterPicker, matterLabel } from '../pickers/MatterPicker'
import { useMatterNamed, usePersonNamed } from '../pickers/named'
import { PersonPicker } from '../pickers/PersonPicker'
import { t } from '../strings'
import type { AuditSearch } from '../views/AuditView'
import { auditKinds, inKindOrder, kindLabel } from './text'
import styles from './Audit.module.css'

type A = adminComponents['schemas']

export interface KindsFilterProps {
  /** The kinds a person may tick, in the server's order */
  offered: readonly A['AuditKind'][]
  /** The kinds ticked; none is every kind */
  value: readonly A['AuditKind'][]
  onChange: (kinds: A['AuditKind'][] | undefined) => void
  /** One under the other, as the Filters pane has them, not in a row as an Activity tab does */
  stacked?: boolean
}

/** The kinds of row kept, as tick boxes: none ticked keeps every kind. The kinds go out in the server's order. */
export function KindsFilter({ offered, value, onChange, stacked = false }: KindsFilterProps) {
  return (
    <div className={stacked ? undefined : styles.kinds}>
      <CheckGroup
        label={t('admin.audit.kinds')}
        choices={offered.map((kind) => ({ value: kind, label: kindLabel(kind) }))}
        value={[...value]}
        onChange={(next) => onChange(inKindOrder(next))}
      />
    </div>
  )
}

export interface DaysFilterProps {
  /** The first and the last day, as 2026-11-02 */
  from?: string
  to?: string
  onChange: (next: { from?: string; to?: string }) => void
}

/**
 * From Date and To Date, the first and the last day, in the browser's time zone. A To Date before the From Date keeps no
 * row, which the To Date says, and its calendar offers no day before the From Date.
 */
export function DaysFilter({ from, to, onChange }: DaysFilterProps) {
  const backwards = from !== undefined && to !== undefined && to < from
  return (
    <>
      <div className={styles.day}>
        <DatePicker label={t('admin.audit.from')} value={from} onChange={(next) => onChange({ from: next })} />
      </div>
      <div className={styles.day}>
        <DatePicker label={t('admin.audit.to')} value={to} min={from} error={backwards ? t('admin.audit.toBeforeFrom') : undefined} onChange={(next) => onChange({ to: next })} />
      </div>
    </>
  )
}

/**
 * The doc # the words box holds, as a safe integer: a bare number, or one after `#`, as each row's Detail writes a doc #
 * (`# 10388`); anything else is words
 */
function docNumberIn(words: string): number | undefined {
  const number = /^#?\s*(\d+)$/.exec(words)?.[1]
  return number === undefined ? undefined : idFrom(number)
}

/**
 * The Audit Trail's filters (spec 8.8). One box above the list finds a doc #, a name or an address, a bare number being a
 * doc # and anything else words, sent once the typing pauses. The Filters pane has the kinds; a person and a matter, each a
 * search (P5-R23) showing who or what is chosen, by name, from the address too, and emptied to take it off; and the first
 * and the last day. `chips` are those in use, which `remove` and `clear` take off; what's typed in the box stays.
 */
export function useAuditFilters(search: AuditSearch, onChange: (next: Partial<AuditSearch>) => void): { find: ReactNode; controls: ReactNode; chips: FilterChip[]; remove: (id: string) => void; clear: () => void } {
  // The person and the matter the address names, by name: as picked here, else as the server names them by id
  const [chosenPerson, choosePerson] = useChosen<A['PersonBrief']>(search.user)
  const [chosenMatter, chooseMatter] = useChosen<A['MatterBrief']>(search.matter)
  const namedPerson = usePersonNamed(search.user, chosenPerson === undefined)
  const namedMatter = useMatterNamed(search.matter, chosenMatter === undefined)
  const person = chosenPerson !== undefined ? chosenPerson : search.user === undefined ? null : namedPerson
  const matter = chosenMatter !== undefined ? chosenMatter : search.matter === undefined ? null : namedMatter

  // The doc # as it was typed (`# 10388`), which the box goes on showing once the address names that doc #
  const [typedDoc, setTypedDoc] = useState<string>()
  const docText = search.doc === undefined ? undefined : typedDoc !== undefined && docNumberIn(typedDoc) === search.doc ? typedDoc : String(search.doc)
  const words = useWords(docText ?? search.q ?? '', (typed) => {
    const doc = docNumberIn(typed)
    setTypedDoc(doc === undefined ? undefined : typed)
    onChange(doc !== undefined ? { doc, q: undefined } : { doc: undefined, q: typed === '' ? undefined : typed })
  })

  const chips: FilterChip[] = []
  if (search.kind !== undefined) chips.push({ id: 'kind', name: t('admin.audit.kinds'), text: formatList(search.kind.map(kindLabel)) })
  if (search.user !== undefined) chips.push({ id: 'user', name: t('admin.audit.person'), text: person?.name ?? '…' })
  if (search.matter !== undefined) chips.push({ id: 'matter', name: t('admin.matterPicker.label'), text: matter === null ? '…' : matterLabel(matter) })
  const days = daysText(search)
  if (days !== undefined) chips.push({ id: 'days', name: t('admin.audit.days'), text: days })

  function take(ids: readonly string[]) {
    if (ids.includes('user')) choosePerson(null)
    if (ids.includes('matter')) chooseMatter(null)
    onChange(Object.fromEntries(ids.flatMap((id) => (id === 'days' ? ['from', 'to'] : [id])).map((id) => [id, undefined])))
  }

  return {
    find: <TextField label={t('admin.audit.text')} value={words.text} onChange={words.type} />,
    controls: (
      <>
        <FiltersGroup>
          <KindsFilter stacked offered={auditKinds} value={search.kind ?? []} onChange={(kind) => onChange({ kind })} />
        </FiltersGroup>
        <FiltersGroup>
          {/* Over the Users list, so whoever matches is offered, those who have left too, then the deleted people, whose
              rows stay theirs (issue #340, the design's D8) */}
          <PersonPicker
            label={t('admin.audit.person')}
            accounts="users-and-deleted"
            value={person}
            onChange={(next) => {
              choosePerson(next)
              onChange({ user: next?.id })
            }}
          />
        </FiltersGroup>
        <FiltersGroup>
          <MatterPicker
            value={matter}
            onChange={(next) => {
              chooseMatter(next)
              onChange({ matter: next?.id })
            }}
          />
        </FiltersGroup>
        <FiltersGroup>
          <FilterStack>
            <DaysFilter from={search.from} to={search.to} onChange={onChange} />
          </FilterStack>
        </FiltersGroup>
      </>
    ),
    chips,
    remove: (id) => take([id]),
    clear: () => take(['kind', 'user', 'matter', 'days']),
  }
}
