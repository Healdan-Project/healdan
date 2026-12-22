// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import type { components } from '@healdan/api'
import { CheckField, DatePicker, SelectField, t, TextField } from '@healdan/ui'
import { UserField } from './UserField'
import { isNumber, isYesNoList, personOf } from './propertyValues'

type S = components['schemas']
type Field = S['ProfileField']

export interface PropertyControlProps {
  field: Field
  /** What the control shows, as `propertyDraft` gives it */
  draft: string
  onChange: (draft: string) => void
  error?: string
  /** The options to offer, when fewer than the field's own (a Subclass narrowed to its Class) */
  choices?: NonNullable<Field['options']>
  /** For a user field: the name of the person the draft's id is, and what to do when another is picked */
  personName?: string | null
  onPerson?: (person: S['UserRef'] | null) => void
}

/** The control a property is edited with, by its kind: a list of options (Yes and No for a yes-or-no limited to Classes), a tick box, a person, a day, or text */
export function PropertyControl({ field, draft, onChange, error, choices, personName, onPerson }: PropertyControlProps) {
  // The person last picked here, which names the draft when the caller gives no name
  const [picked, setPicked] = useState<S['UserRef'] | null>(null)
  const yesNo = isYesNoList(field) ? [{ value: 'true', label: t('details.yes') }, { value: 'false', label: t('details.no') }] : null
  const options = yesNo ?? choices ?? field.options ?? []
  if (field.options || yesNo) {
    return (
      <SelectField
        label={field.label}
        required={field.required}
        error={error}
        value={draft}
        onChange={onChange}
        options={options.map((option) => ({ value: option.value, label: option.label }))}
        // A required property with no value shows that it has none, rather than the first option, which would look chosen
        empty={field.required ? (draft === '' ? t('details.choose') : undefined) : t('details.none')}
      />
    )
  }
  if (field.type === 'boolean') return <CheckField label={field.label} required={field.required} error={error} checked={draft === 'true'} onChange={(checked) => onChange(String(checked))} />
  if (field.type === 'user') {
    // Without a name given, the person picked here or the field's own names the draft, only while the draft is that person
    const known = [picked, personOf(field.value)].find((person) => person !== null && String(person.id) === draft)
    const name = personName ?? known?.name ?? null
    return (
      <UserField
        label={field.label}
        required={field.required}
        error={error}
        value={draft === '' ? null : { id: Number(draft), name }}
        onChange={(person) => {
          setPicked(person)
          onPerson?.(person)
          onChange(person ? String(person.id) : '')
        }}
      />
    )
  }
  if (field.type === 'date') return <DatePicker label={field.label} required={field.required} error={error} value={draft || undefined} onChange={(day) => onChange(day ?? '')} />
  return <TextField label={field.label} required={field.required} error={error} inputMode={isNumber(field) ? 'decimal' : undefined} value={draft} onChange={onChange} />
}
