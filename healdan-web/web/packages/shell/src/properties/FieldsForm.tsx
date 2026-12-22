// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState, type FormEvent, type ReactNode } from 'react'
import type { components } from '@healdan/api'
import { Button, DialogButtons, t } from '@healdan/ui'
import { PropertyControl } from './PropertyControl'
import { missingRequired, withUntickedAsNo } from './required'
import { appliesTo, changedValues, choicesOf, classDraftOf, clientLine, formClass, isEditable, NEVER, notNumbers, peopleOf, propertyDraft, shownAtOpening, shownFields, subclassOutside, textOf } from './propertyValues'
import styles from './properties.module.css'

type S = components['schemas']
type Field = S['ProfileField']

export interface FieldsFormProps {
  /** The properties the server lists, for a document or for a new one (the folder's form) */
  fields: Field[]
  /** The Class the object has while its Class field is blank or follows the folder, as the server answers it */
  classWhenBlank: string
  /** The document's matter, which Client and Matter show; without it they show the properties' own text */
  matter?: S['DocumentView']['matter']
  submitLabel: string
  /** Shown above the fields, inside the form */
  children?: ReactNode
  /** Gets only what changed, by property name; gives back the fields the server refused, by name, to mark them */
  onSubmit: (values: Record<string, S['PropertyValue']>) => Promise<Map<string, string> | void>
  onCancel: () => void
  /** True while something outside the form is working */
  busy?: boolean
  /** Drawn in a dialog: its buttons are the dialog's, Cancel first and the action last, at the right (`DialogButtons`) */
  inDialog?: boolean
  /**
   * Submit is off until a value differs from what the form opened with, and while a required field has no value, which
   * is then marked as a refused one is (a field set to follow its folder takes the folder's, so it has one); unset, it
   * is on from the start
   */
  submitWhenChanged?: boolean
  /** Drawn at the start of the buttons' row in a dialog, as a line about the form (a refusal); given at all, even as null, the row keeps to the foot of its scroller */
  foot?: ReactNode
}

/**
 * The form a document's properties (`PropertiesForm`) and the filing of new documents (`FilingForm`) are both made of
 * (spec 6.2, 6.5), made from what the server lists, so the firm's own properties are in it: a property picked from a
 * list offers only its options (a Subclass only its Class's), a person (Author, Typist) is picked from the people found
 * as their name is typed, a required one is marked, and Client, Matter and the email fields stay text. A property limited
 * to Classes shows only while the form's Class is one of them: one that leaves takes what was typed with it, and only
 * what shows is checked and sent. A value that differs from the inherited one becomes an override, and Follow Folder clears it so the
 * property follows its folder again. Submit hands over only what changed, and a number field that isn't a number is an
 * error to fix, not a value to clear.
 */
