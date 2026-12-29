// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { formatDateTime, formatDay, t } from '@healdan/ui'
import type { PageOf } from '../pages'

type S = components['schemas']
type Field = S['ProfileField']

/** A document's or a folder's form: its properties, and the Class it has while its Class field is blank */
export type FieldsPage = PageOf<S['ProfileField']> & { classWhenBlank: string }

/** §5.4's client rule: a field is shown when it has no classes, or they hold the form's Class. */
export const appliesTo = (field: { classes?: string[] | null }, docClass: string): boolean => !field.classes || field.classes.includes(docClass)

/** The Class a form is of: the Class field's draft, or classWhenBlank while that is blank. */
export const formClass = (classDraft: string, classWhenBlank: string): string => (classDraft.trim() === '' ? classWhenBlank : classDraft)

/** What the Class field holds, as `draftOf` gives it (by default, what it opened with); blank where there is none */
export function classDraftOf(fields: Field[], draftOf: (field: Field) => string = propertyDraft): string {
  const field = fields.find((one) => one.name === 'docclass')
  return field ? draftOf(field) : ''
}

/** The fields a form of this Class shows, checks and sends */
export function shownFields(fields: Field[], classDraft: string, classWhenBlank: string): Field[] {
  const docClass = formClass(classDraft, classWhenBlank)
  return fields.filter((field) => appliesTo(field, docClass))
}

/**
 * The fields the form showed for the Class it opened with. One that comes in later may have a value the server keeps
 * hidden, so its being empty doesn't say it has none: it isn't asked for, and the server refuses a filing that lacks it.
 */
export const shownAtOpening = (fields: Field[], classWhenBlank: string): Field[] => shownFields(fields, classDraftOf(fields), classWhenBlank)

/**
 * A yes-or-no limited to Classes, which may keep a hidden Yes: it's picked from None, Yes and No, so that No can be told
 * from no value, and chosen
 */
export const isYesNoList = (field: Field): boolean => field.type === 'boolean' && !!field.classes

// Client and Matter come from the matter, and the email fields from the message: never edited here, whatever `editable` says.
// The Message-ID is the server's alone (it is read from the message and indexed), so no form shows it, as the read view doesn't
export const NEVER = new Set(['client', 'matter', 'emailmessageid', 'emailfrom', 'emailto', 'emailcc', 'emailsubject', 'emailsent', 'emailreceived'])
// A user field (Author, Typist) is a picker of people (R92); a folder or a document field stays text, as it is shown
const FORM_TYPES = new Set<Field['type']>(['string', 'integer', 'decimal', 'date', 'boolean', 'user'])

export const isEditable = (field: Field) => field.editable && !NEVER.has(field.name) && FORM_TYPES.has(field.type)

/** What a value is read and sent by: a property's kind, as a document's form and a folder's inherited values both have */
type Kind = Pick<Field, 'type'>

/** A person a user field holds, as the API lists it */
export function personOf(value: Field['value']): S['UserRef'] | null {
  return value !== null && typeof value === 'object' && 'id' in value ? value : null
}

/**
 * What the form shows for a field, as text: the day of a date (its UTC day, as `textOf` shows it), `true` or `false` for
 * a yes or no (empty for one limited to Classes that has no value), a person's id for a user field
 */
export function propertyDraft(field: Field): string {
  const value = field.value
  if (field.type === 'boolean') return isYesNoList(field) && typeof value !== 'boolean' ? '' : String(value === true)
  if (field.type === 'user') return String(personOf(value)?.id ?? '')
  if (value === null || value === undefined) return ''
  if (field.type === 'date') return typeof value === 'string' ? value.slice(0, 10) : ''
  return typeof value === 'string' || typeof value === 'number' ? String(value) : ''
}

export const isNumber = (field: Kind) => field.type === 'integer' || field.type === 'decimal'

/** Whether what was typed into a number field is a number of its kind: a whole number for an integer */
export function numberOk(field: Kind, draft: string): boolean {
  const number = Number(draft)
  return draft.trim() !== '' && Number.isFinite(number) && (field.type !== 'integer' || Number.isInteger(number))
}

/** The options a field offers while the Class is `classDraft`: a Subclass only its Class's, or every one with no Class */
export function choicesOf(field: Field, classDraft: string): NonNullable<Field['options']> {
  return (field.options ?? []).filter((option) => field.name !== 'docsubclass' || !option.class || option.class === classDraft || classDraft === '')
}

/**
 * Whether the Subclass drafted as `subclass` belongs to a Class other than `docClass`: a change of Class to it clears the
 * Subclass, as the server would refuse the two together
 */
export function subclassOutside(fields: Field[], subclass: string, docClass: string): boolean {
  const own = fields.find((field) => field.name === 'docsubclass')?.options?.find((option) => option.value === subclass)
  return !!own?.class && own.class !== docClass
}

/** The names of the people the user fields hold, by id, so a form shows each person it opens with */
export function peopleOf(fields: Field[]): Map<string, string> {
  return new Map(fields.flatMap((field): [string, string][] => {
    const person = field.type === 'user' ? personOf(field.value) : null
    return person ? [[String(person.id), person.name ?? '']] : []
  }))
}

/** Only what changed, by property name: each editable field whose draft differs from what it opened with */
export function changedValues(fields: Field[], draftOf: (field: Field) => string): Record<string, S['PropertyValue']> {
  const values: Record<string, S['PropertyValue']> = {}
  for (const field of fields.filter(isEditable)) {
    const draft = draftOf(field)
    if (draft !== propertyDraft(field)) values[field.name] = propertyValue(field, draft)
  }
  return values
}

/** The number fields among `values` (not cleared) whose draft isn't a number of their kind: an error to fix, not a value to clear */
export function notNumbers(fields: Field[], values: Record<string, S['PropertyValue']>, draftOf: (field: Field) => string): Field[] {
  return fields.filter((field) => isEditable(field) && isNumber(field) && field.name in values && values[field.name] !== null && !numberOk(field, draftOf(field)))
}

/** The Client a form shows, from the matter: "1001 – Saltmarsh Shipping Ltd" */
export const clientLine = (client: { number: number; name: string }) => `${client.number} – ${client.name}`

/** What a changed field sends: null to clear it, or to follow the folder again */
export function propertyValue(field: Kind, draft: string): S['PropertyValue'] {
  if (draft.trim() === '') return null
  if (field.type === 'boolean') return draft === 'true'
  // A person by id, as the helper sends one
  if (field.type === 'user') return { id: Number(draft) }
  if (isNumber(field)) return Number(draft)
  return field.type === 'date' ? `${draft}T00:00:00Z` : draft
}

// The date properties that are moments, the message's own; every other date property is a day, kept as its UTC midnight
// (as the form and the helper write it), so it shows as that day wherever the person is
const moments = new Set(['emailsent', 'emailreceived'])

export function textOf(field: Field | undefined): string {
  const value = field?.value
  if (value === null || value === undefined || value === '') return ''
  if (typeof value === 'string' && field?.type === 'date') return moments.has(field.name) ? formatDateTime(value) : formatDay(value.slice(0, 10))
  if (typeof value === 'string') return value
  if (typeof value === 'number') return String(value)
  if (typeof value === 'boolean') return t(value ? 'details.yes' : 'details.no')
  return value.name ?? t('details.unnamedUser')
}
