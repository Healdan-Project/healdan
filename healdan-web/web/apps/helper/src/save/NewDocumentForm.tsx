// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef } from 'react'
import type { components } from '@healdan/api'
import {
  choicesOf,
  ErrorPanel,
  isEditable,
  isNumber,
  missingRequired,
  numberOk,
  personOf,
  PropertyControl,
  propertyDraft,
  propertyValue,
  textOf,
  withUntickedAsNo,
  type useFolderForm,
} from '@healdan/shell'
import { SelectField, TextField } from '@healdan/ui'
import { t } from '../strings'
import styles from './save.module.css'

type S = components['schemas']
type Field = S['ProfileField']

/**
 * What the person (or, for Save as New Document, the original) put in the form, by property name. A folder's form shows
 * these over its own values, so they carry over when another folder is chosen, as the native window's Carry does.
 */
export type Edits = ReadonlyMap<string, string>

/** What a field shows: the person's draft, or the folder's own value */
export const draftOf = (edits: Edits, field: Field) => edits.get(field.name) ?? propertyDraft(field)

/**
 * Save as New Document's starting values: the original's properties that can be edited, but its legacy doc #, which is
 * its own (the native window's Prefill). Only those that differ from what the folder gives are sent.
 */
export function editsOf(original: Field[]): Map<string, string> {
  return new Map(original.filter((field) => field.name !== 'legacydocnum' && isEditable(field)).map((field) => [field.name, propertyDraft(field)]))
}

/** The names of the people the original's user fields hold, by id, so a starting value shows its person */
export function peopleOf(original: Field[]): Map<string, string> {
  return new Map(original.flatMap((field): [string, string][] => {
    const person = field.type === 'user' ? personOf(field.value) : null
    return person ? [[String(person.id), person.name ?? '']] : []
  }))
}

/** The properties a save sends: what differs from the folder's own values, and No for a required yes-or-no left unticked */
export function valuesOf(fields: Field[], edits: Edits): Record<string, S['PropertyValue']> {
  const values: Record<string, S['PropertyValue']> = {}
  for (const field of fields.filter(isEditable)) {
    const draft = edits.get(field.name)
    if (draft !== undefined && draft !== propertyDraft(field)) values[field.name] = propertyValue(field, draft)
  }
  return withUntickedAsNo(fields, values)
}

/** What Save marks before it sends anything, by property name: a number field that isn't a number, a required one empty */
export function problemsOf(fields: Field[], edits: Edits): Map<string, string> {
  const values = valuesOf(fields, edits)
  const problems = new Map<string, string>()
  for (const field of fields) {
    if (isEditable(field) && isNumber(field) && values[field.name] != null && !numberOk(field, draftOf(edits, field))) problems.set(field.name, t('helper.form.notNumber'))
  }
  for (const field of missingRequired(fields, values)) if (!problems.has(field.name)) problems.set(field.name, t('helper.form.required'))
  return problems
}

/** Each format's name, as the native window's File Format offers it */
const FORMAT_NAMES: Record<string, Parameters<typeof t>[0]> = {
  odt: 'helper.format.odt',
  docx: 'helper.format.docx',
  ods: 'helper.format.ods',
  xlsx: 'helper.format.xlsx',
  odp: 'helper.format.odp',
  pptx: 'helper.format.pptx',
  odg: 'helper.format.odg',
}

/** "OpenDocument Text (.odt)"; just ".rtf" for a format without a name here */
export function formatLabel(format: string): string {
  const ext = `.${format.toLowerCase()}`
  const name = FORMAT_NAMES[format.toLowerCase()]
  return name ? t('helper.format.label', { name: t(name), ext }) : ext
}

export interface NewDocumentFormProps {
  /** The heading's id, which names the region the form is in */
  headingId: string
  name: string
  onName: (name: string) => void
  formats: string[]
  format: string | null
  onFormat: (format: string) => void
  /** The target folder, whose matter Client and Matter show; none until a folder that takes documents is chosen */
  target: S['FolderView'] | null
  /** The target's form, as useFolderForm asks it */
  form: ReturnType<typeof useFolderForm>
  edits: Edits
  onEdit: (name: string, draft: string) => void
  /** What Save marked, by property name */
  problems: ReadonlyMap<string, string>
  people: ReadonlyMap<string, string>
}

/**
 * New Document Properties: the Name, the target folder's form (the properties form's controls, with Client and Matter
 * read-only) and File Format, the formats the office app offered (the helper's Save page spec, section 6.2). The name is
 * ready to type over as the window opens.
 */
export function NewDocumentForm({ headingId, name, onName, formats, format, onFormat, target, form, edits, onEdit, problems, people }: NewDocumentFormProps) {
  const nameBox = useRef<HTMLInputElement>(null)
  useEffect(() => {
    nameBox.current?.focus()
    nameBox.current?.select()
  }, [])

  const fields = target ? form.data?.items : undefined
  const matter = target?.matter
  const docClass = fields?.find((field) => field.name === 'docclass')

  function readOnly(field: Field, text: string) {
    return (
      <dl key={field.name} className={styles.saveReadOnly}>
        <dt>{field.label}</dt>
        <dd>{text || t('helper.form.none')}</dd>
      </dl>
    )
  }

  function control(field: Field) {
    if (field.name === 'client') return readOnly(field, matter ? `${matter.client.number} – ${matter.client.name}` : textOf(field))
    if (field.name === 'matter') return readOnly(field, matter ? matter.display : textOf(field))
    if (!isEditable(field)) {
      const text = textOf(field)
      return text === '' ? null : readOnly(field, text)
    }
    const draft = draftOf(edits, field)
    return (
      <PropertyControl
        key={field.name}
        field={field}
        draft={draft}
        error={problems.get(field.name)}
        onChange={(value) => onEdit(field.name, value)}
        choices={choicesOf(field, docClass ? draftOf(edits, docClass) : '')}
        personName={people.get(draft)}
      />
    )
  }

  return (
    <>
      <h2 id={headingId}>{t('helper.form.heading')}</h2>
      <div className={styles.saveFields}>
        <TextField label={t('helper.form.name')} required value={name} onChange={onName} inputRef={nameBox} />
        {target && form.isError && <ErrorPanel error={form.error} onRetry={() => void form.refetch()} />}
        {target && form.isPending && <p className={styles.saveNote}>{t('helper.save.loading')}</p>}
        {fields?.map(control)}
        {formats.length > 0 ? (
          <SelectField label={t('helper.form.format')} value={format ?? ''} onChange={onFormat} options={formats.map((one) => ({ value: one, label: formatLabel(one) }))} />
        ) : (
          <p className={styles.saveNote}>{t('helper.save.noFormats')}</p>
        )}
      </div>
    </>
  )
}
