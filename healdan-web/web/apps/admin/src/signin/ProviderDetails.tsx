// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, useState, type ReactNode } from 'react'
import type { adminComponents } from '@healdan/api'
import { Button, CheckField, Icon, TextField, toast } from '@healdan/ui'
import { Refusal } from '../forms/Refusal'
import { t } from '../strings'
import type { Draft, Field } from './draft'
import { providerName } from './text'
import styles from './SignIn.module.css'

type A = adminComponents['schemas']

/** A value shown as text, which can't change here, with why or what to do with it: a group named by its label */
export function Fixed({ label, value, children }: { label: string; value: string; children?: ReactNode }) {
  const labelId = useId()
  return (
    <div role="group" aria-labelledby={labelId} className={styles.fixed}>
      <span id={labelId} className={styles.fixedLabel}>
        {label}
      </span>
      <span className={styles.fixedValue}>{value}</span>
      {children}
    </div>
  )
}

/**
 * The redirect address, with Copy. A copy the browser refuses (no permission, or the page not in front) says so beside it,
 * and the address stays to be selected.
 */
function RedirectAddress({ provider }: { provider: A['SignInProvider'] }) {
  const clipboard = typeof navigator === 'undefined' ? undefined : navigator.clipboard
  const [refused, setRefused] = useState(false)

  async function copy(to: Clipboard) {
    setRefused(false)
    try {
      await to.writeText(provider.redirect)
      toast(t('admin.provider.copied'))
    } catch {
      setRefused(true)
    }
  }

  return (
    <Fixed label={t('admin.provider.redirect')} value={provider.redirect}>
      <span className={styles.withCopy}>
        <span className={styles.note}>{t('admin.provider.redirectNote', { provider: providerName(provider.label) })}</span>
        {clipboard !== undefined && (
          <Button aria-label={t('admin.provider.copyName')} onPress={() => void copy(clipboard)}>
            <span className={styles.withCopy}>
              <Icon name="copy" size={14} />
              {t('admin.provider.copy')}
            </span>
          </Button>
        )}
      </span>
      {provider.redirectGuessed && <span className={styles.note}>{t('admin.provider.redirectGuessed')}</span>}
      {refused && <Refusal>{t('admin.provider.copyFailed')}</Refusal>}
    </Fixed>
  )
}

export interface ProviderDetailsProps {
  provider: A['SignInProvider']
  draft: Draft
  onChange: (change: Partial<Draft>) => void
  /** What the server's `422 validation` said of each field it named */
  errors: Map<string, string>
}

/**
 * A provider's Details (spec 7.1): Connection (the button's words, the issuer, the client ID, the client secret, write-only,
 * and the redirect address, read-only with Copy, and said to be a guess where Healdan has no public address), then Who a
 * Person Is (the identity, username, email and groups claims, and Link to an Existing Account by Email). The identity
 * claim and the issuer are shown as text while people are linked, with why. The secret's field is always empty: it says
 * only whether one is set, and only what's typed in it is sent.
 */
export function ProviderDetails({ provider, draft, onChange, errors }: ProviderDetailsProps) {
  const locked = provider.linked > 0
  const connectionId = useId()
  const whoId = useId()
  const field = (name: Exclude<Field, 'secret'>, label: string, description?: string) => (
    <TextField label={label} required value={draft[name]} onChange={(value) => onChange({ [name]: value })} error={errors.get(name)} description={description} />
  )
  return (
    <>
      <section aria-labelledby={connectionId} className={styles.section}>
        <h2 id={connectionId}>{t('admin.provider.connection')}</h2>
        {field('label', t('admin.provider.label'))}
        {locked ? (
          <Fixed label={t('admin.provider.issuer')} value={provider.issuer ?? ''}>
            <span className={styles.note}>{t('admin.provider.locked')}</span>
          </Fixed>
        ) : (
          field('issuer', t('admin.provider.issuer'), t('admin.provider.issuerNote'))
        )}
        {field('clientId', t('admin.provider.clientId'))}
        <TextField
          label={t('admin.provider.secret')}
          type="password"
          autoComplete="new-password"
          required={!provider.hasSecret}
          value={draft.secret}
          onChange={(secret) => onChange({ secret })}
          error={errors.get('secret')}
          description={provider.hasSecret ? t('admin.provider.secretSet') : t('admin.provider.secretNotSet')}
        />
        <RedirectAddress provider={provider} />
      </section>
      <section aria-labelledby={whoId} className={styles.section}>
        <h2 id={whoId}>{t('admin.provider.who')}</h2>
        {locked ? (
          <Fixed label={t('admin.provider.identityClaim')} value={provider.identityClaim}>
            <span className={styles.note}>{t('admin.provider.locked')}</span>
          </Fixed>
        ) : (
          field('identityClaim', t('admin.provider.identityClaim'), t('admin.provider.identityNote'))
        )}
        {field('usernameClaim', t('admin.provider.usernameClaim'))}
        {field('emailClaim', t('admin.provider.emailClaim'))}
        {field('groupsClaim', t('admin.provider.groupsClaim'))}
        <CheckField
          label={t('admin.provider.linkByEmail')}
          description={t(draft.linkByEmail ? 'admin.provider.linkByEmailOn' : 'admin.provider.linkByEmailOff')}
          checked={draft.linkByEmail}
          onChange={(linkByEmail) => onChange({ linkByEmail })}
        />
      </section>
    </>
  )
}
