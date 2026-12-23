// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, type ReactNode } from 'react'
import type { components } from '@healdan/api'
import { CheckGroup, FilterRow, formatDay, formatList, formatNumber, NumberRange, t, TextField } from '@healdan/ui'
import { choicesFor } from './choices'
import { DayRange, useDayRange } from './DayRange'
import { filterKind, LONGEST_TEXT, MOST_PROPERTIES, type PropertyColumn, type PropertyFilterValue } from './propertyFilters'
import { useTypedFilter, type TypedProblems } from './useTypedFilter'
import styles from './filters.module.css'

type S = components['schemas']
type Names = ReadonlyMap<string, string>

/** None's value among the ticks: no property holds a blank one */
const NONE = ''

/** What a ticked value is called: a Yes or No by its word, a person by name as far as known, a List's option as it is */
function valueName({ type }: PropertyColumn, value: string, people: Names | undefined): string {
  if (type === 'boolean') return t(value === 'yes' ? 'filters.yes' : 'filters.no')
  return (type === 'user' && people?.get(value)) || value
}

/** What a filter is set to, in short, and how many more ticks it has than the one named; undefined for none */
function shortOf(column: PropertyColumn, value: PropertyFilterValue | undefined, people: Names | undefined): { text: string; more?: string } | undefined {
  const { values = [], none, text, min, max, from, to } = value ?? {}
  switch (filterKind(column)) {
    case 'ticks': {
      const [first, ...rest] = [...values.map((one) => valueName(column, one, people)), ...(none ? [t('filters.none')] : [])]
      if (first === undefined) return undefined
      return { text: first, more: rest.length > 0 ? t('filters.more', { n: rest.length }) : undefined }
    }
    case 'text':
      return text ? { text } : undefined
    case 'number':
      if (min && max) return { text: t('filters.number.range', { min: formatNumber(min), max: formatNumber(max) }) }
      if (min) return { text: t('filters.number.since', { min: formatNumber(min) }) }
      return max ? { text: t('filters.number.until', { max: formatNumber(max) }) } : undefined
    case 'date':
      if (from && to) return { text: t('filters.date.range', { from: formatDay(from), to: formatDay(to) }) }
      if (from) return { text: t('filters.date.since', { from: formatDay(from) }) }
      return to ? { text: t('filters.date.until', { to: formatDay(to) }) } : undefined
  }
}

/** A property's filter in short, as its chip says it: "Northgate Paper +2", "At least 500"; undefined for none */
export function summaryOf(column: PropertyColumn, value: PropertyFilterValue | undefined, people?: Names): string | undefined {
  const short = shortOf(column, value, people)
  return short && [short.text, short.more].filter((one) => one !== undefined).join(' ')
}

export interface PropertyFilterRowsProps {
  /** The properties offered, in the profile's order */
  columns: PropertyColumn[]
  /** Names the Classes of a property limited to some beside its label */
  showClasses?: boolean
  /** A line under the rows */
  note?: string
  filters: Record<string, PropertyFilterValue>
  facets?: S['Facets']
  /** The counts shown are the last ones, while new ones are asked for */
  busy?: boolean
  /** People's names by username, as far as known */
  people?: Names
  /** How many times Clear All was pressed, which empties what was typed and not yet sent */
  clears?: number
  /** The open rows' column ids, which the caller holds, as it asks for the open tick lists' counts */
  open: ReadonlySet<string>
  onOpenChange: (id: string, open: boolean) => void
  /** One property's whole new filter, by its column id; an empty one drops it */
  onChange: (patch: Record<string, PropertyFilterValue>) => void
}

/** The custom properties in the Filters panel, a folder's or a search's: a row for each, which opens to the control of its kind (spec 6.1). */
export function PropertyFilterRows({ columns, showClasses = false, note, filters, facets, busy, people, clears = 0, open, onOpenChange, onChange }: PropertyFilterRowsProps) {
  const headingId = useId()
  // The API takes ten properties at once. With ten set, the others' rows open to a word on why they offer nothing.
  const full = Object.keys(filters).length >= MOST_PROPERTIES
  return (
    <div role="group" aria-labelledby={headingId} className={styles.properties}>
      <h3 id={headingId} className={styles.propertiesHeading}>
        {t('filters.properties')}
      </h3>
      {full && <p className={styles.rowNote}>{t('filters.propertiesFull', { n: MOST_PROPERTIES })}</p>}
      {columns.map((column) => {
        const { id } = column
        const props: RowProps = {
          column,
          value: filters[id],
          people,
          showClasses,
          locked: full && !filters[id],
          open: open.has(id),
          onOpenChange: (next) => onOpenChange(id, next),
          onChange: (value) => onChange({ [id]: value }),
        }
        switch (filterKind(column)) {
          case 'ticks':
            return <TicksRow key={id} {...props} facets={facets} busy={busy} />
          case 'text':
          case 'number':
            return <TypedRow key={id} {...props} clears={clears} />
          case 'date':
            return (
              <Row key={id} {...props}>
                <Days {...props} />
              </Row>
            )
        }
      })}
      {note !== undefined && <p className={styles.rowNote}>{note}</p>}
    </div>
  )
}

