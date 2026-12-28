// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { appliesTo, filterKind, LONGEST_TEXT, numberProblems, ungrouped, type NumberProblems, type PropertyColumn } from '@healdan/shell'
import type { UnfinishedDays } from '@healdan/ui'
import { fieldSentences } from '../settings/checks'

type A = adminComponents['schemas']

/** A property a rule can name, Healdan's own or a custom one: its Classes, left out for every Class, and a List's options, once they're known */
export type RuleProperty = A['RuleProperty'] & { options?: string[] }

export type RuleKind = A['SearchFolderRule']['kind']

/**
 * A condition as its row holds it: everything as typed, a range that's reversed and a text or range Has No Value stands
 * in for included, as the form sends nothing until Save
 */
export interface ConditionDraft extends Pick<PropertyColumn, 'type' | 'list'> {
  /** The property's column id, as `p.status`, which only one condition has */
  property: string
  label: string
  values: string[]
  none: boolean
  text: string
  min: string
  max: string
  from?: string
  to?: string
  /** The ends of the days whose field shows something else than `from` and `to` hold */
  unfinished?: UnfinishedDays
  /** The people's names by username, as far as known */
  people: Record<string, string>
}

export function draftOfCondition({ property, label, type, list, values = [], none, text = '', min = '', max = '', from, to, people = [] }: A['SearchFolderCondition']): ConditionDraft {
  return { property, label, type, list, values, none: none === true, text, min, max, from, to, people: Object.fromEntries(people.map((one) => [one.username, one.displayName])) }
}

/** A condition just added, which asks for nothing yet */
export const newCondition = ({ id, label, type, list }: RuleProperty): ConditionDraft => draftOfCondition({ property: id, label, type, list })

/**
 * The properties a rule with the Class and the Kind can name: those of every Class, as Healdan's own all are, and the
 * Class's own; with none, those of every Class alone. Those only emails have go with any Kind but Documents, Not Emails.
 */
export const offeredBy = (properties: readonly RuleProperty[], docClass: string, kind: RuleKind): RuleProperty[] =>
  properties.filter((one) => (!one.classes || (docClass !== '' && appliesTo(one, docClass))) && !(one.emailsOnly && kind === 'documents'))

export interface ConditionProblems {
  /** Nothing is chosen or typed */
  empty: boolean
  textTooLong: boolean
  numbers: NumberProblems
  daysReversed: boolean
  daysUnfinished: boolean
}

/** What's wrong with a condition by itself, which its row says; the text or the range counts for nothing beside Has No Value */
export function problemsOf(condition: ConditionDraft): ConditionProblems {
  const { values, none, text, min, max, from, to, unfinished } = condition
  const right: ConditionProblems = { empty: false, textTooLong: false, numbers: {}, daysReversed: false, daysUnfinished: false }
  if (none) return right
  switch (filterKind(condition)) {
    case 'ticks':
      return { ...right, empty: values.length === 0 }
    case 'text':
      return { ...right, empty: text.trim() === '', textTooLong: [...text.trim()].length > LONGEST_TEXT }
    case 'number':
      return { ...right, empty: min.trim() === '' && max.trim() === '', numbers: numberProblems(min, max) }
    case 'date':
      if (unfinished?.from || unfinished?.to) return { ...right, daysUnfinished: true }
      return { ...right, empty: !from && !to, daysReversed: Boolean(from && to && from > to) }
  }
}

/** A condition as the route takes it, with only the members it holds, or undefined while something's wrong with it */
export function conditionOf(condition: ConditionDraft): A['SearchFolderConditionChange'] | undefined {
  const { property, values, none, from, to } = condition
  const wrong = problemsOf(condition)
  if (wrong.empty || wrong.textTooLong || wrong.numbers.min || wrong.numbers.max || wrong.daysReversed || wrong.daysUnfinished) return undefined
  const kind = filterKind(condition)
  if (kind === 'ticks') return { property, ...(values.length > 0 && { values }), ...(none && { none }) }
  if (none) return { property, none }
  if (kind === 'text') return { property, text: condition.text.trim() }
  if (kind === 'date') return { property, ...(from && { from }), ...(to && { to }) }
  const [min, max] = [ungrouped(condition.min).trim(), ungrouped(condition.max).trim()]
  return { property, ...(min !== '' && { min }), ...(max !== '' && { max }) }
}

/** The part of a rule a refusal of its conditions is about: their properties are judged by its Class and Kind */
export interface SentConditions {
  docClass: string
  kind: RuleKind
  conditions: readonly ConditionDraft[]
}

/** What a `422` said of conditions, each one's sentences by its property, which stand only while it, the Class and the Kind are as they were sent */
export interface RefusedConditions {
  sent: SentConditions
  sentences: Map<string, string[]>
}

/**
 * The sentences a refusal has for the conditions sent, which it names by their place (`rule.conditions[1].text`): the
 * server's own, written to be shown beside them, as a Settings page's fields' are
 */
export function refusedConditions(failure: unknown, sent: SentConditions): RefusedConditions {
  const sentences = new Map<string, string[]>()
  for (const [field, sentence] of fieldSentences(failure)) {
    const condition = conditionAt(field, sent.conditions)
    if (condition) sentences.set(condition.property, [...(sentences.get(condition.property) ?? []), sentence])
  }
  return { sent, sentences }
}

function conditionAt(field: string, sent: readonly ConditionDraft[]): ConditionDraft | undefined {
  const place = /^rule\.conditions\[(\d+)\]/.exec(field)
  return place ? sent[Number(place[1])] : undefined
}

/** Whether a refusal is said whole beside the form's fields: by its conditions, and by the other `placed` ones */
export function saidBeside(failure: unknown, sent: readonly ConditionDraft[], placed: readonly string[] = []): boolean {
  const fields = [...fieldSentences(failure).keys()]
  return fields.length > 0 && fields.every((field) => placed.includes(field) || conditionAt(field, sent) !== undefined)
}

/** What was said of the conditions that are still as they were sent, by their property */
export function stillRefused(refused: RefusedConditions | undefined, now: SentConditions): Map<string, string[]> {
  if (refused === undefined || refused.sent.docClass !== now.docClass || refused.sent.kind !== now.kind) return new Map()
  return new Map([...refused.sentences].filter(([property]) => now.conditions.some((one) => one.property === property && refused.sent.conditions.includes(one))))
}
