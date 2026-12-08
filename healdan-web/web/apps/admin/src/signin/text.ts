// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { formatDateTime, type Status } from '@healdan/ui'
import { t } from '../strings'

type A = adminComponents['schemas']

/** What a provider's list row and its page have alike: whether it's on, and its last Check */
type Checked = Pick<A['SignInProviderRow'], 'enabled' | 'checked' | 'checkedOk'>

/** A provider's kind in words: Microsoft Entra ID, Authentik or Other */
export function kindOf(preset: A['SignInPreset']): string {
  return t(`admin.signIn.kind.${preset}`)
}

/**
 * A provider as a sentence names it: its button's words without the "Sign In with" they start with, so "Sign In with
 * Authentik" is "Authentik", as the mockups name it in the crumbs and the questions; the words as they are when they don't
 * start so, or when nothing would be left.
 */
export function providerName(label: string): string {
  const rest = /^\s*sign\s+in\s+with\s+(.+)$/i.exec(label)?.[1]?.trim()
  return rest === undefined || rest === '' ? label.trim() : rest
}

/** A provider's status in words: Off, or On with what its last Check found */
export function statusWords(provider: Checked): string {
  if (!provider.enabled) return t('admin.signIn.status.off')
  if (provider.checked === null || provider.checkedOk === null) return t('admin.signIn.status.unchecked')
  return t(provider.checkedOk ? 'admin.signIn.status.passed' : 'admin.signIn.status.failed')
}

/** The status's dot: off, on and passed, or on with something to look at */
export function statusDot(provider: Checked): Status {
  if (!provider.enabled) return 'off'
  return provider.checkedOk === true ? 'ok' : 'attention'
}

/** When an administrator's Check last ran, or Never since the settings last changed */
export function checkedWords(provider: Checked): string {
  return provider.checked === null ? t('admin.signIn.never') : formatDateTime(provider.checked)
}
