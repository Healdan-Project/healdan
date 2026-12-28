// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId, useRef, useState } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { ErrorPanel, idFrom, useApi } from '@healdan/shell'
import { Button, CheckField, RadioChoices, SelectField, TextField, toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { inWords, t } from '../strings'
import { conditionOf, draftOfCondition, offeredBy, refusedConditions, saidBeside, stillRefused, type ConditionDraft, type RefusedConditions, type RuleKind, type RuleProperty } from './conditions'
import { useEditState } from './edits'
import { useFolderProperties, useRuleProperties, useSearchFolder, workspaceChanged, workspaceKeys } from './queries'
import { RuleConditions } from './RuleConditions'
import type { WorkspaceNode } from './tree'
import { Refusal } from '../forms/Refusal'
import styles from './Workspace.module.css'

type A = adminComponents['schemas']
type Rule = A['SearchFolderRule']
type RuleChange = A['SearchFolderRuleChange']

/** A rule as its fields hold it, all as typed: the days and Only Changes by Whoever Opens It stay while At Any Time stands in for them */
export interface RuleDraft {
  /** At Any Time is chosen, so there's no window */
  anyTime: boolean
  days: string
  onlyMine: boolean
  kind: Rule['kind']
  /** Empty for none, as the Subclass */
  docClass: string
  docSubclass: string
  conditions: ConditionDraft[]
}

/** A new search folder's rule: everything changed in the last 30 days, by anyone */
export const NEW_RULE: RuleDraft = { anyTime: false, days: '30', onlyMine: false, kind: 'all', docClass: '', docSubclass: '', conditions: [] }

export function draftOfRule(rule: Rule): RuleDraft {
  const { days, onlyMine, kind, docClass, docSubclass, conditions } = rule
  return { anyTime: days === null, days: days === null ? '' : String(days), onlyMine, kind, docClass: docClass ?? '', docSubclass: docSubclass ?? '', conditions: conditions.map(draftOfCondition) }
}

/** The days as a whole number from 1, or undefined */
function daysOf(text: string): number | undefined {
  const days = idFrom(text.trim())
  return days !== undefined && days >= 1 ? days : undefined
}

/**
 * The rule the fields say, every member given, or undefined while something's wrong with one: the days aren't a whole
 * number from 1, or a condition isn't right by itself, or names a property the Class or the Kind doesn't offer (once they're known)
 */
export function ruleOf(draft: RuleDraft, properties?: readonly RuleProperty[]): RuleChange | undefined {
  const { anyTime, kind } = draft
  const days = anyTime ? null : daysOf(draft.days)
  const docClass = draft.docClass.trim()
  const offered = properties && offeredBy(properties, docClass, kind)
  const conditions = draft.conditions.map(conditionOf).filter((one) => one !== undefined)
  if (days === undefined || conditions.length < draft.conditions.length || (offered && conditions.some((one) => !offered.some(({ id }) => id === one.property)))) return undefined
  return {
    days,
    onlyMine: !anyTime && draft.onlyMine,
    kind,
    docClass: docClass === '' ? null : docClass,
    docSubclass: docClass === '' || draft.docSubclass.trim() === '' ? null : draft.docSubclass.trim(),
    conditions,
  }
}

/** Whether two rules say the same, in whatever order a condition's ticks were made */
function sameRule(one: RuleChange, other: RuleChange): boolean {
  const key = (rule: RuleChange) => JSON.stringify({ ...rule, conditions: rule.conditions?.map((condition) => ({ ...condition, values: condition.values && [...condition.values].sort() })) })
  return key(one) === key(other)
}

/** What a rule's fields offer */
export interface RuleOptions {
  /** The profile's Classes and Subclasses; undefined while they aren't known */
  classes?: A['PropertyOption'][]
  subclasses?: A['PropertyOption'][]
  /** Every property a rule can name, whatever its Classes and Kind; undefined while they aren't known */
  properties?: RuleProperty[]
  /** Why the properties couldn't be read, if they couldn't */
  error?: unknown
  retry: () => void
}

/**
 * What a rule can name: the Classes and Subclasses, and a List's options, as a workspace's top folder lists them, and the
 * properties; none asked while not `enabled`
 */
export function useRuleOptions(rootFolderId: number, enabled = true): RuleOptions {
  const folder = useFolderProperties(rootFolderId, enabled)
  const named = useRuleProperties(enabled)
  const known = folder.data?.properties
  const optionsOf = (name: string) => known?.find((one) => one.name === name)?.options ?? undefined
  return {
    classes: optionsOf('docclass'),
    subclasses: optionsOf('docsubclass'),
    properties: known && named.data?.properties.map((one) => ({ ...one, options: optionsOf(one.id.slice('p.'.length))?.map((option) => option.value) })),
    error: (folder.data === undefined ? folder.error : null) ?? (named.data === undefined ? named.error : null) ?? undefined,
    retry: () => {
      if (folder.data === undefined) void folder.refetch()
      if (named.data === undefined) void named.refetch()
    },
  }
}

/** A pick that may leave conditions behind: a Class, empty for none, or a Kind */
type Narrowing = { docClass: string } | { kind: RuleKind }

export interface RuleFieldsProps {
  draft: RuleDraft
  onChange: (draft: RuleDraft) => void
  options: RuleOptions
  /** What the server refused of the conditions, by their property */
  refused: ReadonlyMap<string, string[]>
  /** The rule is being saved */
  busy: boolean
}

/**
 * A search folder's rule as fields (spec 8.4; search folder conditions spec §6), under a line that says what it lists: a
 * window in days or none, whether only the changes of whoever opens it count, which needs a window, the kind of document,
 * a Class and a Subclass, the Subclass only once there's a Class and only among its own, and conditions on
 * properties. A Class or a Kind that lacks a condition's property asks before it drops the condition.
 */
export function RuleFields({ draft, onChange, options, refused, busy }: RuleFieldsProps) {
  const { classes, subclasses, properties } = options
  // The Class or the Kind picked, while the question over the conditions it drops is open
  const [asking, setAsking] = useState<Narrowing>()
  const set = (change: Partial<RuleDraft>) => onChange({ ...draft, ...change })
  const daysError = draft.days.trim() !== '' && daysOf(draft.days) === undefined ? t('admin.searchFolder.daysInvalid') : undefined
  const kinds: RuleKind[] = ['all', 'documents', 'emails']
  const within = (subclasses ?? []).filter((option) => option.class === null || option.class === draft.docClass)

  /** What a Class is called: its stored word while the Classes aren't known, or for one no longer among them */
  const classLabel = (docClass: string) => classes?.find((one) => one.value === docClass)?.label ?? docClass

  /**
   * The conditions a Class, or a Kind, would drop by itself: not one on a property no rule is offered, which isn't their
   * doing, and which its row says to remove. None while the properties aren't known, when the server says
   */
  function droppedBy(change: Narrowing): ConditionDraft[] {
    if (properties === undefined) return []
    const emailsOnly = (id: string) => properties.some((one) => one.id === id && one.emailsOnly)
    if ('kind' in change) return change.kind === 'documents' ? draft.conditions.filter(({ property }) => emailsOnly(property)) : []
    const offered = offeredBy(properties, change.docClass, 'all')
    const named = (list: RuleProperty[], id: string) => list.some((one) => one.id === id)
    return draft.conditions.filter(({ property }) => named(properties, property) && !named(offered, property))
  }

  function make(change: Narrowing) {
    const dropped = droppedBy(change)
    const conditions = draft.conditions.filter((condition) => !dropped.includes(condition))
    if ('kind' in change) return set({ kind: change.kind, conditions })
    const { docClass } = change
    set({
      docClass,
      docSubclass: (subclasses ?? []).some((one) => one.value === draft.docSubclass && one.class === docClass) ? draft.docSubclass : '',
      conditions,
    })
  }

  /** Makes the change, or asks first when it drops a condition */
  const pick = (change: Narrowing) => (droppedBy(change).length > 0 ? setAsking(change) : make(change))

  const dropped = asking === undefined ? '' : inWords(droppedBy(asking).map((one) => one.label))

  return (
    <>
      <p className={styles.note}>{t(draft.anyTime ? 'admin.searchFolder.aboutAnyTime' : 'admin.searchFolder.about')}</p>
      <RadioChoices
        label={t('admin.searchFolder.changed')}
        choices={[
          { value: 'any', label: t('admin.searchFolder.anyTime') },
          { value: 'within', label: t('admin.searchFolder.withinDays') },
        ]}
        value={draft.anyTime ? 'any' : 'within'}
        onChange={(next) => set({ anyTime: next === 'any' })}
      />
      {!draft.anyTime && <TextField label={t('admin.searchFolder.days')} inputMode="numeric" required value={draft.days} error={daysError} onChange={(days) => set({ days })} />}
      <CheckField
        label={t('admin.searchFolder.onlyMine')}
        checked={!draft.anyTime && draft.onlyMine}
        disabled={draft.anyTime}
        description={draft.anyTime ? t('admin.searchFolder.onlyMineNeedsDays') : undefined}
        onChange={(onlyMine) => set({ onlyMine })}
      />
      <SelectField
        label={t('admin.searchFolder.kind')}
        value={draft.kind}
        options={kinds.map((kind) => ({ value: kind, label: t(`admin.searchFolder.kind.${kind}`) }))}
        onChange={(kind) => pick({ kind: kind as RuleKind })}
      />
      {classes ? (
        <SelectField
          label={t('admin.searchFolder.class')}
          value={draft.docClass}
          empty={t('admin.searchFolder.any')}
          options={classes.map((option) => ({ value: option.value, label: option.label }))}
          onChange={(docClass) => pick({ docClass })}
        />
      ) : (
        <TextField label={t('admin.searchFolder.class')} value={draft.docClass} onChange={(docClass) => set({ docClass })} />
      )}
      {draft.docClass.trim() !== '' &&
        (subclasses ? (
          <SelectField
            label={t('admin.searchFolder.subclass')}
            value={draft.docSubclass}
            empty={t('admin.searchFolder.any')}
            options={within.map((option) => ({ value: option.value, label: option.label }))}
            onChange={(docSubclass) => set({ docSubclass })}
          />
        ) : (
          <TextField label={t('admin.searchFolder.subclass')} value={draft.docSubclass} onChange={(docSubclass) => set({ docSubclass })} />
        ))}
      <RuleConditions
        conditions={draft.conditions}
        docClass={draft.docClass.trim()}
        classLabel={classLabel(draft.docClass.trim())}
        kind={draft.kind}
        offered={properties}
        refused={refused}
        busy={busy}
        onChange={(conditions) => set({ conditions })}
      />
      {properties === undefined && options.error !== undefined && <ErrorPanel error={options.error} onRetry={options.retry} />}
      {asking !== undefined && (
        <Confirm
          title={t('kind' in asking ? 'admin.searchFolder.dropKindTitle' : 'admin.searchFolder.dropTitle')}
          confirm={t('kind' in asking ? 'admin.searchFolder.dropKindConfirm' : 'admin.searchFolder.dropConfirm')}
          run={async () => make(asking)}
          onClose={() => setAsking(undefined)}
        >
          <p className={styles.note}>
            {'kind' in asking
              ? t('admin.searchFolder.dropKindConditions', { properties: dropped })
              : t(asking.docClass === '' ? 'admin.searchFolder.dropConditionsNoClass' : 'admin.searchFolder.dropConditions', { properties: dropped, class: classLabel(asking.docClass) })}
          </p>
        </Confirm>
      )}
    </>
  )
}

export interface SearchFolderPanelProps {
  node: WorkspaceNode
  root: WorkspaceNode
  kind: 'matter' | 'template'
}

/**
 * A search folder's rule, for editing (spec 8.4), in place of the values a folder sets: saved whole, as the route
 * takes it. Its name changes as a folder's does (P2-R15). Problems are said before Save; the server's refusal of a
 * condition beside it, in the server's words, until it changes, and any other above Save.
 */
export function SearchFolderPanel({ node, root, kind }: SearchFolderPanelProps) {
  const headingId = useId()
  const asked = useSearchFolder(node.id)
  return (
    <section aria-labelledby={headingId} className={styles.section}>
      <h3 id={headingId} className={styles.sectionTitle}>
        {t('admin.searchFolder.title')}
      </h3>
      {kind === 'template' && <p className={styles.note}>{t('admin.searchFolder.template')}</p>}
      {asked.isError ? (
        <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} />
      ) : asked.data === undefined ? (
        <p className={styles.note}>{t('common.loading')}</p>
      ) : (
        <RuleForm folder={asked.data} node={node} root={root} kind={kind} />
      )}
    </section>
  )
}

