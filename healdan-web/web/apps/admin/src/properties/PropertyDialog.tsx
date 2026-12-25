// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { Fragment, useEffect, useRef, useState } from 'react'
import { ApiError, type adminComponents } from '@healdan/api'
import { appliesTo, useApi } from '@healdan/shell'
import { Button, CheckGroup, Dialog, DialogButtons, Icon, IconButton, Notice, RadioChoices, SelectField, TextField, toast } from '@healdan/ui'
import { Problems } from '../forms/Problems'
import { Refusal } from '../forms/Refusal'
import { fieldSentences } from '../settings/checks'
import { plural, t } from '../strings'
import formStyles from '../forms/Form.module.css'
import { heldIn, hiddenCount } from './appliesTo'
import { ClearHidden, HiddenHolders } from './ClearHidden'
import { changeProperties, inUseOf, KINDS, kindLabel, propertiesKeys, tooLong } from './queries'
import styles from './Properties.module.css'

type A = adminComponents['schemas']

/** A choice as the dialog holds it: `from`, the choice as stored, for one the list has */
interface ChoiceRow {
  key: number
  from?: string
  to: string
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
  /** The property to edit, as the page has it now; none to add one */
  property?: A['CustomProperty']
  /** The Classes, in their order, which Applies To ticks */
  classes: A['PropertyClass'][]
  onClose: () => void
  /** Edit's Remove Property…, offered only while nothing holds a value of it: the caller asks first */
  onRemove?: () => void
}

/**
 * Add Property and a property's Edit (spec 7.7, the mockup's Add Property without Required, which the spec leaves out):
 * the name people see, the kind, chosen once (Edit says it and offers no choice), and a List's choices, each renamed,
 * moved, added or, where nothing holds it, removed; a renamed choice carries the documents that hold it; and the Classes
 * it applies to, saying how many values unticking one hides. Where hidden values hold the property or a choice, Clear
 * Hidden Values… removes them, so it can be removed. What the server would refuse of the choices or Classes is said before Save; what it refuses of a field beside it, in its words; anything else
 * above the buttons, what was typed kept. While it's on its way the dialog holds and says so.
 */
