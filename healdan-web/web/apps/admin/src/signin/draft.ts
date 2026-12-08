// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { t } from '../strings'
import type { AdminStringKey } from '../strings/en-US'

type A = adminComponents['schemas']

/** The server's limits (SignInProviders), which the page says before Save */
export const LIMITS = { label: 60, issuer: 1000, clientId: 255, claim: 100, groupValue: 255 } as const

/** Claims some providers let people change, which can't name a person (SignInProviders.MUTABLE_CLAIMS) */
const MUTABLE_CLAIMS = ['email', 'preferred_username', 'upn', 'unique_name', 'name', 'nickname']

/** A row of the group map being edited: the provider's group, the Healdan group picked, and whether that group was deleted */
export interface MapRow {
  /** Unique among the rows, as the page draws them */
  key: string
  value: string
  group: A['GroupBrief'] | null
  /** The stored row's group was deleted: it shows so, and goes at the next save */
  deleted: boolean
}

/**
 * A provider's page as it's being edited, Details and Group Map together, as one Save sends both. The client secret is
 * only what's typed, never what's stored, and lives only here until it's sent.
 */
export interface Draft {
  label: string
  issuer: string
  clientId: string
  secret: string
  identityClaim: string
  usernameClaim: string
  emailClaim: string
  groupsClaim: string
  linkByEmail: boolean
  groups: MapRow[]
}

/** The fields a `422 validation` can name, which the page shows beside them */
export const FIELDS = ['label', 'issuer', 'clientId', 'secret', 'identityClaim', 'usernameClaim', 'emailClaim', 'groupsClaim'] as const
export type Field = (typeof FIELDS)[number]

export function draftOf(provider: A['SignInProvider']): Draft {
  return {
    label: provider.label,
    issuer: provider.issuer ?? '',
    clientId: provider.clientId ?? '',
    secret: '',
    identityClaim: provider.identityClaim,
    usernameClaim: provider.usernameClaim,
    emailClaim: provider.emailClaim,
    groupsClaim: provider.groupsClaim,
    linkByEmail: provider.linkByEmail,
    groups: provider.groups.map((row, index) => ({
      key: `stored-${index}`,
      value: row.value,
      group: { id: row.groupId, name: row.groupName ?? String(row.groupId) },
      deleted: row.deleted,
    })),
  }
}

/** Whether the draft differs from what's stored: a field, a row of the map, or a secret typed */
export function changed(draft: Draft, provider: A['SignInProvider']): boolean {
  const stored = draftOf(provider)
  const same = (one: MapRow, other: MapRow | undefined) => other !== undefined && one.value === other.value && one.group?.id === other.group?.id
  return (
    draft.secret.trim() !== '' ||
    FIELDS.some((field) => field !== 'secret' && draft[field] !== stored[field]) ||
    draft.linkByEmail !== stored.linkByEmail ||
    draft.groups.length !== stored.groups.length ||
    draft.groups.some((row, index) => !same(row, stored.groups[index]))
  )
}

/**
 * What Save sends: the whole page, trimmed, the map without its deleted groups' rows, the secret only when one is typed,
 * and whether it's on as stored. `preset` and `adding` go only with a new provider's first save, so it adds the provider
 * and any other save only changes one, and `newKey` only when the administrator chose to make a new secret key.
 */
export function changeOf(draft: Draft, enabled: boolean, extra: { preset?: A['SignInPreset']; newKey?: boolean; adding?: boolean } = {}): A['SignInProviderChange'] {
  const change: A['SignInProviderChange'] = {
    label: draft.label.trim(),
    enabled,
    issuer: draft.issuer.trim(),
    clientId: draft.clientId.trim(),
    identityClaim: draft.identityClaim.trim(),
    usernameClaim: draft.usernameClaim.trim(),
    emailClaim: draft.emailClaim.trim(),
    groupsClaim: draft.groupsClaim.trim(),
    linkByEmail: draft.linkByEmail,
    groups: draft.groups.filter((row) => !row.deleted && row.group !== null).map((row) => ({ value: row.value.trim(), groupId: row.group!.id })),
  }
  if (extra.preset !== undefined) change.preset = extra.preset
  if (draft.secret.trim() !== '') change.secret = draft.secret
  if (extra.newKey) change.newKey = true
  if (extra.adding) change.adding = true
  return change
}

