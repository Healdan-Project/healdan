// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, useState, type ReactNode } from 'react'
import styles from './Settings.module.css'

/** What a row gives its control: the id its label names, and the ids that describe it */
export interface SettingControl {
  /** The control's id, which the row's label is for */
  id: string
  /** The label's id, for a control named by it rather than for it, as a group is */
  labelId: string
  /** The unit, the hint and the problem, in that order, as a screen reader reads them after the name; undefined for none */
  describedBy: string | undefined
  /** Whether the row has a problem, which the control says (`aria-invalid`) */
  invalid: boolean
}

export interface SettingRowProps {
  /** The setting's name: the control's label */
  label: string
  /** A line under the name that says more of it: what it's for, or what 0 means (spec 6.2) */
  hint?: ReactNode
  /** The unit after the control: characters, days, minutes, MB, documents */
  unit?: string
  /** What's wrong with it, beside it: a problem found before Save, or the server's sentence from a `422` */
  error?: string
  /** A row whose control is several, as Must Include's switches: the control is a group, named by the label */
  group?: boolean
  /** The control, drawn with the ids it needs */
  children: (control: SettingControl) => ReactNode
}

/**
 * A setting on a Settings page: its name and hint on the left, its control and unit on the right, and a problem under
 * the control. The control is named by the name and described by the unit, the hint and the problem, so each is said
 * with it. Nothing here is particular to one page.
 */
export function SettingRow({ label, hint, unit, error, group = false, children }: SettingRowProps) {
  const id = useId()
  const ids = { label: `${id}-label`, hint: `${id}-hint`, unit: `${id}-unit`, error: `${id}-error` }
  const describedBy = [unit !== undefined ? ids.unit : undefined, hint !== undefined ? ids.hint : undefined, error !== undefined ? ids.error : undefined].filter((one) => one !== undefined).join(' ')
  const control: SettingControl = { id, labelId: ids.label, describedBy: describedBy || undefined, invalid: error !== undefined }
  return (
    <div className={styles.row}>
      <div className={styles.name}>
        {group ? (
          <span id={ids.label} className={styles.label}>
            {label}
          </span>
        ) : (
          <label id={ids.label} htmlFor={id} className={styles.label}>
            {label}
          </label>
        )}
        {hint !== undefined && (
          <span id={ids.hint} className={styles.hint}>
            {hint}
          </span>
        )}
      </div>
      <div className={styles.control}>
        <span className={styles.withUnit}>
          {children(control)}
          {unit !== undefined && (
            <span id={ids.unit} className={styles.unit}>
              {unit}
            </span>
          )}
        </span>
        {error !== undefined && (
          <span id={ids.error} className={styles.error}>
            {error}
          </span>
        )}
      </div>
    </div>
  )
}

/** A part of a Settings page under its heading: Passwords, Mail Server */
export function SettingsSection({ title, children }: { title: string; children: ReactNode }) {
  const id = useId()
  return (
    <section aria-labelledby={id} className={styles.section}>
      <h2 id={id} className={styles.sectionTitle}>
        {title}
      </h2>
      {children}
    </section>
  )
}

const controlProps = (control: SettingControl) => ({
  id: control.id,
  'aria-describedby': control.describedBy,
  'aria-invalid': control.invalid ? true : undefined,
})

/** A number as a person types one: digits, with at most one decimal point, and nothing else */
const TYPED_NUMBER = /^(\d+(\.\d*)?|\.\d+)$/

/**
 * A number as typed: NaN for nothing, or for what isn't digits with at most one decimal point, so a sign, an exponent,
 * hex and a thousands comma, which `Number` would read, are no number here. A decimal point is taken in any unit, so a
 * fraction where the server's unit is whole is said to need a whole number, not to be no number.
 */
function parseNumber(text: string): number {
  const trimmed = text.trim()
  return TYPED_NUMBER.test(trimmed) ? Number(trimmed) : NaN
}

/** A number typed, in the server's unit: as typed where that's the field's unit, else to the nearest whole one */
function inUnit(typed: number, scale: number): number {
  return scale === 1 || Number.isNaN(typed) ? typed : Math.round(typed * scale)
}

/** A number as a field shows it: whole, or to two places */
function shownNumber(value: number): string {
  return Number.isInteger(value) ? String(value) : String(Math.round(value * 100) / 100)
}

export interface SettingNumberProps {
  control: SettingControl
  /** The value, in the server's unit; NaN while what's typed isn't a number */
  value: number
  onChange: (value: number) => void
  /** How many of the server's unit one typed is, as 1,048,576 bytes to a MB; 1 by default */
  scale?: number
}

