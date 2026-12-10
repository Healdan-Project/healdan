// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { formatCount } from '@healdan/ui'
import { routes } from '../addresses'
import { wholeProblem } from '../settings/checks'
import { saveSettings, useIndexingSettings } from '../settings/queries'
import { SettingNumber, SettingRow, SettingSelect, SettingsSection, SettingText } from '../settings/SettingRow'
import { SettingsPage } from '../settings/SettingsPage'
import { t } from '../strings'
import styles from '../settings/Settings.module.css'

type A = adminComponents['schemas']

/** What a save takes: the seconds one file's text is read before the Indexer gives up, and the files read at once */
const TIMEOUT = { min: 10, max: 86_400 }
const THREADS = { min: 1, max: 8 }

const UNREADABLE: readonly A['IndexingUnreadable'][] = ['retry', 'skip', 'properties']

/**
 * Settings > Indexing, at /admin/settings/indexing (spec 7.8): which files' text is read, by the patterns of their names
 * (LogicalDOC's Indexer sets an excluded file to Skip; a reindex or Try Again that reaches it first indexes it by its
 * properties alone), what happens to a document whose
 * file's text can't be read, the time one file is given, the text kept from it (in characters, 0 all of it) and the
 * files read at once, which the reindex reads too. A change applies to what's indexed from now on, so the page links to
 * Reindex on Search Index; it says a restart is needed only where the server says so (`threadsNeedRestart`).
 */
export function IndexingSettingsView() {
  const api = useApi()
  const queryClient = useQueryClient()
  const title = t('admin.settings.indexing.title')
  return (
    <SettingsPage<A['IndexingSettings']>
      title={title}
      query={useIndexingSettings()}
      // Every member but threadsNeedRestart, which the page only shows
      save={({ includes, excludes, unreadable, timeoutSeconds, maxTextCharacters, threads }) =>
        saveSettings(api, queryClient, '/v1/admin/settings/indexing', { includes, excludes, unreadable, timeoutSeconds, maxTextCharacters, threads } satisfies A['IndexingSettingsChange'])
      }
      check={(values) => ({
        timeoutSeconds: wholeProblem(values.timeoutSeconds, TIMEOUT.min, TIMEOUT.max),
        maxTextCharacters: wholeProblem(values.maxTextCharacters, 0),
        threads: wholeProblem(values.threads, THREADS.min, THREADS.max),
      })}
    >
      {({ values, stored, change, error }) => (
        <>
          <SettingsSection title={t('admin.settings.indexing.filesSection')}>
            <SettingRow label={t('admin.settings.indexing.includes')} hint={t('admin.settings.indexing.includesHint')} error={error('includes')}>
              {(control) => <SettingText control={control} value={values.includes} onChange={(includes) => change({ includes })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.indexing.excludes')} hint={t('admin.settings.indexing.excludesHint')} error={error('excludes')}>
              {(control) => <SettingText control={control} value={values.excludes} onChange={(excludes) => change({ excludes })} />}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.indexing.unreadable')}
              hint={`${t(`admin.settings.indexing.unreadableHint.${values.unreadable}`)} ${t('admin.settings.indexing.unreadableHealdan')}`}
              error={error('unreadable')}
            >
              {(control) => (
                <SettingSelect
                  control={control}
                  value={values.unreadable}
                  onChange={(unreadable) => change({ unreadable: unreadable as A['IndexingUnreadable'] })}
                  options={UNREADABLE.map((value) => ({ value, label: t(`admin.settings.indexing.unreadable.${value}`) }))}
                />
              )}
            </SettingRow>
          </SettingsSection>
          <SettingsSection title={t('admin.settings.indexing.workSection')}>
            <SettingRow
              label={t('admin.settings.indexing.timeoutSeconds')}
              // LogicalDOC's 0, no limit, which a save refuses: said where it's stored, with what a save takes
              hint={stored.timeoutSeconds === 0 ? t('admin.settings.indexing.timeoutNoLimit', { min: formatCount(TIMEOUT.min) }) : t('admin.settings.indexing.timeoutHint')}
              unit={t('admin.settings.unit.seconds')}
              error={error('timeoutSeconds')}
            >
              {(control) => <SettingNumber control={control} value={values.timeoutSeconds} onChange={(timeoutSeconds) => change({ timeoutSeconds })} />}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.indexing.maxTextCharacters')}
              hint={t('admin.settings.indexing.maxTextHint')}
              unit={t('admin.settings.unit.characters')}
              error={error('maxTextCharacters')}
            >
              {(control) => <SettingNumber control={control} value={values.maxTextCharacters} onChange={(maxTextCharacters) => change({ maxTextCharacters })} />}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.indexing.threads')}
              hint={
                // A number LogicalDOC's own screen stored outside what a save takes: said where it's stored, with what a save takes
                stored.threads < THREADS.min || stored.threads > THREADS.max
                  ? t('admin.settings.indexing.threadsOutside', { count: formatCount(stored.threads), min: formatCount(THREADS.min), max: formatCount(THREADS.max) })
                  : stored.threadsNeedRestart
                    ? `${t('admin.settings.indexing.threadsHint')} ${t('admin.settings.indexing.threadsRestart')}`
                    : t('admin.settings.indexing.threadsHint')
              }
              error={error('threads')}
            >
              {(control) => <SettingNumber control={control} value={values.threads} onChange={(threads) => change({ threads })} />}
            </SettingRow>
          </SettingsSection>
          <p className={styles.note}>
            {t('admin.settings.indexing.fromNowOn')}{' '}
            <Link to={routes.searchIndex} search={{ reindex: 'everything' }} className={styles.link}>
              {t('admin.settings.indexing.reindex')}
            </Link>
          </p>
        </>
      )}
    </SettingsPage>
  )
}
