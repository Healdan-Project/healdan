// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { useApi, useMe } from '@healdan/shell'
import { Button, StatusDot } from '@healdan/ui'
import { Refusal } from '../forms/Refusal'
import { adminKeys } from '../queries'
import { textProblem, wholeProblem } from '../settings/checks'
import { saveSettings, useEmailPage, type EmailPage } from '../settings/queries'
import { SentEmailSection } from '../settings/SentEmail'
import { SettingNumber, SettingRow, SettingSelect, SettingsSection, SettingText } from '../settings/SettingRow'
import { SettingsPage } from '../settings/SettingsPage'
import { signInKeys } from '../signin/queries'
import { t } from '../strings'
import styles from '../settings/Settings.module.css'

type A = adminComponents['schemas']

const KINDS: readonly A['EmailKind'][] = ['smtp', 'microsoft365']
const SECURITIES: readonly A['EmailSecurity'][] = ['none', 'starttls', 'tls', 'ssl']

/** The longest a server's address may be */
const HOST_MAX = 255
/** The longest any other text of the page may be */
const TEXT_MAX = 255
/** A tenant, its ID or a domain, as the server takes it: it goes into the path of Microsoft's token address as it is */
const TENANT = /^[A-Za-z0-9.-]+$/

/**
 * Email's change as Save sends it: the page's own fields, trimmed, and a secret only where one was typed, as an empty
 * one keeps what's stored; never what the page only shows (`hasPassword`, `hasClientSecret`, `setUp`, `sentFolder`). A
 * secret can't be cleared, and the kind not shown keeps its own stored, which the page doesn't suggest otherwise. The
 * folder for copies of sent email is sent as its id, 0 for none, with the subfolders they're filed into.
 */
function changeOf(values: EmailPage): A['EmailSettingsChange'] {
  const change: A['EmailSettingsChange'] = {
    kind: values.kind,
    host: values.host.trim(),
    port: values.port,
    security: values.security,
    username: values.username.trim(),
    sender: values.sender.trim(),
    clientId: values.clientId.trim(),
    clientTenant: values.clientTenant.trim(),
    // Always sent, 0 for none, as the server needs it, so a page that didn't know of it can't turn copies off
    sentFolderId: values.sentFolderId ?? 0,
    sentFoldering: values.sentFoldering,
  }
  if (values.kind === 'smtp' && values.password !== '') change.password = values.password
  if (values.kind === 'microsoft365' && values.clientSecret !== '') change.clientSecret = values.clientSecret
  return change
}

/** A secret's line: set and kept unless one is typed, or not set; never the secret itself */
const secretHint = (stored: boolean) => t(stored ? 'admin.settings.email.secretSet' : 'admin.settings.email.secretNotSet')

/**
 * Settings > Email, at /admin/settings/email (spec 7.6): a banner that says whether outgoing email is set up, as stored,
 * and what Healdan uses it for; the mail server (its kind, SMTP or Microsoft 365, which swaps the password for a client
 * ID, client secret and tenant; the server, port, security and username), each secret write-only; the From address;
 * Copies of Sent Email (issue #373), the folder a copy of each email sent is kept in; and Send Test Email, to the
 * signed-in administrator's own address with the saved settings, offered only with no unsaved change, which says what
 * the mail server answered.
 */
