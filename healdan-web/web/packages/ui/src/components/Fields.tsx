// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, type ReactNode, type Ref } from 'react'
import { FieldError, Input, Label, Text, TextArea, TextField as AriaTextField } from 'react-aria-components'
import styles from './Fields.module.css'
import hiddenStyles from './VisuallyHidden.module.css'

interface FieldProps {
  label: string
  /** A required field has a mark after its label, and says so to a screen reader */
  required?: boolean
  /** What is wrong with it, shown under it and tied to it for a screen reader: a sentence, or a short list of them */
  error?: ReactNode
}

export interface TextFieldProps extends Omit<FieldProps, 'label'> {
  /** Its name: words, or words with a part drawn otherwise, such as a username in code style that's to be typed */
  label: ReactNode
  value: string
  onChange: (value: string) => void
  /**
   * `number` for a whole or decimal number; `password` for a secret, whose characters aren't shown; text by default. A
   * multi-line field is always text
   */
  type?: 'text' | 'number' | 'password'
  /**
   * What the browser may fill the field with: `off` for a code such as a key; `username` for the name a person signs in with; `current-password` for the person's own
   * password, which a password manager fills; and `new-password` for a secret that isn't the person's own, so a password
   * manager doesn't offer theirs, or the new password they choose, which it offers to make. Each also keeps the spelling
   * checker off it
   */
  autoComplete?: 'off' | 'username' | 'current-password' | 'new-password'
  /** A line under the field that says more of it, such as its limits, which a screen reader reads after its name */
  description?: string
  /** The keyboard a phone shows; `decimal` for a number typed as text, which a form can then check itself */
  inputMode?: 'decimal' | 'numeric'
  /** Takes the focus when it first draws, as the first field of a dialog does */
  autoFocus?: boolean
  /** Several lines, such as a description, where Enter starts a new line */
  multiline?: boolean
  /** How many lines a multi-line field shows before it scrolls; 3 by default */
  rows?: number
  /** For moving the focus to a one-line field's box, as to the field a refusal names */
  inputRef?: Ref<HTMLInputElement>
  /** The label names the field for a screen reader but isn't drawn, as in a row that shows the same name */
  labelHidden?: boolean
  /** Words an empty one-line field shows, which say more than its label, never in place of it */
  placeholder?: string
  /** Enter was pressed in a one-line field, but not to end a word being composed */
  onEnter?: () => void
}

function Mark({ required }: { required?: boolean }) {
  return required ? (
    <span className={styles.mark} aria-hidden>
      {' *'}
    </span>
  ) : null
}

/** A text field with its label above it: one line, or several when `multiline`. */
export function TextField({ label, value, onChange, type = 'text', inputMode, autoComplete, description, autoFocus, required, error, multiline = false, rows = 3, inputRef, labelHidden = false, placeholder, onEnter }: TextFieldProps) {
  return (
    <AriaTextField
      className={styles.field}
      autoFocus={autoFocus}
      value={value}
      onChange={onChange}
      type={multiline ? undefined : type}
      autoComplete={autoComplete}
      spellCheck={autoComplete === undefined && type !== 'password' ? undefined : 'false'}
      isRequired={required}
      validationBehavior="aria"
      isInvalid={error ? true : undefined}
    >
      <Label className={labelHidden ? hiddenStyles.hidden : styles.label}>
        {label}
        <Mark required={required} />
      </Label>
      {multiline ? (
        <TextArea className={`${styles.input} ${styles.multiline}`} inputMode={inputMode} rows={rows} />
      ) : (
        <Input
          ref={inputRef}
          className={styles.input}
          inputMode={inputMode}
          placeholder={placeholder}
          step={type === 'number' ? 'any' : undefined}
          onKeyDown={
            onEnter &&
            ((event) => {
              if (event.key === 'Enter' && !event.nativeEvent.isComposing) onEnter()
            })
          }
        />
      )}
      {/* Always there, hidden while empty: React Aria ties a description to the field only if it's there as the field first
          draws, and one can come later, as New Matter's next free number does */}
      <Text slot="description" className={styles.description} hidden={description === undefined}>
        {description}
      </Text>
      <FieldError className={styles.error}>{error}</FieldError>
    </AriaTextField>
  )
}

export interface SelectOption {
  value: string
  label: string
  disabled?: boolean
  group?: string
}

/** Options as a list draws them: each run of neighbours with the same group together, the rest one by one */
function inGroups(options: SelectOption[]): { group?: string; options: SelectOption[] }[] {
  const runs: { group?: string; options: SelectOption[] }[] = []
  for (const option of options) {
    const last = runs.at(-1)
    if (last && last.group === option.group) last.options.push(option)
    else runs.push({ group: option.group, options: [option] })
  }
  return runs
}

