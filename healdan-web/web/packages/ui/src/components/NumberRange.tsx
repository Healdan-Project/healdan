// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { TextField } from './Fields'
import styles from './NumberRange.module.css'

export interface NumberRangeProps {
  /** Names the pair for a screen reader; it isn't drawn, as what the range sits in names it on the page */
  label: string
  minLabel: string
  maxLabel: string
  /** Each end as typed, empty for none; the caller says what is a number */
  min: string
  max: string
  /** What is wrong with the range, shown under the At Most field and tied to it for a screen reader */
  error: string | undefined
  /** What is wrong with the least alone, shown under its own field */
  minError?: string
  /** Both ends, at each edit of either */
  onChange: (range: { min: string; max: string }) => void
  /** Enter was pressed in either field */
  onEnter?: () => void
}

/** A least and a most, each a decimal number typed as text, one above the other. */
export function NumberRange({ label, minLabel, maxLabel, min, max, error, minError, onChange, onEnter }: NumberRangeProps) {
  return (
    <div role="group" aria-label={label} className={styles.numberRange}>
      <TextField label={minLabel} inputMode="decimal" value={min} error={minError} onChange={(next) => onChange({ min: next, max })} onEnter={onEnter} />
      <TextField label={maxLabel} inputMode="decimal" value={max} error={error} onChange={(next) => onChange({ min, max: next })} onEnter={onEnter} />
    </div>
  )
}
