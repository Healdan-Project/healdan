// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { ApiError, type adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, Dialog, Icon, IconButton, SelectField, TextField, toast } from '@healdan/ui'
import { Problems } from '../forms/Problems'
import { Refusal } from '../forms/Refusal'
import { fieldSentences } from '../settings/checks'
import { t } from '../strings'
import formStyles from '../forms/Form.module.css'
import { changeProperties, inUseOf, KINDS, kindLabel, propertiesKeys, tooLong } from './queries'
import styles from './Properties.module.css'

type A = adminComponents['schemas']

/** A choice as the dialog holds it: `from`, the choice as stored, for one the list has; `held` when anything holds it */
interface ChoiceRow {
  key: number
  from?: string
  to: string
  held: boolean
}

/** What's wrong with the choices before Save, in the server's words where it has some */
function choiceProblems(choices: readonly ChoiceRow[]): string[] {
  if (choices.length === 0) return [t('admin.settings.properties.property.needsChoice')]
  const problems: string[] = []
  if (choices.some((choice) => choice.to.trim() === '')) problems.push(t('admin.settings.properties.property.blankChoice'))
  if (choices.some((choice) => tooLong(choice.to))) problems.push(t('admin.settings.properties.tooLong'))
  const seen = new Set<string>()
  for (const choice of choices) {
    const name = choice.to.trim()
    if (name === '') continue
    if (seen.has(name.toLowerCase())) {
      problems.push(t('admin.settings.properties.property.twice', { name }))
      break
    }
    seen.add(name.toLowerCase())
  }
  return problems
}

export interface PropertyDialogProps {
  /** The property to edit; none to add one */
  property?: A['CustomProperty']
  onClose: () => void
  /** Edit's Remove Property…, offered only while nothing holds a value of it: the caller asks first */
  onRemove?: () => void
}

/**
 * Add Property and a property's Edit (spec 7.7, the mockup's Add Property without Required, which the spec leaves out):
 * the name people see, the kind, chosen once (Edit says it and offers no choice), and a List's choices, each renamed,
 * moved, added or, where nothing holds it, removed; a renamed choice carries the documents that hold it. What the server
 * would refuse of the choices is said before Save; what it refuses of a field beside it, in its words; anything else
 * above the buttons, what was typed kept. While it's on its way the dialog holds and says so.
 */
