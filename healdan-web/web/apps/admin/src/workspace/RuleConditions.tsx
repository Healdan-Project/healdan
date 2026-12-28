// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useId, useRef, useState } from 'react'
import { filterKind, LONGEST_TEXT, MOST_PROPERTIES } from '@healdan/shell'
import { CheckField, CheckGroup, DayRange, formatCount, Icon, IconButton, Notice, NumberRange, SelectField, TextField } from '@healdan/ui'
import { Problems, type Problem } from '../forms/Problems'
import { PersonPicker } from '../pickers/PersonPicker'
import { t } from '../strings'
import { newCondition, offeredBy, problemsOf, type ConditionDraft, type RuleKind, type RuleProperty } from './conditions'
import styles from './RuleConditions.module.css'

/** None's value among the ticks: no property holds a blank one */
const NONE = ''

/** Where the focus goes once the last condition is removed: Add a Condition */
const ADD = 'add'

const groupOf = ({ builtIn, emailsOnly }: RuleProperty) => t(`admin.searchFolder.group.${emailsOnly ? 'emailsOnly' : builtIn ? 'builtIn' : 'custom'}`)

export interface RuleConditionsProps {
  conditions: readonly ConditionDraft[]
  /** The rule's Class, trimmed; empty for none */
  docClass: string
  /** What the Class is called, as the Class field shows it */
  classLabel: string
  kind: RuleKind
  /** Every property a rule can name, whatever its Classes and Kind, in the profile's order; undefined while they aren't known */
  offered: readonly RuleProperty[] | undefined
  /** What the server refused of the conditions, by their property */
  refused: ReadonlyMap<string, string[]>
  /** The form is being saved: the day fields, which no fieldset holds, are greyed with the rest */
  busy?: boolean
  onChange: (conditions: ConditionDraft[]) => void
}

/**
 * A search folder's conditions on properties (search folder conditions spec §6; built-in property conditions spec §6): one
 * for each property, with the control of its kind as the User app's filters draw it, and Add a Condition, which lists the
 * properties the rule's Class and Kind offer that have none, Healdan's own, an email's and the custom ones each in a group. Nothing is sent from here, so a row keeps whatever is typed, and says what's wrong with it.
 */
