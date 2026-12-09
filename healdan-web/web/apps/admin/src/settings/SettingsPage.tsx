// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { UseQueryResult } from '@tanstack/react-query'
import { useState, type ReactNode } from 'react'
import { ErrorPanel } from '@healdan/shell'
import { Button, toast } from '@healdan/ui'
import { Problems } from '../forms/Problems'
import { Refusal } from '../forms/Refusal'
import { StaleNote } from '../people/StaleNote'
import { t } from '../strings'
import { EditsContext, useEditParts, useEditState } from '../workspace/edits'
import { LeavePageQuestion } from '../workspace/LeavePageQuestion'
import { fieldSentences } from './checks'
import styles from './Settings.module.css'

/** What a Settings page's fields are given to draw and change it */
export interface SettingsForm<T> {
  /** The page as it stands: what's stored, with what's been changed over it */
  values: T
  /** The page as stored, as the server last answered it */
  stored: T
  /** Changes some of the page's values */
  change: (next: Partial<T>) => void
  /**
   * What's wrong with a field, said beside it: the problem the page finds before Save, else what the server's `422` said
   * of it while it still holds what was sent
   */
  error: (field: keyof T & string) => string | undefined
  /** Whether anything differs from what's stored */
  dirty: boolean
  /** Whether the save is on its way */
  saving: boolean
}

export interface SettingsPageProps<T extends object> {
  /** The page's name, its heading, and what its toast and Leave question name */
  title: string
  /** Beside the heading: a status, as Email's Set Up */
  status?: ReactNode
  /** The page as stored (`GET`), asked again when the window comes back */
  query: UseQueryResult<T>
  /**
   * Sends the page's change (`PUT`), built from its own fields, never what the page only shows, and puts the page as
   * saved where `query` reads it. A refusal it throws is said on the page, and what was typed stays.
   */
  save: (values: T, stored: T) => Promise<unknown>
  /** The problems the page finds before Save, by field, each said beside it; Save is greyed while there's any */
  check?: (values: T, stored: T) => Partial<Record<keyof T & string, string>>
  /** What a change will do that doesn't stop it, said before Save, as a tightened password rule asking for new passwords */
  warnBeforeSave?: (values: T, stored: T) => string[]
  /** The page's sections, drawn from the form */
  children: (form: SettingsForm<T>) => ReactNode
}

/** Whether a value is what's stored: numbers and text as themselves, NaN as nothing stored, lists item by item */
function same(one: unknown, other: unknown): boolean {
  if (Array.isArray(one) && Array.isArray(other)) return one.length === other.length && one.every((item, index) => same(item, other[index]))
  return Object.is(one, other)
}

/**
 * A Settings page (spec 6.2): its heading, then its sections in a form with one Save and Discard, so Enter in a field saves
 * while Save is offered. Save is offered once something differs from what's stored and the page finds nothing wrong
 * (`check`), each problem beside its field; what a change will do is said above Save (`warnBeforeSave`), in a live
 * region. A `422` puts each field's problem beside it, in the server's sentence, until that field changes, and the live
 * region says the save was refused; a field the page draws no place for (one it never asks `error` of, as one switch of
 * a group) has its sentence said above Save instead, as an alert. Any other refusal, as a save that wrote
 * nothing (`500 settings-not-saved`), is said above Save in the app's words, and what was typed stays. Leaving the page
 * over a change asks first, and the page is read again when the window comes back, a value not changed here showing what
 * was saved meanwhile. Nothing here is particular to one page.
 */
export function SettingsPage<T extends object>({ title, status, query, save, check, warnBeforeSave, children }: SettingsPageProps<T>) {
  const { report, standing, changing } = useEditParts()
  const stored = query.data
  return (
    <div className={styles.page}>
      <div className={styles.head}>
        <h1 className={styles.title}>{title}</h1>
        {stored !== undefined && status}
      </div>
      {stored === undefined ? (
        query.isError ? (
          <ErrorPanel error={query.error} onRetry={() => void query.refetch()} />
        ) : (
          <p className={styles.note}>{t('common.loading')}</p>
        )
      ) : (
        <>
          <StaleNote failed={query.isError} onRetry={() => void query.refetch()} />
          <EditsContext.Provider value={report}>
            <SettingsFormOf title={title} stored={stored} save={save} check={check} warnBeforeSave={warnBeforeSave}>
              {children}
            </SettingsFormOf>
          </EditsContext.Provider>
        </>
      )}
      <LeavePageQuestion standing={standing} name={t('admin.settings.leaveName', { page: title })} changing={changing} />
    </div>
  )
}

