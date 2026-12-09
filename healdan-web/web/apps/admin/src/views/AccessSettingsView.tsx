// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { routes } from '../addresses'
import { wholeProblem } from '../settings/checks'
import { saveSettings, useAccessSettings, useEmailSettings } from '../settings/queries'
import { SettingList, SettingNumber, SettingRow, SettingsSection, SettingSwitch } from '../settings/SettingRow'
import { SettingsPage } from '../settings/SettingsPage'
import { t } from '../strings'
import styles from '../settings/Settings.module.css'

type A = adminComponents['schemas']

/** The floors and ceilings a save takes (spec 7.4) */
const MIN_LENGTH = { min: 8, max: 64 }
const DAYS_MAX = 3650
const IDLE_MIN = 5
const RECHECK_MIN = 1

/** The kinds of character a password must include, each a switch */
const KINDS = ['upper', 'lower', 'digit', 'symbol'] as const

/** Passwords and Sessions' change as Save sends it: every field but `checkAtSignIn`, which the page only reads */
function changeOf(values: A['AccessSettings']): A['AccessSettingsChange'] {
  const { checkAtSignIn, ...change } = values
  void checkAtSignIn
  return change
}

/**
 * Whether a change tightens the password rules, so a person whose stored password met them may not now: a longer
 * minimum, or a kind of character turned on
 */
function tightened(values: A['AccessSettings'], stored: A['AccessSettings']): boolean {
  return values.minLength > stored.minLength || KINDS.some((kind) => values[kind] && !stored[kind])
}

/**
 * Settings > Passwords and Sessions, at /admin/settings/access (spec 7.4): the password rules (minimum length, the four
 * kinds a password must include, each a switch, the days before one expires, 0 never, whether one used before is
 * refused, and whether the sign-in page offers Forgot Your Password?, which says when outgoing email isn't set up, with
 * the way to Email), and the sessions (a browser's idle sign-out, a device's days unused and at most, a provider sign-in's
 * re-check, and the other sites allowed to call the API, one a line). A stored value below a save's floor shows as it is,
 * its problem beside it. While LogicalDOC checks passwords at sign-in (`checkAtSignIn`, shown nowhere and never sent), a
 * change that tightens the rules says before Save that it asks those people for a new password.
 */
export function AccessSettingsView() {
  const api = useApi()
  const queryClient = useQueryClient()
  const email = useEmailSettings()
  const emailSetUp = email.data?.setUp
  return (
    <SettingsPage<A['AccessSettings']>
      title={t('admin.settings.access.title')}
      query={useAccessSettings()}
      save={(values) => saveSettings(api, queryClient, '/v1/admin/settings/access', changeOf(values))}
      check={(values) => ({
        minLength: wholeProblem(values.minLength, MIN_LENGTH.min, MIN_LENGTH.max),
        expireDays: wholeProblem(values.expireDays, 0, DAYS_MAX),
        idleMinutes: values.idleMinutes === 0 ? t('admin.settings.access.idleNever', { min: IDLE_MIN }) : wholeProblem(values.idleMinutes, IDLE_MIN),
        deviceIdleDays: wholeProblem(values.deviceIdleDays, 1, DAYS_MAX),
        deviceMaxDays:
          wholeProblem(values.deviceMaxDays, 1, DAYS_MAX) ??
          (Number.isFinite(values.deviceIdleDays) && values.deviceMaxDays < values.deviceIdleDays ? t('admin.settings.access.deviceMaxShorter') : undefined),
        recheckMinutes: wholeProblem(values.recheckMinutes, RECHECK_MIN),
      })}
      warnBeforeSave={(values, stored) => (stored.checkAtSignIn && tightened(values, stored) ? [t('admin.settings.access.tightened')] : [])}
    >
      {({ values, change, error }) => (
        <>
          <SettingsSection title={t('admin.settings.access.passwordsSection')}>
            <SettingRow label={t('admin.settings.access.minLength')} unit={t('admin.settings.unit.characters')} error={error('minLength')}>
              {(control) => <SettingNumber control={control} value={values.minLength} onChange={(minLength) => change({ minLength })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.access.mustInclude')} hint={t('admin.settings.access.mustIncludeHint')} group>
              {(control) => (
                <div role="group" aria-labelledby={control.labelId} aria-describedby={control.describedBy} className={styles.choices}>
                  {KINDS.map((kind) => (
                    <SettingSwitch key={kind} label={t(`admin.settings.access.${kind}`)} checked={values[kind]} onChange={(on) => change({ [kind]: on } as Pick<A['AccessSettings'], typeof kind>)} />
                  ))}
                </div>
              )}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.access.expireDays')}
              hint={t('admin.settings.access.zeroNever')}
              unit={t('admin.settings.unit.days')}
              error={error('expireDays')}
            >
              {(control) => <SettingNumber control={control} value={values.expireDays} onChange={(expireDays) => change({ expireDays })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.access.refuseUsedBefore')} hint={t('admin.settings.access.refuseUsedBeforeHint')} error={error('refuseUsedBefore')}>
              {(control) => <SettingSwitch control={control} checked={values.refuseUsedBefore} onChange={(refuseUsedBefore) => change({ refuseUsedBefore })} />}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.access.offerForgot')}
              hint={emailSetUp === undefined ? undefined : t(emailSetUp ? 'admin.settings.access.offerForgotSetUp' : 'admin.settings.access.offerForgotNotSetUp')}
              error={error('offerForgot')}
            >
              {(control) => (
                <>
                  <SettingSwitch control={control} checked={values.offerForgot} onChange={(offerForgot) => change({ offerForgot })} />
                  {emailSetUp === false && (
                    <Link to={routes.settingsEmail} className={styles.link}>
                      {t('admin.settings.setUpEmail')}
                    </Link>
                  )}
                </>
              )}
            </SettingRow>
          </SettingsSection>
          <SettingsSection title={t('admin.settings.access.sessionsSection')}>
            <SettingRow label={t('admin.settings.access.idleMinutes')} unit={t('admin.settings.unit.minutes')} error={error('idleMinutes')}>
              {(control) => <SettingNumber control={control} value={values.idleMinutes} onChange={(idleMinutes) => change({ idleMinutes })} />}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.access.deviceIdleDays')}
              hint={t('admin.settings.access.deviceIdleDaysHint')}
              unit={t('admin.settings.unit.days')}
              error={error('deviceIdleDays')}
            >
              {(control) => <SettingNumber control={control} value={values.deviceIdleDays} onChange={(deviceIdleDays) => change({ deviceIdleDays })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.access.deviceMaxDays')} unit={t('admin.settings.unit.days')} error={error('deviceMaxDays')}>
              {(control) => <SettingNumber control={control} value={values.deviceMaxDays} onChange={(deviceMaxDays) => change({ deviceMaxDays })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.access.recheckMinutes')} unit={t('admin.settings.unit.minutes')} error={error('recheckMinutes')}>
              {(control) => <SettingNumber control={control} value={values.recheckMinutes} onChange={(recheckMinutes) => change({ recheckMinutes })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.access.apiOrigins')} hint={t('admin.settings.access.apiOriginsHint')} error={error('apiOrigins')}>
              {(control) => <SettingList control={control} by="lines" value={values.apiOrigins} onChange={(apiOrigins) => change({ apiOrigins })} />}
            </SettingRow>
          </SettingsSection>
        </>
      )}
    </SettingsPage>
  )
}