export function RuleConditions({ conditions, docClass, classLabel, kind, offered, refused, busy = false, onChange }: RuleConditionsProps) {
  const headingId = useId()
  const add = useRef<HTMLSelectElement>(null)
  const rows = useRef(new Map<string, HTMLDivElement>())
  const removes = useRef(new Map<string, HTMLButtonElement>())
  const refocus = useRef<{ added: string } | { remove: string } | undefined>(undefined)

  // Once the list is drawn with the condition added, or without the one removed
  useEffect(() => {
    const to = refocus.current
    if (to === undefined) return
    refocus.current = undefined
    if ('added' in to) rows.current.get(to.added)?.querySelector<HTMLElement>('input, [role="spinbutton"]')?.focus()
    else (to.remove === ADD ? add.current : removes.current.get(to.remove))?.focus()
  })

  const properties = offered && offeredBy(offered, docClass, kind)
  const left = (properties ?? []).filter((one) => !conditions.some((condition) => condition.property === one.id))
  const full = conditions.length >= MOST_PROPERTIES

  function added(id: string) {
    const property = left.find((one) => one.id === id)
    if (!property) return
    refocus.current = { added: id }
    onChange([...conditions, newCondition(property)])
  }

  function remove(index: number) {
    refocus.current = { remove: conditions[index + 1]?.property ?? ADD }
    onChange(conditions.filter((_, i) => i !== index))
  }

  return (
    <div role="group" aria-labelledby={headingId} className={styles.conditions}>
      <p id={headingId} className={styles.heading}>
        {t('admin.searchFolder.properties')}
      </p>
      <p className={styles.note}>
        {t('admin.searchFolder.everyCondition')} {docClass === '' ? t('admin.searchFolder.offeredEvery') : t('admin.searchFolder.offeredClass', { class: classLabel })}
      </p>
      {conditions.map((condition, index) => {
        const { property, label } = condition
        // They hold Save back, so the group is described by them
        const problems: Problem[] = []
        const problem = (key: string, sentence: string) => problems.push({ key, id: `${headingId}-${property}-${key}`, sentence })
        if (problemsOf(condition).empty) problem('empty', t('admin.searchFolder.emptyCondition', { property: label }))
        // An email's property while its Kind leaves emails in, but not them alone
        const emailsOnly = offered?.find((one) => one.id === property)?.emailsOnly === true
        const emailsNote = emailsOnly && kind === 'all' ? `${headingId}-${property}-emails` : undefined
        if (emailsOnly && kind === 'documents') problem('kind', t('admin.searchFolder.notOfKind', { property: label }))
        // No rule is offered it, as when the profile hides it, so no other Class or Kind would help
        else if (offered && !offered.some((one) => one.id === property)) problem('rules', t('admin.searchFolder.notInRules', { property: label }))
        else if (properties && !properties.some((one) => one.id === property))
          problem('class', docClass === '' ? t('admin.searchFolder.notOfEveryClass', { property: label }) : t('admin.searchFolder.notOfClass', { property: label, class: classLabel }))
        return (
          <div
            key={property}
            role="group"
            aria-label={t('admin.searchFolder.condition', { property: label })}
            aria-describedby={[emailsNote, ...problems.map((one) => one.id)].filter((id) => id !== undefined).join(' ') || undefined}
            className={styles.condition}
          >
            <div className={styles.head}>
              <span className={styles.label}>{label}</span>
              <IconButton
                icon="close"
                size="small"
                variant="quiet"
                label={t('admin.searchFolder.removeCondition', { property: label })}
                ref={(button) => {
                  if (button) removes.current.set(property, button)
                  else removes.current.delete(property)
                }}
                onPress={() => remove(index)}
              />
            </div>
            <div
              className={styles.body}
              ref={(body) => {
                if (body) rows.current.set(property, body)
                else rows.current.delete(property)
              }}
            >
              <ConditionControl
                condition={condition}
                options={offered?.find((one) => one.id === property)?.options}
                busy={busy}
                onChange={(change) => onChange(conditions.map((one, i) => (i === index ? { ...one, ...change } : one)))}
              />
            </div>
            {emailsNote !== undefined && (
              <p id={emailsNote} className={styles.note}>
                {t('admin.searchFolder.emailsOnly')}
              </p>
            )}
            <Problems problems={problems} />
            {(refused.get(property) ?? []).map((sentence, i) => (
              <Notice key={i}>{sentence}</Notice>
            ))}
          </div>
        )
      })}
      {properties && (
        <SelectField
          ref={add}
          label={t('admin.searchFolder.addCondition')}
          value=""
          empty={t('admin.searchFolder.chooseProperty')}
          options={left.map((one) => ({ value: one.id, label: one.label, group: groupOf(one) }))}
          disabled={full || left.length === 0}
          description={full ? t('admin.searchFolder.tenConditions') : left.length === 0 ? t('admin.searchFolder.noneLeft') : undefined}
          onChange={added}
        />
      )}
    </div>
  )
}

interface ControlProps {
  condition: ConditionDraft
  /** A List's options, once they're known */
  options: string[] | undefined
  busy: boolean
  onChange: (change: Partial<ConditionDraft>) => void
}