export function FieldsForm({ fields, classWhenBlank, matter, submitLabel, children, onSubmit, onCancel, busy = false, inDialog = false, submitWhenChanged = false, foot }: FieldsFormProps) {
  // What the form opened with: Submit compares with it, not with the live list, which a refetch can change under the form
  // (after a check-out, or on returning to the window) and which would then send a value the person never touched
  const [opened] = useState(fields)
  const [drafts, setDrafts] = useState(() => new Map(opened.filter(isEditable).map((field) => [field.name, propertyDraft(field)])))
  // The names of the people the user fields hold, by id: the ones they opened with, and the ones picked since
  const [people, setPeople] = useState(() => peopleOf(opened))
  const [following, setFollowing] = useState<Set<string>>(() => new Set())
  const [errors, setErrors] = useState<Map<string, string>>(() => new Map())
  const [working, setWorking] = useState(false)

  const draft = (name: string) => drafts.get(name) ?? ''
  function unmark(names: string[]) {
    setErrors((now) => {
      if (!names.some((name) => now.has(name))) return now
      const next = new Map(now)
      for (const name of names) next.delete(name)
      return next
    })
  }

  // The fields a new Class takes off the form go back to what they opened with: what was typed, refused or set to follow
  // its folder goes with them
  function dropHidden(classDraft: string) {
    const docClass = formClass(classDraft, classWhenBlank)
    const hidden = opened.filter((field) => isEditable(field) && !appliesTo(field, docClass))
    if (hidden.length === 0) return
    const names = hidden.map((field) => field.name)
    setDrafts((now) => {
      const next = new Map(now)
      for (const field of hidden) next.set(field.name, propertyDraft(field))
      return next
    })
    setFollowing((now) => new Set([...now].filter((name) => !names.includes(name))))
    unmark(names)
  }

  function change(name: string, value: string) {
    setDrafts((now) => {
      const next = new Map(now).set(name, value)
      // A Subclass that doesn't belong to the new Class is cleared, as the server would refuse it
      if (name === 'docclass' && subclassOutside(opened, next.get('docsubclass') ?? '', value)) next.set('docsubclass', '')
      return next
    })
    unmark([name])
    if (name === 'docclass') dropHidden(value)
  }

  function follow(name: string) {
    setFollowing((now) => new Set(now).add(name))
    if (name === 'docclass') dropHidden('')
  }

  // The Class the form is of: a Class following its folder is blank to it
  const chosenClass = following.has('docclass') ? '' : classDraftOf(opened, (field) => drafts.get(field.name) ?? propertyDraft(field))
  const shownOf = (list: Field[]) => shownFields(list, chosenClass, classWhenBlank)

  // Only what changed, of what the form shows: the value, or null where the person chose to follow the folder
  function changes(): Record<string, S['PropertyValue']> {
    const shown = shownOf(opened)
    const values = changedValues(shown.filter((field) => !following.has(field.name)), (field) => draft(field.name))
    for (const field of shown.filter(isEditable)) if (following.has(field.name)) values[field.name] = null
    return values
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    const values = changes()
    // A number field that isn't a number is an error to fix, not a value to clear
    const wrong = notNumbers(opened, values, (field) => draft(field.name))
    if (wrong.length > 0) {
      setErrors(new Map(wrong.map((field) => [field.name, t('fields.type')])))
      return
    }
    setWorking(true)
    try {
      const marked = await onSubmit(values)
      if (marked) setErrors(marked)
    } finally {
      setWorking(false)
    }
  }

  const classDraft = draft('docclass')
  const byName = new Map(fields.map((field) => [field.name, field]))
  // Which rows there are is the opened form's to say, as what is sent is: a property limited to other Classes, or removed,
  // since then keeps its row, or a refusal of what was typed in it would have nowhere to show
  const drawn = shownOf(opened).map((field) => byName.get(field.name) ?? field)
  const isBusy = busy || working
  // Off until something changed and every required field has a value, as No for a required box left unticked is one,
  // and a field set to follow its folder has the folder's. Once something changed, an empty one says it needs a value; not
  // one a new Class brought in, which the server may keep a value for.
  const changed = submitWhenChanged && Object.keys(changes()).length > 0
  const missing = new Set(changed ? missingRequired(shownOf(shownAtOpening(opened, classWhenBlank)).filter((field) => !following.has(field.name)), withUntickedAsNo(shownOf(opened), changes())).map((field) => field.name) : [])
  const unchanged = submitWhenChanged && (!changed || missing.size > 0)

  function readOnly(field: Field, text: string) {
    return (
      <div key={field.name} className={styles.property}>
        <dt>{field.label}</dt>
        <dd>{text || t('details.none')}</dd>
      </div>
    )
  }

  const buttons = (
    <DialogButtons>
      <Button isDisabled={isBusy} onPress={onCancel}>
        {t('details.cancel')}
      </Button>
      <Button type="submit" variant="default" isDisabled={isBusy || unchanged}>
        {submitLabel}
      </Button>
    </DialogButtons>
  )

  return (
    <form className={styles.propertyForm} onSubmit={(event) => void submit(event)} noValidate>
      {children}
      {drawn.map((field) => {
        if (field.name === 'emailmessageid') return null
        if (field.name === 'client') return <dl key="client" className={styles.propertyFormReadOnly}>{readOnly(field, matter ? clientLine(matter.client) : textOf(byName.get('client')))}</dl>
        if (field.name === 'matter') return <dl key="matter" className={styles.propertyFormReadOnly}>{readOnly(field, matter ? matter.display : textOf(byName.get('matter')))}</dl>
        if (!isEditable(field)) {
          const text = textOf(field)
          // The email's fields show only for an email
          return NEVER.has(field.name) && text === '' ? null : <dl key={field.name} className={styles.propertyFormReadOnly}>{readOnly(field, text)}</dl>
        }
        const name = field.name
        const error = errors.get(name) ?? (missing.has(name) ? t('fields.required') : undefined)
        // A value takes the place of a folder's only when the API names that folder; any other local value is just a value
        const overridden = field.source === 'local' && field.overrides !== null && !following.has(name)
        const choices = choicesOf(field, classDraft)
        return (
          <div key={name} className={styles.propertyFormField}>
            {following.has(name) ? (
              <>
                <span className={styles.propertyFormLabel}>{field.label}</span>
                <p className={styles.propertyNote}>{t('details.followsFolder')}</p>
              </>
            ) : (
              <PropertyControl
                field={field}
                draft={draft(name)}
                error={error}
                onChange={(value) => change(name, value)}
                choices={choices}
                personName={people.get(draft(name))}
                onPerson={(person) => {
                  if (person) setPeople((now) => new Map(now).set(String(person.id), person.name ?? ''))
                }}
              />
            )}
            {overridden && (
              <p className={styles.propertyOverride}>
                <span className={styles.propertyOverridden}>{t('details.overridden')}</span>
                <Button variant="quiet" aria-label={`${t('details.followFolder')}: ${field.label}`} onPress={() => follow(name)}>
                  {t('details.followFolder')}
                </Button>
              </p>
            )}
          </div>
        )
      })}
      {inDialog ? (
        foot === undefined ? (
          buttons
        ) : (
          // Given a foot, even an empty one (null), the row keeps to the foot of whatever scrolls the form
          <div className={styles.propertyFormFoot}>
            <div className={styles.propertyFormFootLine}>{foot}</div>
            {buttons}
          </div>
        )
      ) : (
        <div className={styles.propertyFormActions}>
          <Button type="submit" variant="default" isDisabled={isBusy || unchanged}>
            {submitLabel}
          </Button>
          <Button isDisabled={isBusy} onPress={onCancel}>
            {t('details.cancel')}
          </Button>
        </div>
      )}
    </form>
  )
}