export function PropertyDialog({ property, classes, onClose, onRemove }: PropertyDialogProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const editing = property !== undefined
  // As it was when the dialog opened, which a change is told from; `property` follows the page, for what holds what
  const [opened] = useState(property)
  // The choices the property has are keyed by their place; each added one by the next number after them
  const nextKey = useRef(property?.choices.length ?? 0)
  const [label, setLabel] = useState(property?.label ?? '')
  const [kind, setKind] = useState<A['CustomPropertyKind']>(property?.kind ?? 'TEXT')
  const [choices, setChoices] = useState<ChoiceRow[]>(() => (property?.choices ?? []).map((choice, key) => ({ key, from: choice.name, to: choice.name })))
  const [only, setOnly] = useState((property?.classes ?? null) !== null)
  const [ticked, setTicked] = useState<string[]>(property?.classes ?? [])
  // What Clear Hidden Values… asks about: the property, or one choice
  const [clearing, setClearing] = useState<{ choice?: string }>()
  const [added, setAdded] = useState<number>()
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()
  const list = kind === 'LIST'
  const problems = list ? choiceProblems(choices) : []
  const fields = fieldSentences(failure)
  const labelProblem = tooLong(label) ? t('admin.settings.properties.tooLong') : fields.get('label')
  // What Applies To says: null for Every Class, else the Classes ticked, in the Classes' order
  const applies = only ? classes.map((one) => one.name).filter((name) => ticked.includes(name)) : null
  // Told from the ticks as the dialog opened, not the page's Classes, which another administrator may have changed
  const before = opened?.classes ?? null
  const appliesChanged = only !== (before !== null) || (only && (ticked.length !== before!.length || ticked.some((name) => !before!.includes(name))))
  // Untouched, a No Class property still has none ticked
  const noneTicked = applies !== null && (appliesChanged ? applies.length : ticked.length) === 0
  // The values the Classes unticked hold, which will be hidden
  const hides =
    property === undefined || applies === null || !appliesChanged
      ? 0
      : heldIn(
          property,
          Object.keys(property.heldByClass).filter((name) => appliesTo(opened!, name) && !applies.includes(name)),
        )
  const ready = label.trim() !== '' && !tooLong(label) && problems.length === 0 && !noneTicked
  const hidden = property === undefined ? 0 : hiddenCount(property)
  // After a clear the button that asked for it is gone: the focus goes to its choice's field, else the Name
  const form = useRef<HTMLFormElement>(null)
  const [focusAfter, setFocusAfter] = useState<{ key?: number }>()
  useEffect(() => {
    if (focusAfter === undefined) return
    const field = focusAfter.key === undefined ? form.current : form.current?.querySelector(`[data-choice="${focusAfter.key}"]`)
    field?.querySelector('input')?.focus()
  }, [focusAfter])
  const storedChoice = (row: ChoiceRow) => property?.choices.find((choice) => choice.name === row.from)
  const said = fields.size > 0
  const renames = choices.some((choice) => choice.from !== undefined && choice.from !== choice.to.trim())
  // The choices as stored that the dialog no longer has
  const removed = (opened?.choices ?? []).map((choice) => choice.name).filter((name) => !choices.some((choice) => choice.from === name))
  // The choices removed here that hidden values turn out to hold, which a refused Save offers to clear
  const blocked =
    failure === undefined ? [] : (property?.choices ?? []).filter((choice) => choice.hidden > 0 && removed.includes(choice.name))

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
        if (appliesChanged) change.classes = applies
        await changeProperties(api, queryClient, 'PUT', '/v1/admin/properties/custom', change, { name: property.name })
        toast(t('admin.settings.properties.saved', { name }))
      } else {
        const created: A['NewCustomProperty'] = { label: name, kind }
        if (list) created.choices = choices.map((choice) => choice.to.trim())
        if (applies !== null) created.classes = applies
        await changeProperties(api, queryClient, 'POST', '/v1/admin/properties/custom', created)
        toast(t('admin.settings.properties.added', { name }))
      }
      onClose()
    } catch (error) {
      if (editing && error instanceof ApiError && error.code === 'in-use') {
        // An Edit is refused as in use for a choice it removed that something holds now, named when it's the one, or for
        // a Class it took the property from that a search folder's rule needs; the answer doesn't say which of the two. With neither changed here, it's for a
        // choice another administrator added since the dialog opened, which the choices sent leave out.
        if (removed.length === 0 && appliesChanged) setFailure(inUseOf(error, property.label, 'classes'))
        else if (appliesChanged) setFailure(inUseOf(error, t('admin.settings.properties.property.aRemovedChoiceOrClass')))
        else setFailure(inUseOf(error, removed.length === 1 ? removed[0]! : t('admin.settings.properties.property.aRemovedChoice')))
        // Read again, so what's held now shows; what was typed is kept
        await queryClient.refetchQueries({ queryKey: propertiesKeys.page, exact: true }).catch(() => undefined)
      } else setFailure(inUseOf(error, label.trim()))
    } finally {
      setBusy(false)
    }
  }

  const choiceName = (choice: ChoiceRow, index: number) => choice.to.trim() || t('admin.settings.properties.property.choice', { n: index + 1 })

  return (
    <>
      <Dialog title={editing ? t('admin.settings.properties.property.editTitle', { name: property.label }) : t('admin.settings.properties.property.addTitle')} isOpen onOpenChange={(open) => !open && !busy && onClose()}>
        {(close) => (
          <form
            ref={form}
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
                  {choices.map((choice, index) => {
                    const stored = storedChoice(choice)
                    return (
                      <Fragment key={choice.key}>
                        <div className={styles.choice} data-choice={choice.key}>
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
                          {stored?.held ? (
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
                        {stored !== undefined && stored.hidden > 0 && (
                          <HiddenHolders
                            count={stored.hidden}
                            clearable={stored.hiddenClearable}
                            choice={stored.name}
                            unsaved={appliesChanged}
                            onClear={() => setClearing({ choice: stored.name })}
                          />
                        )}
                      </Fragment>
                    )
                  })}
                  <div>
                    <Button
                      onPress={() => {
                        const row: ChoiceRow = { key: nextKey.current++, to: '' }
                        setAdded(row.key)
                        changeChoices([...choices, row])
                      }}
                    >
                      <Icon name="plus" size={14} /> {t('admin.settings.properties.property.addChoice')}
                    </Button>
                  </div>
                  {fields.get('choices') !== undefined && (
                    <Notice>{fields.get('choices')}</Notice>
                  )}
                  <Problems problems={problems} />
                </fieldset>
              )}
              <RadioChoices
                label={t('admin.settings.properties.property.appliesTo')}
                choices={[
                  { value: 'every', label: t('admin.settings.properties.property.everyClass') },
                  { value: 'only', label: t('admin.settings.properties.property.onlyThese') },
                ]}
                value={only ? 'only' : 'every'}
                onChange={(next) => {
                  setOnly(next === 'only')
                  setFailure(undefined)
                }}
              />
              {only && (
                <CheckGroup
                  label={t('admin.settings.properties.classes.title')}
                  choices={classes.map((one) => ({ value: one.name, label: one.name }))}
                  value={ticked}
                  onChange={(next) => {
                    setTicked(next)
                    setFailure(undefined)
                  }}
                />
              )}
              {noneTicked && opened?.classes?.length === 0 && <p className={formStyles.note}>{t('admin.settings.properties.property.noClassHint')}</p>}
              {noneTicked && opened?.classes?.length !== 0 && <Problems problems={[t('admin.settings.properties.property.pickAClass')]} />}
              {fields.get('classes') !== undefined && <Notice>{fields.get('classes')}</Notice>}
              <p role="status" className={styles.working}>
                {hides > 0 ? plural('admin.settings.properties.property.unticking', hides) : ''}
              </p>
              {property !== undefined && hidden > 0 && (
                <HiddenHolders
                  count={hidden}
                  clearable={property.hiddenClearable}
                  unsaved={appliesChanged}
                  onClear={() => setClearing({})}
                />
              )}
            </fieldset>
            <p role="status" className={styles.working}>
              {busy && renames ? t('admin.settings.properties.property.saving') : ''}
            </p>
            {!said && <Refusal failure={failure} />}
            {blocked.map((choice) => (
              <HiddenHolders
                key={choice.name}
                count={choice.hidden}
                clearable={choice.hiddenClearable}
                choice={choice.name}
                unsaved={appliesChanged}
                onClear={() => setClearing({ choice: choice.name })}
              />
            ))}
            <DialogButtons>
              <Button onPress={close} isDisabled={busy}>
                {t('common.cancel')}
              </Button>
              {editing && !property.held && onRemove !== undefined && (
                <Button variant="danger" isDisabled={busy} onPress={onRemove}>
                  {t('admin.settings.properties.property.remove')}
                </Button>
              )}
              <Button type="submit" variant="default" isDisabled={!ready} isPending={busy}>
                {editing ? t('admin.settings.properties.property.save') : t('admin.settings.properties.custom.add')}
              </Button>
            </DialogButtons>
          </form>
        )}
      </Dialog>
      {property !== undefined && clearing !== undefined && (
        <ClearHidden
          property={property}
          choice={clearing.choice}
          count={clearing.choice === undefined ? property.hiddenClearable : (property.choices.find((one) => one.name === clearing.choice)?.hiddenClearable ?? 0)}
          onClose={() => setClearing(undefined)}
          onCleared={() => {
            // What held it may be gone now, so the refusal that said so goes too
            setFailure(undefined)
            setFocusAfter({ key: choices.find((row) => row.from !== undefined && row.from === clearing.choice)?.key })
          }}
        />
      )}
    </>
  )
}