/** The stored provider as Save would send it, with `enabled` as given: Turn On and Turn Off, which change nothing else */
export function storedChange(provider: A['SignInProvider'], enabled: boolean): A['SignInProviderChange'] {
  return changeOf(draftOf(provider), enabled)
}

/** A problem with the draft, said before Save, and the field it's about when it's one of the page's */
export interface DraftProblem {
  key: string
  sentence: string
  field?: Field
}

const NAMES: Record<Exclude<Field, 'secret'>, { name: AdminStringKey; max: number }> = {
  label: { name: 'admin.provider.field.label', max: LIMITS.label },
  issuer: { name: 'admin.provider.field.issuer', max: LIMITS.issuer },
  clientId: { name: 'admin.provider.field.clientId', max: LIMITS.clientId },
  identityClaim: { name: 'admin.provider.field.identityClaim', max: LIMITS.claim },
  usernameClaim: { name: 'admin.provider.field.usernameClaim', max: LIMITS.claim },
  emailClaim: { name: 'admin.provider.field.emailClaim', max: LIMITS.claim },
  groupsClaim: { name: 'admin.provider.field.groupsClaim', max: LIMITS.claim },
}

/**
 * What the server would refuse of the draft (SignInProviders.save), in its words, in the order it checks: each field empty
 * or too long, the issuer not https:// (or not http:// either, where the server takes plain HTTP, `httpAllowed`, as a
 * test stack's sign-in overlay has it), an identity claim people can change, no secret typed for a provider with none
 * stored (a new one's first save, or one saved before without), then each row of the group map with no provider group
 * or no Healdan group. The server still checks the rest, as whether the issuer is an address at all, and its refusal is
 * said before Save too.
 */
export function problemsOf(draft: Draft, needsSecret: boolean, httpAllowed: boolean): DraftProblem[] {
  const problems: DraftProblem[] = []
  for (const field of Object.keys(NAMES) as (keyof typeof NAMES)[]) {
    const value = draft[field].trim()
    const { name, max } = NAMES[field]
    if (value === '') problems.push({ key: field, field, sentence: t('admin.provider.problem.empty', { field: t(name) }) })
    else if (value.length > max) problems.push({ key: field, field, sentence: t('admin.provider.problem.tooLong', { field: t(name), max }) })
    else if (field === 'issuer' && !(httpAllowed ? /^https?:\/\//i : /^https:\/\//i).test(value)) {
      problems.push({ key: field, field, sentence: t('admin.provider.problem.https') })
    }
    else if (field === 'identityClaim' && MUTABLE_CLAIMS.includes(value.toLowerCase())) {
      problems.push({ key: field, field, sentence: t('admin.provider.problem.mutable', { claim: value.toLowerCase() }) })
    }
    if (field === 'clientId' && needsSecret && draft.secret.trim() === '') {
      problems.push({ key: 'secret', field: 'secret', sentence: t('admin.provider.problem.empty', { field: t('admin.provider.field.secret') }) })
    }
  }
  draft.groups.forEach((row, index) => {
    if (row.deleted) return
    const n = index + 1
    const value = row.value.trim()
    if (value === '') problems.push({ key: `${row.key}-value`, sentence: t('admin.provider.problem.groupValue', { n }) })
    else if (value.length > LIMITS.groupValue) problems.push({ key: `${row.key}-value`, sentence: t('admin.provider.problem.groupValueLong', { n, max: LIMITS.groupValue }) })
    if (row.group === null) problems.push({ key: `${row.key}-group`, sentence: t('admin.provider.problem.groupPick', { n }) })
  })
  return problems
}