function RuleForm({ folder, node, root, kind }: { folder: A['SearchFolder'] } & SearchFolderPanelProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const options = useRuleOptions(root.id)
  const initial = draftOfRule(folder.rule)
  const [draft, setDraft] = useState<RuleDraft | null>(null)
  // A refusal said above Save, and what one said of the conditions, which stays beside each until it changes
  const [failure, setFailure] = useState<unknown>()
  const [refused, setRefused] = useState<RefusedConditions>()
  const [busy, setBusy] = useState(false)
  // The fields are drawn afresh after a save that left a day unfinished, under Has No Value, as its field would still show it
  const [saves, setSaves] = useState(0)
  const held = useRef<HTMLFieldSetElement>(null)
  const saveButton = useRef<HTMLButtonElement>(null)
  const shown = draft ?? initial
  const rule = ruleOf(shown, options.properties)
  const said = ruleOf(shown)
  const stored = ruleOf(initial)
  const dirty = draft !== null && (said === undefined || stored === undefined || !sameRule(said, stored))
  useEditState('rule', dirty, busy)

  async function save() {
    if (rule === undefined) return
    // The fields are held while it saves, so a field Enter saved from would drop the focus: it goes to Save Rule
    if (held.current?.contains(document.activeElement)) saveButton.current?.focus()
    setBusy(true)
    setFailure(undefined)
    setRefused(undefined)
    try {
      const answer = await api.send<A['SearchFolder']>('PATCH', apiPath`/v1/admin/search-folders/${node.id}`, { rule } satisfies A['SearchFolderChange'])
      // A read still on its way began before the save, so it's called off rather than land after it
      await queryClient.cancelQueries({ queryKey: workspaceKeys.searchFolder(node.id), exact: true })
      queryClient.setQueryData(workspaceKeys.searchFolder(node.id), answer)
      setDraft(null)
      if (shown.conditions.some(({ unfinished }) => unfinished?.from || unfinished?.to)) setSaves((n) => n + 1)
      workspaceChanged(queryClient, root.id, kind, workspaceKeys.searchFolder(node.id))
      toast(t('admin.searchFolder.saved', { name: node.name }))
    } catch (error) {
      setRefused(refusedConditions(error, shown))
      if (!saidBeside(error, shown.conditions)) setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  return (
    <form
      className={styles.fields}
      onSubmit={(event) => {
        event.preventDefault()
        if (dirty && rule && !busy) void save()
      }}
    >
      {/* Held while the save is on its way, so nothing changed meanwhile is dropped under its Saved */}
      <fieldset ref={held} disabled={busy} className={styles.hold}>
        <RuleFields
          key={saves}
          draft={shown}
          options={options}
          refused={stillRefused(refused, shown)}
          busy={busy}
          onChange={(next) => {
            setDraft(next)
            setFailure(undefined)
          }}
        />
      </fieldset>
      <Refusal failure={failure} />
      <div className={styles.buttons}>
        <Button ref={saveButton} type="submit" variant="default" isDisabled={!dirty || rule === undefined} isPending={busy}>
          {t('admin.searchFolder.save')}
        </Button>
      </div>
    </form>
  )
}