interface SettingsFormOfProps<T extends object> extends Pick<SettingsPageProps<T>, 'title' | 'save' | 'check' | 'warnBeforeSave' | 'children'> {
  stored: T
}

/** The form itself, which tells the page where it stands (useEditState), so leaving over a change asks first */
function SettingsFormOf<T extends object>({ title, stored, save, check, warnBeforeSave, children }: SettingsFormOfProps<T>) {
  // What's changed, by the field; what isn't is the server's
  const [typed, setTyped] = useState<Partial<T>>({})
  const [saving, setSaving] = useState(false)
  // A refusal, with the values it refused, so a field's problem goes once that field changes
  const [refused, setRefused] = useState<{ failure: unknown; sent: T }>()
  const values: T = { ...stored, ...typed }
  const dirty = (Object.keys(typed) as (keyof T)[]).some((key) => !same(values[key], stored[key]))
  useEditState('page', dirty, saving)

  const problems = check?.(values, stored) ?? {}
  const wrong = Object.values(problems).some((one) => one !== undefined)
  const ready = dirty && !wrong
  const warnings = dirty ? (warnBeforeSave?.(values, stored) ?? []) : []

  const sentences = fieldSentences(refused?.failure)
  const fields = Object.keys(stored)
  // A refusal that names none of the page's fields is said above Save, in the rule's words or the catalogue's
  const general = refused !== undefined && ![...sentences.keys()].some((field) => fields.includes(field)) ? refused.failure : undefined
  // Whether a field still holds what the refusal refused of it, so what it said of the field still stands
  const standing = (field: string) => refused !== undefined && same(values[field as keyof T], refused.sent[field as keyof T])
  // The fields the page draws a place for (each it asks `error` of while it draws), so a refusal of any other is said
  // above Save instead, as one switch of Must Include
  const placed = new Set<string>()

  function error(field: keyof T & string): string | undefined {
    placed.add(field)
    const found = (problems as Partial<Record<string, string>>)[field]
    if (found !== undefined) return found
    if (!standing(field)) return undefined
    return sentences.get(field)
  }

  /**
   * A change over what's typed; a field typed back to what's stored is dropped from it, so it shows what's stored again,
   * and a save made meanwhile elsewhere is shown when the page is read again, never put back over by this page's Save
   */
  function change(next: Partial<T>) {
    setTyped((before) => {
      const after: Partial<T> = { ...before, ...next }
      for (const key of Object.keys(next) as (keyof T)[]) if (same(after[key], stored[key])) delete after[key]
      return after
    })
  }

  function discard() {
    setTyped({})
    setRefused(undefined)
  }

  async function send() {
    setSaving(true)
    setRefused(undefined)
    try {
      await save(values, stored)
      setTyped({})
      toast(t('admin.settings.saved', { page: title }))
    } catch (failure) {
      setRefused({ failure, sent: values })
    } finally {
      setSaving(false)
    }
  }

  // Drawn first, so that `placed` holds every field the page has a place for
  const drawn = children({ values, stored, change, error, dirty, saving })
  const standingSentences = [...sentences].filter(([field]) => fields.includes(field) && standing(field))
  const unplaced = standingSentences.filter(([field]) => !placed.has(field)).map(([, sentence]) => sentence)
  const besideFields = standingSentences.some(([field]) => placed.has(field) && (problems as Partial<Record<string, string>>)[field] === undefined)

  return (
    <form
      noValidate
      onSubmit={(event) => {
        event.preventDefault()
        if (ready && !saving) void send()
      }}
    >
      {/* Held while the save is on its way, so nothing changed meanwhile is dropped under its Saved */}
      <fieldset disabled={saving} className={styles.hold}>
        {drawn}
        <div className={styles.saveBar}>
          {/* A live region, there from the start, so a screen reader says a warning and a refused save as they come */}
          <div role="status" className={styles.announced}>
            <Problems problems={warnings} />
            {besideFields && <p className={styles.said}>{t('admin.settings.fieldsRefused')}</p>}
          </div>
          {unplaced.map((sentence) => (
            <Refusal key={sentence}>{sentence}</Refusal>
          ))}
          <Refusal failure={general} />
          <div className={styles.buttons}>
            <Button type="submit" variant="default" isDisabled={!ready} isPending={saving}>
              {t('admin.settings.save')}
            </Button>
            {dirty && (
              <Button isDisabled={saving} onPress={discard}>
                {t('admin.settings.discard')}
              </Button>
            )}
            <span className={styles.recorded}>{t('admin.settings.recorded')}</span>
          </div>
        </div>
      </fieldset>
    </form>
  )
}
