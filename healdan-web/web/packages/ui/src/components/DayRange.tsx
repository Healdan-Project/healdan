// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import { t } from '../strings'
import { DatePicker } from './DatePicker'
import styles from './DayRange.module.css'

/** Days, as 2026-11-02; either end may be open */
export interface Days {
  from?: string
  to?: string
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

/** From and To, one above the other, with what is wrong with the range under To, but not while it's greyed out. */
export function DayRange({ draft, change, isDisabled }: ReturnType<typeof useDayRange> & { isDisabled?: boolean }) {
  const reversed = !isDisabled && Boolean(draft.from && draft.to && draft.from > draft.to)
  return (
    <div className={styles.dayRange}>
      <DatePicker label={t('filters.date.from')} value={draft.from} isDisabled={isDisabled} onChange={(from) => change({ ...draft, from })} />
      <DatePicker label={t('filters.date.to')} value={draft.to} isDisabled={isDisabled} error={reversed ? t('filters.date.reversed') : undefined} onChange={(to) => change({ ...draft, to })} />
    </div>
  )
}
