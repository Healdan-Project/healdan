// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import type { components } from '@healdan/api'
import { CheckGroup, IconButton, RadioChoices, t, type Choice, type StringKey } from '@healdan/ui'
import { choicesFor } from './choices'
import { DayRange, useDayRange } from './DayRange'
import { PropertyFilterRows } from './PropertyFilterRows'
import type { PropertyColumn } from './propertyFilters'
import { datePresets, fileTypes, type Filters, type MultiFilter } from './useFilters'
import styles from './filters.module.css'

type S = components['schemas']

export interface FiltersPanelProps {
  filters: Filters
  /** Each option's count; undefined while they are asked for */
  facets?: S['Facets']
  /** The counts couldn't be had: the options show without them */
  unavailable?: boolean
  /** The counts shown are the last ones, while new ones are asked for */
  busy?: boolean
  /** A search offers Client and {matter} as well; a folder is in one already */
  context: 'folder' | 'search'
  /** Clients' names by number, as far as known, for a ticked one the counts don't offer */
  clients?: ReadonlyMap<string, string>
  /** Matters' names by number, as far as known, for a ticked one the counts don't offer */
  matters?: ReadonlyMap<string, string>
  /** In a folder: the custom properties it offers, which of their rows are open, people's names by username, as far as known, and how many times Clear All was pressed */
  properties?: { columns: PropertyColumn[]; open: ReadonlySet<string>; onOpenChange: (id: string, open: boolean) => void; people?: ReadonlyMap<string, string>; clears?: number }
  onChange: (patch: Partial<Filters>) => void
  onClose: () => void
}

/** What an option is called: the file kinds have words of their own. */
export function typeLabel(value: string): string {
  return fileTypes.some((kind) => kind === value) ? t(`filters.type.${value}` as StringKey) : value
}

const presetChoices: Choice[] = [
  { value: 'any', label: t('filters.date.any') },
  ...datePresets.map((preset) => ({ value: preset, label: t(`filters.date.${preset}` as StringKey) })),
  { value: 'between', label: t('filters.date.between') },
]

/** Filters, in the right region: Edit Date, then a tick list for each of the others, each option with its count, then a folder's custom properties. */
export function FiltersPanel({ filters, facets, unavailable, busy, context, clients, matters, properties, onChange, onClose }: FiltersPanelProps) {
  // Between… chosen but no day given yet is no filter, so it isn't in the address; the panel remembers it.
  const [between, setBetween] = useState(false)
  const range = useDayRange(filters, onChange, () => setBetween(false))
  const date = range.draft.from || range.draft.to || between ? 'between' : (filters.edited ?? 'any')

  function chooseDate(value: string) {
    if (value === 'between') {
      setBetween(true)
      onChange({ edited: undefined })
      return
    }
    setBetween(false)
    onChange({ edited: value === 'any' ? undefined : (datePresets.find((preset) => preset === value) ?? undefined), from: undefined, to: undefined })
  }

  function group(kind: MultiFilter, label: string, offered: { value: string; label: string; count: number }[] | undefined, name: (value: string) => string = (value) => value) {
    const choices = choicesFor(offered, filters[kind], name, facets?.partial === true)
    if (choices.length === 0) return null
    return <CheckGroup key={kind} label={label} choices={choices} value={filters[kind]} onChange={(value) => onChange({ [kind]: value })} />
  }

  return (
    <div className={styles.panel}>
      <div className={styles.head}>
        <h2 className={styles.title}>{t('filters.title')}</h2>
        <IconButton variant="quiet" icon="close" label={t('filters.close')} onPress={onClose} />
      </div>
      {facets?.partial && <p className={styles.note}>{t('filters.partial')}</p>}
      <div className={styles.group}>
        <RadioChoices label={t('filters.editDate')} choices={presetChoices} value={date} onChange={chooseDate} />
        {date === 'between' && (
          <div className={styles.betweenDays}>
            <DayRange {...range} />
          </div>
        )}
      </div>
      <div aria-busy={busy || undefined} className={busy ? styles.busy : undefined}>
        {[
          group('type', t('filters.type'), facets?.type?.map(({ value, count }) => ({ value, label: typeLabel(value), count })), typeLabel),
          group('author', t('filters.author'), facets?.author?.map(({ value, displayName, count }) => ({ value, label: displayName, count }))),
          group('class', t('filters.class'), facets?.class?.map(({ value, count }) => ({ value, label: value, count }))),
          ...(context === 'search'
            ? [
                group('client', t('filters.client'), facets?.client?.map(({ value, displayName, count }) => ({ value, label: displayName, count })), (value) => clients?.get(value) ?? value),
                group('matter', t('filters.matter'), facets?.matter?.map(({ value, displayName, count }) => ({ value, label: displayName, count })), (value) => matters?.get(value) ?? value),
              ]
            : []),
        ].map((one, i) => one && <div key={i} className={styles.group}>{one}</div>)}
      </div>
      {context === 'folder' && properties && properties.columns.length > 0 && (
        <div className={styles.group}>
          <PropertyFilterRows {...properties} filters={filters.properties} facets={facets} busy={busy} onChange={(patch) => onChange({ properties: patch })} />
        </div>
      )}
      {!facets && <p className={styles.note}>{unavailable ? t('filters.unavailable') : t('common.loading')}</p>}
    </div>
  )
}
