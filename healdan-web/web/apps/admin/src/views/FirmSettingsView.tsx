// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, formatCount } from '@healdan/ui'
import { textProblem, wholeProblem } from '../settings/checks'
import { saveSettings, useFirmSettings } from '../settings/queries'
import { RaiseNumberDialog } from '../settings/RaiseNumberDialog'
import { SettingNumber, SettingRow, SettingSelect, SettingsSection, SettingText } from '../settings/SettingRow'
import { SettingsPage } from '../settings/SettingsPage'
import { t } from '../strings'
import styles from '../settings/Settings.module.css'

type A = adminComponents['schemas']

/** The longest a matter's label may be (SettingRules) */
const LABEL_MAX = 50

/** Days the Recent lists may look back, at most */
const RECENT_MAX = 3650

/** Firm's change as Save sends it: its own fields, trimmed, never the next doc # Raise… changes */
function changeOf(values: A['FirmSettings']): A['FirmSettingsChange'] {
  return {
    matterLabel: values.matterLabel.trim(),
    matterLabelPlural: values.matterLabelPlural.trim(),
    numbering: values.numbering,
    defaultClass: values.defaultClass.trim(),
    recentDays: values.recentDays,
  }
}

/**
 * Settings > Firm, at /admin/settings/firm (spec 7.3): what a matter is called, one and several, and how matter numbers
 * are handed out, firm-wide refused before Save while two clients share a number; the default Class, one of the Classes,
 * said before Save where the stored one no longer is; the next document number, shown, with Raise…; and how far back
 * the Recent lists look.
 */
export function FirmSettingsView() {
  const api = useApi()
  const queryClient = useQueryClient()
  const [raising, setRaising] = useState(false)
  const query = useFirmSettings()
  return (
    <>
      <SettingsPage<A['FirmSettings']>
        title={t('admin.settings.firm.title')}
        query={query}
        save={(values) => saveSettings(api, queryClient, '/v1/admin/settings/firm', changeOf(values))}
        check={(values) => ({
          matterLabel: textProblem(values.matterLabel, LABEL_MAX),
          matterLabelPlural: textProblem(values.matterLabelPlural, LABEL_MAX),
          numbering:
            values.numbering === 'SYSTEM_WIDE' && values.numberingClashes.length > 0 ? t('admin.settings.firm.clashes', { clashes: values.numberingClashes.join('; ') }) : undefined,
          // With no Class options the server takes any Class, so neither is one refused here
          defaultClass:
            values.classOptions.length === 0 || values.classOptions.includes(values.defaultClass.trim())
              ? undefined
              : t('admin.settings.firm.defaultClassGone', { name: values.defaultClass }),
          recentDays: wholeProblem(values.recentDays, 1, RECENT_MAX),
        })}
      >
        {({ values, stored, change, error }) => (
          <>
            <SettingsSection title={t('admin.settings.firm.matterSection')}>
              <SettingRow label={t('admin.settings.firm.matterLabel')} error={error('matterLabel')}>
                {(control) => <SettingText control={control} value={values.matterLabel} onChange={(matterLabel) => change({ matterLabel })} />}
              </SettingRow>
              <SettingRow label={t('admin.settings.firm.matterLabelPlural')} error={error('matterLabelPlural')}>
                {(control) => <SettingText control={control} value={values.matterLabelPlural} onChange={(matterLabelPlural) => change({ matterLabelPlural })} />}
              </SettingRow>
              <SettingRow label={t('admin.settings.firm.numbering')} hint={t('admin.settings.firm.numberingHint')} error={error('numbering')}>
                {(control) => (
                  <SettingSelect
                    control={control}
                    value={values.numbering}
                    onChange={(numbering) => change({ numbering: numbering === 'SYSTEM_WIDE' ? 'SYSTEM_WIDE' : 'PER_CLIENT' })}
                    options={[
                      { value: 'PER_CLIENT', label: t('admin.settings.firm.perClient') },
                      { value: 'SYSTEM_WIDE', label: t('admin.settings.firm.systemWide') },
                    ]}
                  />
                )}
              </SettingRow>
            </SettingsSection>
            <SettingsSection title={t('admin.settings.firm.documentsSection')}>
              <SettingRow label={t('admin.settings.firm.defaultClass')} hint={t('admin.settings.firm.defaultClassHint')} error={error('defaultClass')}>
                {(control) => (
                  <SettingSelect
                    control={control}
                    value={values.defaultClass}
                    onChange={(defaultClass) => change({ defaultClass })}
                    options={values.classOptions.map((name) => ({ value: name, label: name }))}
                  />
                )}
              </SettingRow>
              <SettingRow label={t('admin.settings.firm.nextNumber')} hint={t('admin.settings.firm.nextNumberHint')} group>
                {(control) => (
                  <div role="group" aria-labelledby={control.labelId} aria-describedby={control.describedBy} className={styles.shown}>
                    <span>{formatCount(stored.nextDocumentNumber)}</span>
                    <Button onPress={() => setRaising(true)}>{t('admin.settings.firm.raise')}</Button>
                  </div>
                )}
              </SettingRow>
              <SettingRow label={t('admin.settings.firm.recentDays')} hint={t('admin.settings.firm.recentDaysHint')} unit={t('admin.settings.unit.days')} error={error('recentDays')}>
                {(control) => <SettingNumber control={control} value={values.recentDays} onChange={(recentDays) => change({ recentDays })} />}
              </SettingRow>
            </SettingsSection>
          </>
        )}
      </SettingsPage>
      {/* Outside the page's form, so its own submit is never the page's */}
      {raising && query.data !== undefined && <RaiseNumberDialog current={query.data.nextDocumentNumber} onClose={() => setRaising(false)} />}
    </>
  )
}
