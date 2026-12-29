// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, type ReactNode } from 'react'
import type { adminComponents } from '@healdan/api'
import { CheckField, CopyButton, Note, SectionHeading, TextField } from '@healdan/ui'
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
  return (
    <Fixed label={t('admin.provider.redirect')} value={provider.redirect}>
      <span className={styles.withCopy}>
        <Note as="span">{t('admin.provider.redirectNote', { provider: providerName(provider.label) })}</Note>
        <CopyButton text={provider.redirect} label={t('admin.provider.copy')} name={t('admin.provider.copyName')} copied={t('admin.provider.copied')} refused={t('admin.provider.copyFailed')} />
      </span>
      {provider.redirectGuessed && <Note as="span">{t('admin.provider.redirectGuessed')}</Note>}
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
        <SectionHeading id={connectionId}>{t('admin.provider.connection')}</SectionHeading>
        {field('label', t('admin.provider.label'))}
        {locked ? (
          <Fixed label={t('admin.provider.issuer')} value={provider.issuer ?? ''}>
            <Note as="span">{t('admin.provider.locked')}</Note>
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
        <SectionHeading id={whoId}>{t('admin.provider.who')}</SectionHeading>
        {locked ? (
          <Fixed label={t('admin.provider.identityClaim')} value={provider.identityClaim}>
            <Note as="span">{t('admin.provider.locked')}</Note>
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