interface RowProps {
  column: PropertyColumn
  value: PropertyFilterValue | undefined
  people?: Names
  showClasses: boolean
  /** Ten other properties are filtered already */
  locked: boolean
  open: boolean
  onOpenChange: (open: boolean) => void
  onChange: (value: PropertyFilterValue) => void
}

function Row({ column, value, people, showClasses, locked, open, onOpenChange, children }: RowProps & { children: ReactNode }) {
  const short = shortOf(column, value, people)
  return (
    <FilterRow label={column.label} labelNote={showClasses && column.classes ? formatList(column.classes) : undefined} summary={short?.text} summaryMore={short?.more} open={open} onOpenChange={onOpenChange}>
      {locked ? <p className={styles.rowNote}>{t('filters.propertyLocked')}</p> : children}
    </FilterRow>
  )
}

function TicksRow({ facets, busy, ...row }: RowProps & { facets?: S['Facets']; busy?: boolean }) {
  const { column, value, people, onChange } = row
  const counts = facets?.properties?.[column.id]
  const partial = facets?.partial === true
  const offered = counts?.options.map((option) => ({ value: option.value, label: option.displayName ?? valueName(column, option.value, people), count: option.count }))
  const none = counts && (counts.none ? [{ value: NONE, label: t('filters.none'), count: counts.none }] : [])
  const values = choicesFor(offered, value?.values ?? [], (one) => valueName(column, one, people), partial)
  // The API's order is by count, in which Yes and No would swap places as the counts change
  if (column.type === 'boolean') values.sort((a, b) => Number(b.value === 'yes') - Number(a.value === 'yes'))
  const choices = [
    ...values,
    ...choicesFor(none, value?.none ? [NONE] : [], () => t('filters.none'), partial),
  ]

  function tick(ticked: string[]) {
    const values = ticked.filter((one) => one !== NONE)
    onChange({ ...(values.length > 0 && { values }), ...(ticked.includes(NONE) && { none: true }) })
  }

  return (
    <Row {...row}>
      {choices.length > 0 && (
        <div aria-busy={busy || undefined} className={busy ? styles.busy : undefined}>
          <CheckGroup label={column.label} labelHidden choices={choices} value={[...(value?.values ?? []), ...(value?.none ? [NONE] : [])]} onChange={tick} />
        </div>
      )}
      {/* With no counts at all, the panel says so once, at its end */}
      {facets && !counts && busy && <p className={styles.rowNote}>{t('common.loading')}</p>}
      {facets && !busy && choices.length === 0 && <p className={styles.rowNote}>{t('filters.noValues')}</p>}
    </Row>
  )
}

const problemText = (problem: TypedProblems['max']) => problem && t(`filters.number.${problem}`)

// The draft is the row's, not the control's, so what was typed just before the row closed is still sent
function TypedRow({ clears, ...row }: RowProps & { clears: number }) {
  const { column, value, locked, onChange } = row
  const { draft, type, apply, problems } = useTypedFilter(column, value, locked, clears, onChange)
  return (
    <Row {...row}>
      {filterKind(column) === 'text' ? (
        <TextField
          label={column.label}
          labelHidden
          placeholder={t('filters.contains')}
          value={draft.text ?? ''}
          // The API takes no longer one
          onChange={(text) => type({ text: [...text].slice(0, LONGEST_TEXT).join('') })}
          onEnter={apply}
        />
      ) : (
        <NumberRange
          label={column.label}
          minLabel={t('filters.atLeast')}
          maxLabel={t('filters.atMost')}
          min={draft.min ?? ''}
          max={draft.max ?? ''}
          minError={problemText(problems.min)}
          error={problemText(problems.max)}
          onChange={type}
          onEnter={apply}
        />
      )}
    </Row>
  )
}

function Days({ column, value, onChange }: RowProps) {
  const range = useDayRange(value ?? {}, ({ from, to }) => onChange({ ...(from && { from }), ...(to && { to }) }))
  return (
    <div role="group" aria-label={column.label}>
      <DayRange {...range} />
    </div>
  )
}
