// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId, useRef, useState } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { appliesTo, ErrorPanel, fieldErrors, isNumber, numberOk, personOf, propertyValue, useApi } from '@healdan/shell'
import { Button, DatePicker, formatDay, Note, SectionHeading, SelectField, TextField, toast } from '@healdan/ui'
import { PersonPicker } from '../pickers/PersonPicker'
import { t } from '../strings'
import { useRefusalFor } from '../strings/refusals'
import { useEditState } from './edits'
import { useFolderProperties, workspaceChanged, workspaceKeys } from './queries'
import type { WorkspaceNode } from './tree'
import { Refusal } from '../forms/Refusal'
import styles from './Workspace.module.css'

type A = adminComponents['schemas']
type Property = A['FolderProperty']

export interface PropertiesPanelProps {
  node: WorkspaceNode
  root: WorkspaceNode
  kind: 'matter' | 'template'
}

/** The property a Subclass's options belong to by their `class` */
const CLASS = 'docclass'

/** A folder or a document, which the field holds as its id, a whole number */
const isId = (property: Property) => property.type === 'folder' || property.type === 'document'
/** Typed as a number: a number, or a folder's or a document's id */
const isNumeric = (property: Property) => isNumber(property) || isId(property)

/** What the form holds for the folder's own value, as text: empty while it sets none and inherits */
function draftOf(property: Property): string {
  if (property.source !== 'local' || property.value === null) return ''
  const value = property.value
  if (property.type === 'boolean') return value === true ? 'true' : 'false'
  if (property.type === 'user') return String(personOf(value)?.id ?? '')
  if (property.type === 'date') return typeof value === 'string' ? value.slice(0, 10) : ''
  return typeof value === 'string' || typeof value === 'number' ? String(value) : ''
}

/**
 * What a save sends for the property: null to inherit. A field left as it came sends the server's own value, so a day,
 * a folder, a document or a person nobody touched goes back exactly as it was; only what was changed is converted.
 */
function valueOf(property: Property, draft: string, initial: string): A['FolderPropertyValue'] {
  if (draft === initial) return property.source === 'local' ? property.value : null
  return isId(property) && draft.trim() !== '' ? Number(draft) : propertyValue(property, draft)
}

/** A value as words: an option's label, Yes or No, a person's name, a day */
function textOf(property: Property, value: Property['value']): string {
  if (value === null) return ''
  if (property.type === 'boolean') return t(value === true ? 'admin.properties.yes' : 'admin.properties.no')
  if (property.type === 'user') return personOf(value)?.name ?? ''
  if (property.type === 'date' && typeof value === 'string') return formatDay(value.slice(0, 10))
  if (typeof value === 'string') return property.options?.find((option) => option.value === value)?.label ?? value
  return String(value)
}

/** Whether what was typed into a number field is a number of its kind: a whole number for an integer or an id */
const typedOk = (property: Property, draft: string) => numberOk(isId(property) ? { type: 'integer' } : property, draft)

/**
 * The values a folder sets for what's filed below it (spec 8.4): each property that passes down from folders, such as
 * a Class, with where its value comes from when the folder sets none. A Subclass is offered only within its Class, and
 * a property only where it applies to the folder's Class.
 * Save sends every one of those: a property set here is the folder's own, one Not Set Here inherits, and one left alone
 * goes back as the server gave it.
 */
export function PropertiesPanel({ node, root, kind }: PropertiesPanelProps) {
  const headingId = useId()
  const asked = useFolderProperties(node.id)
  return (
    <section aria-labelledby={headingId} className={styles.section}>
      <SectionHeading level={3} look="panel" id={headingId} className={styles.sectionTitle}>
        {t('admin.properties.title')}
      </SectionHeading>
      {kind === 'template' && <Note>{t('admin.properties.template')}</Note>}
      {asked.isError ? (
        <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} />
      ) : asked.data === undefined ? (
        <Note>{t('common.loading')}</Note>
      ) : asked.data.properties.length === 0 ? (
        <Note>{t('admin.properties.none')}</Note>
      ) : (
        <ValuesForm values={asked.data} node={node} root={root} kind={kind} />
      )}
    </section>
  )
}

