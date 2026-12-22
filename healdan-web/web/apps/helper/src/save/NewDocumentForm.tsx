// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef } from 'react'
import type { components } from '@healdan/api'
import {
  changedValues,
  choicesOf,
  classDraftOf,
  clientLine,
  ErrorPanel,
  isEditable,
  notNumbers,
  PropertyControl,
  propertyDraft,
  shownFields,
  textOf,
  withUntickedAsNo,
  type useFolderForm,
} from '@healdan/shell'
import { SelectField, TextField } from '@healdan/ui'
import { t } from '../strings'
import { noFormatsLine } from './target'
import styles from './save.module.css'

type S = components['schemas']
type Field = S['ProfileField']

/**
 * What the person (or, for Save as New Document, the original) put in the form, by property name. A folder's form shows
 * these over its own values; when another folder is chosen, those that differ from the form they were made on carry
 * over (carriedEdits).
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

/**
 * What carries over to another folder's form, as the native window's Carry: the edits that differ from the values of
 * `fields`, the form they were made on. One left as that folder gave it doesn't carry, so the next folder's own shows.
 */
export function carriedEdits(fields: Field[], edits: Edits): Map<string, string> {
  return new Map(fields.filter((field) => isEditable(field) && edits.has(field.name) && edits.get(field.name) !== propertyDraft(field)).map((field) => [field.name, edits.get(field.name)!]))
}

/** The fields another folder's, or another Class's, form shows with these edits */
export function shownWith(fields: Field[], edits: Edits, classWhenBlank: string): Field[] {
  return shownFields(fields, classDraftOf(fields, (field) => draftOf(edits, field)), classWhenBlank)
}

/** `edits` without those of the fields the form doesn't show for its Class, which are neither drawn nor sent */
export function shownEdits(fields: Field[], edits: Edits, classWhenBlank: string): Map<string, string> {
  const shown = new Set(shownWith(fields, edits, classWhenBlank).map((field) => field.name))
  const hidden = new Set(fields.filter((field) => !shown.has(field.name)).map((field) => field.name))
  return new Map([...edits].filter(([name]) => !hidden.has(name)))
}

/** The rest of `edits`: those of the fields the form doesn't show for its Class */
export function hiddenEdits(fields: Field[], edits: Edits, classWhenBlank: string): Map<string, string> {
  const shown = shownEdits(fields, edits, classWhenBlank)
  return new Map([...edits].filter(([name]) => !shown.has(name)))
}

/** The properties a save sends: what differs from the folder's own values, and No for a required yes-or-no left unticked */
export function valuesOf(fields: Field[], edits: Edits): Record<string, S['PropertyValue']> {
  return withUntickedAsNo(fields, changedValues(fields, (field) => draftOf(edits, field)))
}

/** What Save marks before it sends anything, by property name: a number field whose draft isn't a number of its kind */
export function problemsOf(fields: Field[], edits: Edits): Map<string, string> {
  return new Map(notNumbers(fields, valuesOf(fields, edits), (field) => draftOf(edits, field)).map((field) => [field.name, t('fields.type')]))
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
  /** The office app the helper names */
  app: string
  formats: string[]
  format: string | null
  onFormat: (format: string) => void
  /** The target folder, whose matter Client and Matter show; none until a folder that takes documents is chosen */
  target: S['FolderView'] | null
  /** The target's form, as useFolderForm asks it */
  form: ReturnType<typeof useFolderForm>
  /** The Class a new document there has while the Class field is blank */
  classWhenBlank: string
  edits: Edits
  onEdit: (name: string, draft: string) => void
  /** What Save marked, by property name */
  problems: ReadonlyMap<string, string>
  /** The names of the people the user fields hold, by id: the original's, and those picked since */
  people: ReadonlyMap<string, string>
  /** A person picked in a user field, whose name the form keeps for when another folder's form shows the field */
  onPerson: (person: S['UserRef']) => void
}

/**
 * New Document Properties: the Name, the target folder's form (the properties form's controls, with Client and Matter
 * read-only) and File Format, the formats the office app offered (the helper's Save page spec, section 6.2). The name is
 * ready to type over as the window opens.
 */
export function NewDocumentForm({ headingId, name, onName, app, formats, format, onFormat, target, form, classWhenBlank, edits, onEdit, problems, people, onPerson }: NewDocumentFormProps) {
  const nameBox = useRef<HTMLInputElement>(null)
  useEffect(() => {
    nameBox.current?.focus()
    nameBox.current?.select()
  }, [])

  const fields = target ? form.data?.items : undefined
  const matter = target?.matter
  const docClass = classDraftOf(fields ?? [], (field) => draftOf(edits, field))

  function readOnly(field: Field, text: string) {
    return (
      <dl key={field.name} className={styles.saveReadOnly}>
        <dt>{field.label}</dt>
        <dd>{text || t('details.none')}</dd>
      </dl>
    )
  }

  function control(field: Field) {
    if (field.name === 'client') return readOnly(field, matter ? clientLine(matter.client) : textOf(field))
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
        choices={choicesOf(field, docClass)}
        personName={people.get(draft)}
        onPerson={(person) => {
          if (person) onPerson(person)
        }}
      />
    )
  }

  return (
    <>
      <h2 id={headingId}>{t('helper.form.heading')}</h2>
      <div className={styles.saveFields}>
        <TextField label={t('helper.form.name')} required value={name} onChange={onName} inputRef={nameBox} />
        {target && form.isError && <ErrorPanel error={form.error} onRetry={() => void form.refetch()} />}
        {target && form.isPending && <p className={styles.saveNote}>{t('common.loading')}</p>}
        {fields && shownWith(fields, edits, classWhenBlank).map(control)}
        {formats.length > 0 ? (
          <SelectField label={t('helper.form.format')} value={format ?? ''} onChange={onFormat} options={formats.map((one) => ({ value: one, label: formatLabel(one) }))} />
        ) : (
          <p className={styles.saveNote}>{noFormatsLine(app)}</p>
        )}
      </div>
    </>
  )
}