export function PropertyDialog({ property, onClose, onRemove }: PropertyDialogProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const editing = property !== undefined
  // The choices the property has are keyed by their place; each added one by the next number after them
  const nextKey = useRef(property?.choices.length ?? 0)
  const [label, setLabel] = useState(property?.label ?? '')
  const [kind, setKind] = useState<A['CustomPropertyKind']>(property?.kind ?? 'TEXT')
  const [choices, setChoices] = useState<ChoiceRow[]>(() => (property?.choices ?? []).map((choice, key) => ({ key, from: choice.name, to: choice.name, held: choice.held })))
  const [added, setAdded] = useState<number>()
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()
  const list = kind === 'LIST'
  const problems = list ? choiceProblems(choices) : []
  const fields = fieldSentences(failure)
  const labelProblem = tooLong(label) ? t('admin.settings.properties.tooLong') : fields.get('label')
  const ready = label.trim() !== '' && !tooLong(label) && problems.length === 0
  const said = fields.size > 0
  const renames = choices.some((choice) => choice.from !== undefined && choice.from !== choice.to.trim())
  // The choices as stored that the dialog no longer has
  const removed = (property?.choices ?? []).map((choice) => choice.name).filter((name) => !choices.some((choice) => choice.from === name))

  /** Reads the page again and marks each choice the dialog has as held or not, as it is now; what was typed is kept */
  async function heldAgain() {
    if (property === undefined) return
    try {
      await queryClient.refetchQueries({ queryKey: propertiesKeys.page, exact: true })
    } catch {
      return
    }
    const now = queryClient.getQueryData<A['PropertiesPage']>(propertiesKeys.page)?.custom.find((one) => one.name === property.name)
    if (now === undefined) return
    setChoices((rows) =>
      rows.map((row) => {
        const stored = row.from === undefined ? undefined : now.choices.find((choice) => choice.name === row.from)
        return stored === undefined ? row : { ...row, held: stored.held }
      }),
    )
  }

  function changeChoices(next: ChoiceRow[]) {
    setChoices(next)
    setFailure(undefined)
  }

  function moveChoice(index: number, by: -1 | 1) {
    const next = [...choices]
    const [one] = next.splice(index, 1)
    next.splice(index + by, 0, one!)
    changeChoices(next)
  }

  async function go() {
    if (!ready || busy) return
    setBusy(true)
    setFailure(undefined)
    try {
      const name = label.trim()
      if (editing) {
        const change: A['CustomPropertyChange'] = { label: name }
        if (list) change.choices = choices.map((choice) => ({ from: choice.from ?? null, to: choice.to.trim() }))
        await changeProperties(api, queryClient, 'PUT', '/v1/admin/properties/custom', change, { name: property.name })
        toast(t('admin.settings.properties.saved', { name }))
      } else {
        const created: A['NewCustomProperty'] = { label: name, kind }
        if (list) created.choices = choices.map((choice) => choice.to.trim())
        await changeProperties(api, queryClient, 'POST', '/v1/admin/properties/custom', created)
        toast(t('admin.settings.properties.added', { name }))
      }
      onClose()
    } catch (error) {
      if (editing && error instanceof ApiError && error.code === 'in-use') {
        // An Edit is refused as in use only for a choice it removed that something holds now: named when it's the one
        setFailure(inUseOf(error, removed.length === 1 ? removed[0]! : t('admin.settings.properties.property.aRemovedChoice')))
        await heldAgain()
      } else setFailure(inUseOf(error, label.trim()))
    } finally {
      setBusy(false)
    }
  }

  const choiceName = (choice: ChoiceRow, index: number) => choice.to.trim() || t('admin.settings.properties.property.choice', { n: index + 1 })

  return (
    <Dialog title={editing ? t('admin.settings.properties.property.editTitle', { name: property.label }) : t('admin.settings.properties.property.addTitle')} isOpen onOpenChange={(open) => !open && !busy && onClose()}>
      {(close) => (
        <form
          className={formStyles.form}
          onSubmit={(event) => {
            event.preventDefault()
            void go()
          }}
        >
          <fieldset disabled={busy} className={formStyles.hold}>
            <TextField
              label={t('admin.settings.properties.custom.name')}
              required
              autoFocus
              autoComplete="off"
              value={label}
              onChange={(next) => {
                setLabel(next)
                setFailure(undefined)
              }}
              description={editing ? t('admin.settings.properties.property.internal', { name: property.name }) : t('admin.settings.properties.property.nameNote')}
              error={labelProblem}
            />
            {editing ? (
              <p className={formStyles.note}>{t('admin.settings.properties.property.kindFixed', { kind: kindLabel(property.kind) })}</p>
            ) : (
              <SelectField
                label={t('admin.settings.properties.custom.kind')}
                value={kind}
                onChange={(next) => {
                  setKind(KINDS.find((one) => one === next) ?? 'TEXT')
                  setFailure(undefined)
                }}
                options={KINDS.map((value) => ({ value, label: kindLabel(value) }))}
                description={t('admin.settings.properties.property.kindNote')}
                error={fields.get('kind')}
              />
            )}
            {list && (
              <fieldset className={styles.choiceSet}>
                <legend className={styles.legend}>{t('admin.settings.properties.custom.choices')}</legend>
                <p className={formStyles.note}>{t('admin.settings.properties.property.choicesNote')}</p>
                {choices.map((choice, index) => (
                  <div key={choice.key} className={styles.choice}>
                    <div className={styles.grow}>
                      <TextField
                        label={t('admin.settings.properties.property.choice', { n: index + 1 })}
                        autoComplete="off"
                        autoFocus={choice.key === added}
                        value={choice.to}
                        onChange={(to) => changeChoices(choices.map((one) => (one.key === choice.key ? { ...one, to } : one)))}
                      />
                    </div>
                    <IconButton
                      icon="arrowUp"
                      size="small"
                      variant="quiet"
                      label={t('admin.settings.properties.moveUp')}
                      name={t('admin.settings.properties.moveUpName', { name: choiceName(choice, index) })}
                      isDisabled={index === 0}
                      onPress={() => moveChoice(index, -1)}
                    />
                    <IconButton
                      icon="arrowDown"
                      size="small"
                      variant="quiet"
                      label={t('admin.settings.properties.moveDown')}
                      name={t('admin.settings.properties.moveDownName', { name: choiceName(choice, index) })}
                      isDisabled={index === choices.length - 1}
                      onPress={() => moveChoice(index, 1)}
                    />
                    {choice.held ? (
                      <span className={styles.held}>{t('admin.settings.properties.property.choiceHeld')}</span>
                    ) : (
                      <IconButton
                        icon="trash"
                        size="small"
                        variant="quiet"
                        label={t('admin.settings.properties.remove')}
                        name={t('admin.settings.properties.removeName', { name: choiceName(choice, index) })}
                        onPress={() => changeChoices(choices.filter((one) => one.key !== choice.key))}
                      />
                    )}
                  </div>
                ))}
                <div>
                  <Button
                    onPress={() => {
                      const row: ChoiceRow = { key: nextKey.current++, to: '', held: false }
                      setAdded(row.key)
                      changeChoices([...choices, row])
                    }}
                  >
                    <Icon name="plus" size={14} /> {t('admin.settings.properties.property.addChoice')}
                  </Button>
                </div>
                {fields.get('choices') !== undefined && (
                  <p className={formStyles.refusal} role="alert">
                    {fields.get('choices')}
                  </p>
                )}
                <Problems problems={problems} />
              </fieldset>
            )}
          </fieldset>
          <p role="status" className={styles.working}>
            {busy && renames ? t('admin.settings.properties.property.saving') : ''}
          </p>
          {!said && <Refusal failure={failure} />}
          <div className={formStyles.buttons}>
            {editing && !property.held && onRemove !== undefined && (
              <Button variant="danger" isDisabled={busy} onPress={onRemove}>
                {t('admin.settings.properties.property.remove')}
              </Button>
            )}
            <Button onPress={close} isDisabled={busy}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" variant="default" isDisabled={!ready} isPending={busy}>
              {editing ? t('admin.settings.properties.property.save') : t('admin.settings.properties.custom.add')}
            </Button>
          </div>
        </form>
      )}
    </Dialog>
  )
}