function ValuesForm({ values, node, root, kind }: { values: A['FolderProperties'] } & PropertiesPanelProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const refusalFor = useRefusalFor()
  const properties = values.properties
  const initial = Object.fromEntries(properties.map((property) => [property.name, draftOf(property)]))
  // Only what the person changed: the rest follows the latest read, which can come while the form is open
  const [draft, setDraft] = useState<Record<string, string>>({})
  // The people picked in this form, by id, as a user property's draft holds only the id
  const [people, setPeople] = useState<Record<string, A['PersonBrief']>>({})
  const [failure, setFailure] = useState<unknown>()
  const [busy, setBusy] = useState(false)
  const held = useRef<HTMLFieldSetElement>(null)
  const saveButton = useRef<HTMLButtonElement>(null)
  const shown: Record<string, string> = { ...initial, ...draft }

  // The Class a Subclass is offered within: the one set here, or else the one the folder inherits
  const classProperty = properties.find((property) => property.name === CLASS)
  const storedClass = typeof classProperty?.value === 'string' ? classProperty.value : undefined
  const classOf = (classDraft: string | undefined) => (classDraft !== '' ? classDraft : classProperty?.source !== 'local' ? storedClass : undefined)
  const chosenClass = classOf(shown[CLASS])
  // Only the properties of that Class are drawn and sent; the others stay as they are. Where the folder stops setting a
  // Class, what it will inherit isn't known yet, so the stored Class's stay: sent unchanged, each is left as it is.
  const appliesWith = (classDraft: string | undefined) => (property: Property) => appliesTo(property, classOf(classDraft) ?? storedClass ?? '')
  const applying = properties.filter(appliesWith(shown[CLASS]))
  const dirty = applying.some((property) => shown[property.name] !== initial[property.name])
  useEditState('values', dirty, busy)

  const fields = fieldErrors(failure)
  const errorOf = (property: Property): string | undefined => {
    const text = shown[property.name] ?? ''
    if (isNumeric(property) && text.trim() !== '' && !typedOk(property, text)) return t('fields.type')
    return fields.get(property.name) ?? fields.get(`values.${property.name}`)
  }
  const invalid = applying.some((property) => isNumeric(property) && (shown[property.name] ?? '').trim() !== '' && !typedOk(property, shown[property.name]!))
  const refusal = failure !== undefined && !applying.some((property) => fields.has(property.name) || fields.has(`values.${property.name}`)) ? refusalFor(failure) : undefined

  function set(name: string, value: string) {
    const next = { ...draft, [name]: value }
    // A Subclass of another Class goes with the Class it belonged to, and what was typed in a field with the field
    if (name === CLASS) {
      const stays = appliesWith(value)
      for (const property of properties) {
        if (!stays(property)) delete next[property.name]
        const option = property.options?.find((one) => one.value === (next[property.name] ?? initial[property.name]))
        if (option?.class && value !== '' && option.class !== value) next[property.name] = ''
      }
    }
    // One put back as it was is no change
    setDraft(Object.fromEntries(Object.entries(next).filter(([one, text]) => text !== initial[one])))
    setFailure(undefined)
  }

  async function save() {
    // The fields are held while it saves, so a field Enter saved from would drop the focus: it goes to Save Values
    if (held.current?.contains(document.activeElement)) saveButton.current?.focus()
    setBusy(true)
    setFailure(undefined)
    try {
      const body: A['FolderPropertiesChange'] = {
        values: Object.fromEntries(applying.map((property) => [property.name, valueOf(property, shown[property.name] ?? '', initial[property.name] ?? '')])),
      }
      const answer = await api.send<A['FolderProperties']>('PUT', apiPath`/v1/admin/folders/${node.id}/properties`, body)
      // A read still on its way began before the save, so it's called off rather than land after it
      await queryClient.cancelQueries({ queryKey: workspaceKeys.properties(node.id), exact: true })
      queryClient.setQueryData(workspaceKeys.properties(node.id), answer)
      setDraft({})
      workspaceChanged(queryClient, root.id, kind, workspaceKeys.properties(node.id))
      toast(t('admin.properties.saved', { name: node.name }))
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  /** Where the value comes from, under the field */
  function sourceOf(property: Property): string | undefined {
    if ((shown[property.name] ?? '') !== '') return t('admin.properties.local')
    // Taken off here: what it then inherits is the server's to say once saved
    if (property.source === 'local' || property.value === null) return undefined
    const value = textOf(property, property.value)
    if (property.source === 'default') return t('admin.properties.default', { value })
    return property.inheritedFrom ? t('admin.properties.inherited', { folder: property.inheritedFrom.name, value }) : t('admin.properties.inheritedAbove', { value })
  }

  function field(property: Property) {
    const value = shown[property.name] ?? ''
    const error = errorOf(property)
    const onChange = (next: string) => set(property.name, next)
    if (property.options) {
      const options = property.options.filter((option) => option.class === null || chosenClass === undefined || option.class === chosenClass)
      return <SelectField label={property.label} value={value} empty={t('admin.properties.notSet')} options={options.map((option) => ({ value: option.value, label: option.label }))} error={error} onChange={onChange} />
    }
    if (property.type === 'boolean') {
      const options = [
        { value: 'true', label: t('admin.properties.yes') },
        { value: 'false', label: t('admin.properties.no') },
      ]
      return <SelectField label={property.label} value={value} empty={t('admin.properties.notSet')} options={options} error={error} onChange={onChange} />
    }
    if (property.type === 'date') return <DatePicker label={property.label} value={value || undefined} error={error} isDisabled={busy} onChange={(day) => onChange(day ?? '')} />
    if (property.type === 'user') {
      const local = property.source === 'local' ? personOf(property.value) : null
      const person = value === '' ? null : (people[value] ?? (local && String(local.id) === value ? { id: local.id, username: '', name: local.name ?? '' } : null))
      return (
        <PersonPicker
          label={property.label}
          accounts="enabled"
          value={person}
          error={error}
          onChange={(next) => {
            if (next) setPeople({ ...people, [String(next.id)]: next })
            onChange(next ? String(next.id) : '')
          }}
        />
      )
    }
    return <TextField label={property.label} value={value} inputMode={isNumeric(property) ? 'decimal' : undefined} error={error} onChange={onChange} />
  }

  return (
    <form
      className={styles.fields}
      onSubmit={(event) => {
        event.preventDefault()
        if (dirty && !invalid && !busy) void save()
      }}
    >
      {/* Held while the save is on its way, so nothing changed meanwhile is dropped under its Saved */}
      <fieldset ref={held} disabled={busy} className={styles.hold}>
        {applying.map((property) => {
          const source = sourceOf(property)
          return (
            <div key={property.name} className={styles.field}>
              {field(property)}
              {source && <Note>{source}</Note>}
            </div>
          )
        })}
      </fieldset>
      <Refusal>{refusal}</Refusal>
      <div className={styles.buttons}>
        <Button ref={saveButton} type="submit" variant="default" isDisabled={!dirty || invalid} isPending={busy}>
          {t('admin.properties.save')}
        </Button>
      </div>
    </form>
  )
}