/**
 * A number in a box of its own width. What's typed is kept as typed while it's the value (so 1.50 stays 1.50 as it's
 * typed); a value the page sets, as Discard or a save does, shows as itself. Nothing typed, or what isn't a number, is
 * NaN, for the page to say before Save. A value that isn't whole in the field's unit stays as stored until it's typed.
 */
export function SettingNumber({ control, value, onChange, scale = 1 }: SettingNumberProps) {
  const [text, setText] = useState(() => (Number.isNaN(value) ? '' : shownNumber(value / scale)))
  const typed = parseNumber(text)
  const fromText = inUnit(typed, scale)
  const shown = Object.is(fromText, value) || (Number.isNaN(value) && Number.isNaN(fromText)) ? text : Number.isNaN(value) ? '' : shownNumber(value / scale)
  return (
    <input
      {...controlProps(control)}
      type="text"
      inputMode={scale === 1 ? 'numeric' : 'decimal'}
      className={`${styles.input} ${styles.number}`}
      value={shown}
      onChange={(event) => {
        setText(event.target.value)
        onChange(inUnit(parseNumber(event.target.value), scale))
      }}
    />
  )
}

export interface SettingTextProps {
  control: SettingControl
  value: string
  onChange: (value: string) => void
  /** `password` for a secret, whose characters aren't shown and which a password manager doesn't fill */
  type?: 'text' | 'password'
}

/** A line of text */
export function SettingText({ control, value, onChange, type = 'text' }: SettingTextProps) {
  return (
    <input
      {...controlProps(control)}
      type={type}
      autoComplete={type === 'password' ? 'new-password' : 'off'}
      spellCheck={false}
      className={`${styles.input} ${styles.text}`}
      value={value}
      onChange={(event) => onChange(event.target.value)}
    />
  )
}

export interface SettingListProps {
  control: SettingControl
  /** The items, trimmed, none blank */
  value: readonly string[]
  onChange: (value: string[]) => void
  /** `lines`, one item a line in a box of several, or `commas`, one line with commas between */
  by: 'lines' | 'commas'
}

/** The items of what's typed: split, trimmed, the blank ones left out */
export function listOf(text: string, by: SettingListProps['by']): string[] {
  return text
    .split(by === 'lines' ? '\n' : ',')
    .map((item) => item.trim())
    .filter((item) => item !== '')
}

const sameList = (one: readonly string[], other: readonly string[]) => one.length === other.length && one.every((item, index) => item === other[index])

/**
 * A list as text: one item a line, or commas between them. What's typed is kept as typed while its items are the value,
 * so a comma or a new line can be typed before the next item; a value the page sets shows in the list's own spelling.
 */
export function SettingList({ control, value, onChange, by }: SettingListProps) {
  const joined = value.join(by === 'lines' ? '\n' : ', ')
  const [text, setText] = useState(joined)
  const shown = sameList(listOf(text, by), value) ? text : joined
  const change = (next: string) => {
    setText(next)
    onChange(listOf(next, by))
  }
  return by === 'lines' ? (
    <textarea {...controlProps(control)} rows={3} spellCheck={false} className={`${styles.input} ${styles.lines}`} value={shown} onChange={(event) => change(event.target.value)} />
  ) : (
    <input {...controlProps(control)} type="text" autoComplete="off" spellCheck={false} className={`${styles.input} ${styles.text}`} value={shown} onChange={(event) => change(event.target.value)} />
  )
}

export interface SettingSwitchProps {
  /** The row's control, when the switch is the row's own; without it the switch is one of a group, named by `label` */
  control?: SettingControl
  /** The switch's own words, for one of a group */
  label?: string
  checked: boolean
  onChange: (checked: boolean) => void
}

/** On or off: a check box a screen reader says is a switch */
export function SettingSwitch({ control, label, checked, onChange }: SettingSwitchProps) {
  const input = (
    <input
      {...(control === undefined ? {} : controlProps(control))}
      type="checkbox"
      role="switch"
      className={styles.switch}
      checked={checked}
      onChange={(event) => onChange(event.target.checked)}
    />
  )
  if (label === undefined) return input
  return (
    <label className={styles.choice}>
      {input}
      <span>{label}</span>
    </label>
  )
}

export interface SettingSelectProps {
  control: SettingControl
  value: string
  onChange: (value: string) => void
  options: readonly { value: string; label: string }[]
}

/** A pick from a list. A stored value the list no longer offers stays shown, so it isn't silently replaced */
export function SettingSelect({ control, value, onChange, options }: SettingSelectProps) {
  const known = options.some((option) => option.value === value)
  return (
    <select {...controlProps(control)} className={`${styles.input} ${styles.select}`} value={value} onChange={(event) => onChange(event.target.value)}>
      {!known && <option value={value}>{value}</option>}
      {options.map((option) => (
        <option key={option.value} value={option.value}>
          {option.label}
        </option>
      ))}
    </select>
  )
}
