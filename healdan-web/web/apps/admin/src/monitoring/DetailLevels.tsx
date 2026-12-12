// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { ApiError, type adminComponents } from '@healdan/api'
import { ErrorPanel, useApi } from '@healdan/shell'
import { Button, PlainTable, SelectField, TableBox, toast } from '@healdan/ui'
import { Refusal } from '../forms/Refusal'
import { StaleNote } from '../people/StaleNote'
import { t } from '../strings'
import { adminEnUS } from '../strings/en-US'
import { AddPartDialog } from './AddPartDialog'
import { LEVELS, levelFits, levelsKey, resetLevel, setLevel, useLogLevels } from './levelQueries'
import styles from './DetailLevels.module.css'

type A = adminComponents['schemas']

/** A level in words, as Detail Levels says it; one the catalogue doesn't hold (a level the logging file names) as itself */
export function levelWords(level: string): string {
  const key = `admin.levels.level.${level.toUpperCase()}`
  return Object.hasOwn(adminEnUS, key) ? t(key as keyof typeof adminEnUS) : level
}

/**
 * The Server Log's Detail Levels tab (Stage 2 spec 7.13): only the parts of the server whose level was changed, each with
 * its level, which changes at once, what it shipped as, and Reset, which puts it back; Add a Part… takes another, Healdan's
 * own packages suggested. No level quieter than Error is offered, nor the root. A caution says what Debug costs, that a
 * level lasts across restarts until it's reset, and which parts can't be set more detailed than Info. A refusal, as a
 * part that would write secrets at that level, is said under the list in the server's sentence.
 */
export function DetailLevels() {
  const api = useApi()
  const queryClient = useQueryClient()
  const asked = useLogLevels()
  const [adding, setAdding] = useState(false)
  const [busy, setBusy] = useState<string>()
  const [failure, setFailure] = useState<unknown>()
  const actions = useRef<HTMLDivElement>(null)
  const list = useRef<HTMLDivElement>(null)
  // Where the focus goes once a reset is answered: Add a Part… after one that took the row away, the row's own Reset
  // after one that failed, as the row is still there
  const focusAfter = useRef<{ reset: string } | 'add'>(undefined)
  useEffect(() => {
    const after = focusAfter.current
    if (after === undefined || busy !== undefined) return
    focusAfter.current = undefined
    if (after === 'add') actions.current?.querySelector('button')?.focus()
    else [...(list.current?.querySelectorAll<HTMLButtonElement>('button[data-reset]') ?? [])].find((one) => one.dataset.reset === after.reset)?.focus()
  }, [busy])
  const page = asked.data
  // While any change is on its way every row holds, so no two answers, each the whole tab, can arrive out of order
  const holding = busy !== undefined
  if (page === undefined) return asked.isError ? <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} /> : <p className={styles.none}>{t('common.loading')}</p>
  // What the server offers, in its order, never quieter than Error
  const levels = page.levels.filter((one) => LEVELS.includes(one))

  async function change(logger: string, level: A['LogLevelName']) {
    setBusy(logger)
    setFailure(undefined)
    try {
      await setLevel(api, queryClient, logger, level)
      toast(t('admin.levels.changed', { part: logger, level: levelWords(level) }))
    } catch (error) {
      setFailure(error)
      if (error instanceof ApiError && error.status === 404) void queryClient.invalidateQueries({ queryKey: levelsKey })
    } finally {
      setBusy(undefined)
    }
  }

  async function reset(logger: string) {
    setBusy(logger)
    setFailure(undefined)
    try {
      await resetLevel(api, queryClient, logger)
      toast(t('admin.levels.wasReset', { part: logger }))
      // The row the focus was in has gone
      focusAfter.current = 'add'
    } catch (error) {
      setFailure(error)
      if (error instanceof ApiError && error.status === 404) void queryClient.invalidateQueries({ queryKey: levelsKey })
      // The row is still there, so the focus stays with it
      focusAfter.current = { reset: logger }
    } finally {
      setBusy(undefined)
    }
  }

  return (
    <>
      <StaleNote failed={asked.isError} onRetry={() => void asked.refetch()} />
      <p className={styles.about}>{t('admin.levels.about')}</p>
      <div ref={actions} className={styles.actions}>
        <Button
          isDisabled={holding}
          onPress={() => {
            setFailure(undefined)
            setAdding(true)
          }}
        >
          {t('admin.levels.add')}
        </Button>
      </div>
      {page.items.length === 0 ? (
        <p className={styles.none}>{t('admin.levels.none')}</p>
      ) : (
        <TableBox ref={list}>
          <PlainTable className={styles.table} aria-label={t('admin.levels.list')}>
            <thead>
              <tr>
                <th scope="col">{t('admin.levels.part')}</th>
                <th scope="col">{t('admin.levels.level')}</th>
                <th scope="col">{t('admin.levels.shipped')}</th>
                <th scope="col">{t('admin.levels.actions')}</th>
              </tr>
            </thead>
            <tbody>
              {page.items.map((item) => (
                <tr key={item.logger}>
                  <td className={styles.part}>
                    {item.logger}
                    {/* A level kept from before that the checks now refuse: skipped at each start, said in the server's sentence */}
                    {item.skipped !== null && <span className={styles.skipped}>{t('admin.levels.skipped', { why: item.skipped })}</span>}
                  </td>
                  <td>
                    <fieldset disabled={holding} className={styles.hold}>
                      <SelectField
                        label={t('admin.levels.levelOf', { part: item.logger })}
                        labelHidden
                        value={item.level}
                        onChange={(next) => {
                          const chosen = levels.find((one) => one === next)
                          if (chosen !== undefined && chosen !== item.level) void change(item.logger, chosen)
                        }}
                        // No Debug or Trace on a name with no dot, which covers too much of the server
                        options={levels.filter((one) => one === item.level || levelFits(item.logger, one)).map((one) => ({ value: one, label: levelWords(one) }))}
                      />
                    </fieldset>
                  </td>
                  <td className={item.shipped === null ? styles.muted : undefined}>{item.shipped === null ? t('admin.levels.shippedUnknown') : levelWords(item.shipped)}</td>
                  <td>
                    <Button variant="quiet" data-reset={item.logger} aria-label={t('admin.levels.resetName', { part: item.logger })} isDisabled={holding} onPress={() => void reset(item.logger)}>
                      {t('admin.levels.reset')}
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </PlainTable>
        </TableBox>
      )}
      <Refusal failure={failure} />
      <p className={styles.caution}>{t('admin.levels.caution')}</p>
      <p className={styles.secrets}>{t('admin.levels.secrets')}</p>
      {adding && (
        <AddPartDialog
          levels={levels}
          suggestions={page.suggestions}
          submit={async (logger, level) => {
            // Sent all the same, as the server applies it again, but said as no change: nothing is recorded
            const had = page.items.some((item) => item.logger === logger && item.level === level && item.skipped === null)
            await setLevel(api, queryClient, logger, level)
            toast(had ? t('admin.levels.already', { part: logger, level: levelWords(level) }) : t('admin.levels.changed', { part: logger, level: levelWords(level) }))
          }}
          onClose={() => setAdding(false)}
        />
      )}
    </>
  )
}