const drawOption = ({ value, label, disabled }: SelectOption) => (
  <option key={value} value={value} disabled={disabled}>
    {label}
  </option>
)

export interface SelectFieldProps extends FieldProps {
  value: string
  onChange: (value: string) => void
  /**
   * `disabled` greys an option out, still shown, which can't be chosen: its label says why. Neighbouring options of one
   * `group` are drawn under its name.
   */
  options: SelectOption[]
  /** The text of a choice that leaves it with no value; without it the list offers only its options */
  empty?: string
  /** The label names the list for a screen reader but isn't drawn, as in a table's row, whose column heading says what it is */
  labelHidden?: boolean
  /** For moving focus to the list, as when what had it goes */
  ref?: Ref<HTMLSelectElement>
  /** Greyed out and taking nothing, as when there's nothing to pick: `description` says why */
  disabled?: boolean
  /** A line under the list that says more of it, which a screen reader reads after its name, as a text field's does */
  description?: string
}

/** A pick from a list: it offers only its options, and `empty` if the field may have none. */
export function SelectField({ label, value, onChange, options, empty, required, error, labelHidden = false, ref, disabled, description }: SelectFieldProps) {
  const id = useId()
  const descriptionId = `${id}-description`
  const errorId = `${id}-error`
  const describedBy = [description !== undefined ? descriptionId : undefined, error ? errorId : undefined].filter((one) => one !== undefined).join(' ')
  // A value the list no longer has stays shown, so it isn't silently replaced by the first option
  const known = value === '' || options.some((option) => option.value === value)
  return (
    <div className={styles.field}>
      <label className={labelHidden ? hiddenStyles.hidden : styles.label} htmlFor={id}>
        {label}
        <Mark required={required} />
      </label>
      <select
        ref={ref}
        id={id}
        className={styles.input}
        value={value}
        required={required}
        disabled={disabled}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy || undefined}
        onChange={(event) => onChange(event.target.value)}
      >
        {empty !== undefined && <option value="">{empty}</option>}
        {value === '' && empty === undefined && <option value="" disabled hidden />}
        {!known && <option value={value}>{value}</option>}
        {inGroups(options).map((run) =>
          run.group === undefined ? (
            run.options.map(drawOption)
          ) : (
            <optgroup key={`group ${run.options[0]!.value}`} label={run.group}>
              {run.options.map(drawOption)}
            </optgroup>
          ),
        )}
      </select>
      {description !== undefined && (
        <span id={descriptionId} className={styles.description}>
          {description}
        </span>
      )}
      {error && (
        <span id={errorId} className={styles.error}>
          {error}
        </span>
      )}
    </div>
  )
}

export interface CheckFieldProps extends FieldProps {
  checked: boolean
  onChange: (checked: boolean) => void
  /** A line under the box that says more of it, which a screen reader reads after its name, as a text field's does */
  description?: string
  /**
   * Greyed, and stays as it is: an answer something else has given, such as the helper's Open Read-Only for an older
   * version. It stays in the Tab order (`aria-disabled`, not `disabled`), so a person who tabs to it hears it's
   * unavailable, and why from `describedBy`.
   */
  disabled?: boolean
  /** The id of a line elsewhere on the page that says more of it, such as why it's greyed: read after its name, before `description` */
  describedBy?: string
}

/** A yes or no. `required` marks it as one to answer: either answer is an answer, so it doesn't have to be ticked. */
export function CheckField({ label, checked, onChange, description, required, error, disabled = false, describedBy: elsewhere }: CheckFieldProps) {
  const id = useId()
  const descriptionId = `${id}-description`
  const errorId = `${id}-error`
  const describedBy = [elsewhere, description !== undefined ? descriptionId : undefined, error ? errorId : undefined].filter((one) => one !== undefined).join(' ')
  return (
    <div className={styles.field}>
      <label className={styles.check} htmlFor={id}>
        <input
          id={id}
          type="checkbox"
          checked={checked}
          aria-disabled={disabled ? true : undefined}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy || undefined}
          // A click or Space on a greyed box changes nothing: React puts the box back as `checked` says (a click's
          // preventDefault would leave it out of step)
          onChange={(event) => {
            if (!disabled) onChange(event.target.checked)
          }}
        />
        <span>
          {label}
          <Mark required={required} />
        </span>
      </label>
      {description !== undefined && (
        <span id={descriptionId} className={styles.description}>
          {description}
        </span>
      )}
      {error && (
        <span id={errorId} className={styles.error}>
          {error}
        </span>
      )}
    </div>
  )
}
