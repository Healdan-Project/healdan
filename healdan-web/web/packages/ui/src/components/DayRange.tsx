// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import { formatDay } from '../format'
import { t } from '../strings'
import { DatePicker } from './DatePicker'
import styles from './DayRange.module.css'

/** Days, as 2026-11-02; either end may be open */
export interface Days {
  from?: string
  to?: string
}

/** The ends whose field shows something that isn't a whole day yet, which the range doesn't hold */
export interface UnfinishedDays {
  from?: boolean
  to?: boolean
}

const keyOf = ({ from, to }: Days) => `${from ?? ''}|${to ?? ''}`

/**
 * A range of days being edited, such as Edit Date's or a date property's. It is the form's own until it is a good one:
 * typing a month goes through others on the way, and one end can pass the other for a moment. Only a good range is sent,
 * as to an address, which takes a render or two to answer, so neither field is ever shown from the address while it is
 * being typed in. `onCleared` is told, during the render, when the range goes from outside.
 */
export function useDayRange({ from, to }: Days, send: (days: Days) => void, onCleared?: () => void) {
  const [draft, setDraft] = useState<Days>({ from, to })
  const [seen, setSeen] = useState(keyOf({ from, to }))
  if (keyOf({ from, to }) !== seen) {
    // The range changed from outside (a chip's ×, Clear All, a preset): the draft follows it
    setSeen(keyOf({ from, to }))
    setDraft({ from, to })
    if (!from && !to) onCleared?.()
  }

  function change(next: Days) {
    setDraft(next)
    if (next.from && next.to && next.from > next.to) return
    // What the address will hold is what the panel has now, so its arrival isn't "from outside"
    setSeen(keyOf(next))
    send({ from: next.from, to: next.to })
  }

  return { draft, change }
}

/** A range of days in words, as its filter's chip says it: "From Nov 2, 2026", say; nothing for one with neither end */
export function daysText({ from, to }: Days): string | undefined {
  if (from && to) return t('filters.date.range', { from: formatDay(from), to: formatDay(to) })
  if (from) return t('filters.date.since', { from: formatDay(from) })
  return to ? t('filters.date.until', { to: formatDay(to) }) : undefined
}

export type DayRangeProps = ReturnType<typeof useDayRange> & {
  isDisabled?: boolean
  /** For a form that waits for Save: the ends that aren't whole days, each said under its field, and who is told of them */
  unfinished?: UnfinishedDays
  onUnfinished?: (unfinished: UnfinishedDays) => void
}

/** From and To, one above the other, with what is wrong with the range under To, but not while it's greyed out. */
export function DayRange({ draft, change, isDisabled, unfinished = {}, onUnfinished }: DayRangeProps) {
  const reversed = !isDisabled && !unfinished.from && !unfinished.to && Boolean(draft.from && draft.to && draft.from > draft.to)
  const notWhole = (end: 'from' | 'to') => (!isDisabled && unfinished[end] ? t('filters.date.unfinished') : undefined)
  return (
    <div className={styles.dayRange}>
      <DatePicker label={t('filters.date.from')} value={draft.from} isDisabled={isDisabled} error={notWhole('from')} onUnfinished={(from) => onUnfinished?.({ ...unfinished, from })} onChange={(from) => change({ ...draft, from })} />
      <DatePicker
        label={t('filters.date.to')}
        value={draft.to}
        isDisabled={isDisabled}
        error={reversed ? t('filters.date.reversed') : notWhole('to')}
        onUnfinished={(to) => onUnfinished?.({ ...unfinished, to })}
        onChange={(to) => change({ ...draft, to })}
      />
    </div>
  )
}