export function EmailSettingsView() {
  const api = useApi()
  const queryClient = useQueryClient()
  const query = useEmailPage()
  const setUp = query.data?.setUp
  return (
    <SettingsPage<EmailPage>
      title={t('admin.settings.email.title')}
      status={<StatusDot status={setUp ? 'ok' : 'off'}>{t(setUp ? 'admin.settings.email.setUp' : 'admin.settings.email.notSetUp')}</StatusDot>}
      query={query}
      save={async (values) => {
        await saveSettings(api, queryClient, '/v1/admin/settings/email', changeOf(values))
        // Sign-In says whether its alert can be sent, and the Dashboard whether outgoing email is set up
        void queryClient.invalidateQueries({ queryKey: signInKeys.all })
        void queryClient.invalidateQueries({ queryKey: adminKeys.dashboard })
      }}
      check={(values, stored) => {
        const m365 = values.kind === 'microsoft365'
        return {
          host: textProblem(values.host, HOST_MAX),
          port: wholeProblem(values.port, 1, 65535),
          username: textProblem(values.username, TEXT_MAX, !m365),
          sender: textProblem(values.sender, TEXT_MAX),
          clientId: m365 ? textProblem(values.clientId, TEXT_MAX) : undefined,
          clientSecret: m365 && !stored.hasClientSecret && values.clientSecret === '' ? t('admin.settings.required') : undefined,
          clientTenant: m365
            ? (textProblem(values.clientTenant, TEXT_MAX) ?? (TENANT.test(values.clientTenant.trim()) ? undefined : t('admin.settings.email.tenantBad')))
            : undefined,
        }
      }}
    >
      {({ values, stored, change, error, dirty, saving }) => (
        <>
          <p className={styles.banner}>{t(stored.setUp ? 'admin.settings.email.setUpLine' : 'admin.settings.email.notSetUpLine')}</p>
          <SettingsSection title={t('admin.settings.email.serverSection')}>
            <SettingRow label={t('admin.settings.email.kind')} hint={t('admin.settings.email.kindHint')} error={error('kind')}>
              {(control) => (
                <SettingSelect
                  control={control}
                  value={values.kind}
                  onChange={(kind) => change({ kind: kind === 'microsoft365' ? 'microsoft365' : 'smtp' })}
                  options={KINDS.map((kind) => ({ value: kind, label: t(`admin.settings.email.kind.${kind}`) }))}
                />
              )}
            </SettingRow>
            <SettingRow label={t('admin.settings.email.host')} error={error('host')}>
              {(control) => <SettingText control={control} value={values.host} onChange={(host) => change({ host })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.email.port')} error={error('port')}>
              {(control) => <SettingNumber control={control} value={values.port} onChange={(port) => change({ port })} />}
            </SettingRow>
            <SettingRow label={t('admin.settings.email.security')} error={error('security')}>
              {(control) => (
                <SettingSelect
                  control={control}
                  value={values.security}
                  onChange={(security) => change({ security: SECURITIES.find((one) => one === security) ?? 'none' })}
                  options={SECURITIES.map((security) => ({ value: security, label: t(`admin.settings.email.security.${security}`) }))}
                />
              )}
            </SettingRow>
            <SettingRow
              label={t('admin.settings.email.username')}
              hint={values.kind === 'microsoft365' ? t('admin.settings.email.usernameM365') : undefined}
              error={error('username')}
            >
              {(control) => <SettingText control={control} value={values.username} onChange={(username) => change({ username })} />}
            </SettingRow>
            {values.kind === 'smtp' ? (
              <SettingRow label={t('admin.settings.email.password')} hint={secretHint(stored.hasPassword)} error={error('password')}>
                {(control) => <SettingText control={control} type="password" value={values.password} onChange={(password) => change({ password })} />}
              </SettingRow>
            ) : (
              <>
                <SettingRow label={t('admin.settings.email.clientId')} error={error('clientId')}>
                  {(control) => <SettingText control={control} value={values.clientId} onChange={(clientId) => change({ clientId })} />}
                </SettingRow>
                <SettingRow label={t('admin.settings.email.clientSecret')} hint={secretHint(stored.hasClientSecret)} error={error('clientSecret')}>
                  {(control) => <SettingText control={control} type="password" value={values.clientSecret} onChange={(clientSecret) => change({ clientSecret })} />}
                </SettingRow>
                <SettingRow label={t('admin.settings.email.clientTenant')} error={error('clientTenant')}>
                  {(control) => <SettingText control={control} value={values.clientTenant} onChange={(clientTenant) => change({ clientTenant })} />}
                </SettingRow>
              </>
            )}
          </SettingsSection>
          <SettingsSection title={t('admin.settings.email.peopleSection')}>
            <SettingRow label={t('admin.settings.email.sender')} error={error('sender')}>
              {(control) => <SettingText control={control} value={values.sender} onChange={(sender) => change({ sender })} />}
            </SettingRow>
          </SettingsSection>
          <SentEmailSection values={values} stored={stored} change={change} error={error} />
          <SettingsSection title={t('admin.settings.email.testSection')}>
            <TestEmail unsaved={dirty || saving} />
          </SettingsSection>
        </>
      )}
    </SettingsPage>
  )
}

/** What Send Test Email found: what the server answered, or that it couldn't be asked */
type Tested = { answer: A['TestEmail'] } | { failure: unknown }

/**
 * Send Test Email: to the signed-in administrator's own address, with the saved settings, so it's greyed while a change
 * is unsaved, and says why. Says what came of it: sent, or what the mail server answered, as text, its own lines kept.
 */
function TestEmail({ unsaved }: { unsaved: boolean }) {
  const api = useApi()
  const email = useMe().data?.email
  const why = useId()
  const [sending, setSending] = useState(false)
  const [tested, setTested] = useState<Tested>()

  async function send() {
    setSending(true)
    setTested(undefined)
    try {
      setTested({ answer: await api.send<A['TestEmail']>('POST', '/v1/admin/settings/email/test') })
    } catch (failure) {
      setTested({ failure })
    } finally {
      setSending(false)
    }
  }

  const answer = tested !== undefined && 'answer' in tested ? tested.answer : undefined
  return (
    <div className={styles.saveBar}>
      <p className={styles.note}>{email ? t('admin.settings.email.testTo', { email }) : t('admin.settings.email.testToYou')}</p>
      <div className={styles.buttons}>
        <Button isDisabled={unsaved} aria-describedby={unsaved ? why : undefined} isPending={sending} onPress={() => void send()}>
          {t('admin.settings.email.test')}
        </Button>
        {unsaved && (
          <span id={why} className={styles.recorded}>
            {t('admin.settings.email.testUnsaved')}
          </span>
        )}
      </div>
      <div role="status">
        {answer?.sent === true && <p className={styles.said}>{t('admin.settings.email.testSent', { to: answer.to })}</p>}
        {answer?.sent === false && (
          <>
            <p className={styles.said}>{t('admin.settings.email.testNotSent', { to: answer.to })}</p>
            <pre className={styles.answer}>{answer.answer}</pre>
          </>
        )}
      </div>
      {tested !== undefined && 'failure' in tested && <Refusal failure={tested.failure} />}
    </div>
  )
}
