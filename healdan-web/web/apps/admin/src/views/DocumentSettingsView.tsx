// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { formatCount } from '@healdan/ui'
import { wholeProblem } from '../settings/checks'
import { saveSettings, useDocumentSettings } from '../settings/queries'
import { SettingList, SettingNumber, SettingRow, SettingsSection } from '../settings/SettingRow'
import { SettingsPage } from '../settings/SettingsPage'
import { t } from '../strings'

type A = adminComponents['schemas']

const MB = 1024 ** 2

/** The most MB a ZIP's limit may be: its bytes stay a number the browser holds exactly, and a `long` on the server */
const ZIP_MOST_MB = Math.floor(Number.MAX_SAFE_INTEGER / MB)

/** A type a save refuses: one with a dot, a space or a comma in it */
const BAD_TYPE = /[.\s,]/

/**
 * Settings > Documents, at /admin/settings/documents (spec 7.5): filing's limits (the largest file, the types refused, the
 * largest Office file to preview) and copying's, downloading's and removing's (Copy To…'s and Download as ZIP's limits,
 * and the days removed items are kept), each number with its unit and what 0 means where it means something. The ZIP's
 * size is bytes on the server and MB here.
 */
export function DocumentSettingsView() {
  const api = useApi()
  const queryClient = useQueryClient()
  const title = t('admin.settings.documents.title')
  return (
    <SettingsPage<A['DocumentSettings']>
      title={title}
      query={useDocumentSettings()}
      save={(values) => saveSettings(api, queryClient, '/v1/admin/settings/documents', values satisfies A['DocumentSettings'])}
      check={(values) => ({
        largestFileMb: wholeProblem(values.largestFileMb, 1),
        refusedTypes: values.refusedTypes.some((type) => BAD_TYPE.test(type)) ? t('admin.settings.documents.refusedTypeBad') : undefined,
        previewLargestMb: wholeProblem(values.previewLargestMb, 0),
        copyMaxDocuments: wholeProblem(values.copyMaxDocuments, 1),
        zipMaxDocuments: wholeProblem(values.zipMaxDocuments, 1),
        // In bytes, said in MB as the field is
        zipMaxBytes:
          values.zipMaxBytes > ZIP_MOST_MB * MB ? t('admin.settings.between', { min: formatCount(1), max: formatCount(ZIP_MOST_MB) }) : wholeProblem(values.zipMaxBytes, 1, undefined, ZIP_MOST_MB * MB),
        removedDays: wholeProblem(values.removedDays, 1, 365),
      })}
    >
      {({ values, change, error }) => (
        <>
          <SettingsSection title={t('admin.settings.documents.filingSection')}>
            <SettingRow label={t('admin.settings.documents.largestFileMb')} hint={t('admin.settings.documents.largestFileHint')} unit={t('admin.settings.unit.mb')} error={error('largestFileMb')}>
              {(control) => <SettingNumber control={control} value={values.largestFileMb} onChange={(largestFileMb) => change({ largestFileMb })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.documents.refusedTypes')} hint={t('admin.settings.documents.refusedTypesHint')} error={error('refusedTypes')}>
              {(control) => <SettingList control={control} by="commas" value={values.refusedTypes} onChange={(refusedTypes) => change({ refusedTypes })} />}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.documents.previewLargestMb')}
              hint={t('admin.settings.documents.zeroNoLimit')}
              unit={t('admin.settings.unit.mb')}
              error={error('previewLargestMb')}
            >
              {(control) => <SettingNumber control={control} value={values.previewLargestMb} onChange={(previewLargestMb) => change({ previewLargestMb })} />}
            </SettingRow>
          </SettingsSection>
          <SettingsSection title={t('admin.settings.documents.copySection')}>
            <SettingRow label={t('admin.settings.documents.copyMaxDocuments')} unit={t('admin.settings.unit.documents')} error={error('copyMaxDocuments')}>
              {(control) => <SettingNumber control={control} value={values.copyMaxDocuments} onChange={(copyMaxDocuments) => change({ copyMaxDocuments })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.documents.zipMaxDocuments')} unit={t('admin.settings.unit.documents')} error={error('zipMaxDocuments')}>
              {(control) => <SettingNumber control={control} value={values.zipMaxDocuments} onChange={(zipMaxDocuments) => change({ zipMaxDocuments })} />}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.documents.zipMaxBytes')}
              hint={t('admin.settings.documents.zipMaxBytesHint')}
              unit={t('admin.settings.unit.mb')}
              error={error('zipMaxBytes')}
            >
              {(control) => <SettingNumber control={control} scale={MB} value={values.zipMaxBytes} onChange={(zipMaxBytes) => change({ zipMaxBytes })} />}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.documents.removedDays')}
              hint={t('admin.settings.documents.removedDaysHint')}
              unit={t('admin.settings.unit.days')}
              error={error('removedDays')}
            >
              {(control) => <SettingNumber control={control} value={values.removedDays} onChange={(removedDays) => change({ removedDays })} />}
            </SettingRow>
          </SettingsSection>
        </>
      )}
    </SettingsPage>
  )
}