function ConditionControl(props: ControlProps) {
  const { condition, busy, onChange } = props
  const { type, label, none, text, min, max, from, to, unfinished } = condition
  const kind = filterKind(condition)
  if (type === 'user') return <People {...props} />
  if (kind === 'ticks') return <Ticks {...props} />
  const wrong = problemsOf(condition)
  const problemText = (problem: 'invalid' | 'reversed' | undefined) => problem && t(`filters.number.${problem}`)
  return (
    <>
      <fieldset disabled={none} className={styles.typed}>
        {kind === 'text' ? (
          <TextField
            label={label}
            labelHidden
            placeholder={t('filters.contains')}
            value={text}
            error={wrong.textTooLong ? t('admin.settings.tooLong', { max: formatCount(LONGEST_TEXT) }) : undefined}
            onChange={(next) => onChange({ text: next })}
          />
        ) : kind === 'number' ? (
          <NumberRange
            label={label}
            minLabel={t('filters.atLeast')}
            maxLabel={t('filters.atMost')}
            min={min}
            max={max}
            minError={problemText(wrong.numbers.min)}
            error={problemText(wrong.numbers.max)}
            onChange={onChange}
          />
        ) : (
          <div role="group" aria-label={label}>
            <DayRange
              draft={{ from, to }}
              change={(days) => onChange({ from: days.from, to: days.to })}
              isDisabled={none || busy}
              unfinished={unfinished}
              onUnfinished={(ends) => onChange({ unfinished: ends })}
            />
          </div>
        )}
      </fieldset>
      <CheckField label={t('admin.searchFolder.noValue')} checked={none} onChange={(next) => onChange({ none: next })} />
    </>
  )
}

/** A List's options, or Yes and No, then None. One a condition holds that isn't among the options is still there to untick. */
function Ticks({ condition, options = [], onChange }: ControlProps) {
  const { type, label, values, none } = condition
  const known = type === 'boolean' ? ['yes', 'no'] : options
  const choices = [
    ...[...known, ...values.filter((one) => !known.includes(one))].map((value) => ({ value, label: type === 'boolean' ? t(value === 'yes' ? 'filters.yes' : 'filters.no') : value })),
    { value: NONE, label: t('filters.none') },
  ]
  return (
    <CheckGroup
      label={label}
      labelHidden
      choices={choices}
      value={none ? [...values, NONE] : values}
      onChange={(ticked) => onChange({ values: ticked.filter((one) => one !== NONE), none: ticked.includes(NONE) })}
    />
  )
}

/** People added from a search, each by name with Remove, someone removed since included, then None */
function People({ condition, onChange }: ControlProps) {
  const { label, values, none, people } = condition
  // A new picker after each pick, so its box is empty for the next
  const [picks, setPicks] = useState(0)
  const picker = useRef<HTMLDivElement>(null)
  const removes = useRef(new Map<string, HTMLButtonElement>())
  const refocus = useRef<{ person: string | undefined } | undefined>(undefined)

  // Once the list is drawn without the person removed, or the new picker is: a person's Remove, or the picker's box
  useEffect(() => {
    const to = refocus.current
    if (to === undefined) return
    refocus.current = undefined
    const button = to.person === undefined ? undefined : removes.current.get(to.person)
    ;(button ?? picker.current?.querySelector('input'))?.focus()
  })

  function remove(index: number) {
    refocus.current = { person: values[index + 1] ?? values[index - 1] }
    onChange({ values: values.filter((_, i) => i !== index) })
  }

  const nameOf = (username: string) => people[username] ?? username
  return (
    <>
      {values.length > 0 && (
        <ul aria-label={label} className={styles.people}>
          {values.map((username, index) => (
            <li key={username} className={styles.person}>
              <span className={styles.personName}>
                <Icon name="user" size={14} />
                {nameOf(username)}
              </span>
              <IconButton
                icon="close"
                size="small"
                variant="quiet"
                label={t('admin.groupsField.remove', { name: nameOf(username) })}
                ref={(button) => {
                  if (button) removes.current.set(username, button)
                  else removes.current.delete(username)
                }}
                onPress={() => remove(index)}
              />
            </li>
          ))}
        </ul>
      )}
      <div ref={picker}>
        <PersonPicker
          key={picks}
          label={t('admin.searchFolder.addPerson')}
          accounts="users"
          value={null}
          onChange={(person) => {
            if (person === null) return
            refocus.current = { person: undefined }
            if (!values.includes(person.username)) onChange({ values: [...values, person.username], people: { ...people, [person.username]: person.name } })
            setPicks((n) => n + 1)
          }}
        />
      </div>
      <CheckField label={t('filters.none')} checked={none} onChange={(next) => onChange({ none: next })} />
    </>
  )
}
