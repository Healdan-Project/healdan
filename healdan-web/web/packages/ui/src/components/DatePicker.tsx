// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { parseDate, type DateValue } from '@internationalized/date'
import { useContext, useEffect, useEffectEvent, useRef, useState } from 'react'
import {
  Button as AriaButton,
  Calendar,
  CalendarCell,
  CalendarGrid,
  DateFieldStateContext,
  DateInput,
  DatePicker as AriaDatePicker,
  DateSegment,
  type DateSegmentProps,
  Dialog,
  FieldError,
  Group,
  Heading,
  Label,
  Popover,
} from 'react-aria-components'
import { Icon } from '../icons'
import { t } from '../strings'
import styles from './DatePicker.module.css'
import { Tooltip } from './Tooltip'

export interface DatePickerProps {
  label: string
  /** A day as 2026-11-02, or none */
  value?: string
  onChange: (value: string | undefined) => void
  /** The earliest and latest day it takes, as 2026-11-02 */
  min?: string
  max?: string
  /** A required day has a mark after its label, and says so to a screen reader */
  required?: boolean
  /** What is wrong with the day, shown under the field and tied to it for a screen reader */
  error?: string
  /** Greyed out and taking nothing, as while the form it's in is being saved */
  isDisabled?: boolean
  /**
   * Told when the field starts to show something it hasn't reported, a part missing or a year before 1000, and when that
   * ends, for a form that mustn't send its last value meanwhile
   */
  onUnfinished?: (unfinished: boolean) => void
}

/** A part of the day; the one of the day of the month also tells whether what the parts show is the day last given or reported */
function Part({ onUnfinished, ...props }: DateSegmentProps & { onUnfinished?: (unfinished: boolean) => void }) {
  const state = useContext(DateFieldStateContext)
  const held = state?.value
  const parts = (state?.segments ?? []).filter(({ type }) => type === 'year' || type === 'month' || type === 'day')
  // The field reports nothing while a part is missing, and DatePicker passes no year before 1000 on
  const unfinished =
    parts.some((part) => !part.isPlaceholder) &&
    (!held || held.year < FIRST_YEAR || parts.some((part) => part.isPlaceholder || part.value !== held[part.type as 'year' | 'month' | 'day']))
  const told = useRef(false)
  const tell = useEffectEvent(() => {
    if (props.segment.type !== 'day' || unfinished === told.current) return
    told.current = unfinished
    onUnfinished?.(unfinished)
  })
  useEffect(() => tell(), [unfinished])
  return <DateSegment {...props} />
}

/** Typing the year goes through 0002, 0020 and 0202 on the way to 2026; none of them is the day meant */
const FIRST_YEAR = 1000

function day(text?: string) {
  if (!text) return undefined
  try {
    return parseDate(text)
  } catch {
    return undefined
  }
}

/** A day typed in parts (month, day, year in the person's order), or picked from a calendar. Days go in and out as 2026-11-02. */
export function DatePicker({ label, value, onChange, min, max, required, error, isDisabled, onUnfinished }: DatePickerProps) {
  // The field keeps what is typed so far, which may not be a day the caller should hear of yet. It's replaced when the
  // caller's value changes (compared with the caller's last value, not with what the field reported, so a caller that
  // keeps its own value while the field is half typed doesn't blank it), adjusted during render, not in an effect.
  const [shown, setShown] = useState<DateValue | null>(day(value) ?? null)
  const [seen, setSeen] = useState(value)
  if (value !== seen) {
    setSeen(value)
    setShown(day(value) ?? null)
  }
  return (
    <AriaDatePicker
      className={styles.picker}
      value={shown}
      onChange={(next) => {
        setShown(next)
        if (next && next.year < FIRST_YEAR) return
        onChange(next ? next.toString() : undefined)
      }}
      isInvalid={error ? true : undefined}
      isRequired={required}
      isDisabled={isDisabled}
      minValue={day(min)}
      maxValue={day(max)}
    >
      <Label className={styles.label}>
        {label}
        {required && <span aria-hidden> *</span>}
      </Label>
      <Group className={styles.group}>
        <DateInput className={styles.input}>{(segment) => <Part className={styles.segment} segment={segment} onUnfinished={onUnfinished} />}</DateInput>
        {/* Its own face, named in a tooltip with the words of its name, which the field's label follows (React Aria's) */}
        <Tooltip label={t('datePicker.calendar')}>
          <AriaButton className={styles.open} aria-label={t('datePicker.calendar')}>
            <Icon name="calendar" />
          </AriaButton>
        </Tooltip>
      </Group>
      <FieldError className={styles.error}>{error}</FieldError>
      <Popover className={styles.popover}>
        <Dialog className={styles.dialog}>
          <Calendar>
            <header className={styles.header}>
              <Tooltip label={t('datePicker.previous')}>
                <AriaButton slot="previous" className={styles.step} aria-label={t('datePicker.previous')}>
                  <Icon name="chevronLeft" />
                </AriaButton>
              </Tooltip>
              <Heading className={styles.heading} />
              <Tooltip label={t('datePicker.next')}>
                <AriaButton slot="next" className={styles.step} aria-label={t('datePicker.next')}>
                  <Icon name="chevronRight" />
                </AriaButton>
              </Tooltip>
            </header>
            <CalendarGrid className={styles.grid}>{(date) => <CalendarCell className={styles.cell} date={date} />}</CalendarGrid>
          </Calendar>
        </Dialog>
      </Popover>
    </AriaDatePicker>
  )
}
