// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useCallback } from 'react'
import { ApiError } from '@healdan/api'
import { useMessageFor } from './messages'

// What a refusal says, in every form and dialog (shared UI audit, docs/superpowers/specs/2026-12-12-shared-ui-audit.md
// §3.2): first the Admin app's (P2-R12), now any app's.

/**
 * The problems whose `detail` is a rule's sentence: `refused`, the Sign-In rules' own codes, which say which change, and
 * Settings › Properties' `busy`, which says what held the change (people filing, or a save of the settings)
 */
const RULE_CODES: readonly string[] = ['refused', 'provider-linked', 'not-linked', 'busy']

/**
 * The rule's own sentence a refusal carries, which Healdan writes to be shown as it is (P2-R12), or undefined when it
 * carries none: the `detail` of a `409 refused`, `provider-linked`, `not-linked` or `busy`, and the `message` of a problem a
 * check found (`MatterProblem`, `TemplateProblem`). The only other server text shown is each field's `detail` of a
 * Settings page's `422 validation`, Raise…'s and a search folder's conditions', a rule's sentence shown beside its field
 * (`settings/checks.ts`' `fieldSentences`); nothing else the server says is ever shown, and an ordinary Error's message never is.
 */
export function ruleSentence(refusal: unknown): string | undefined {
  if (refusal instanceof ApiError) return RULE_CODES.includes(refusal.code) && refusal.detail.trim() !== '' ? refusal.detail : undefined
  if (refusal instanceof Error || refusal === null || typeof refusal !== 'object') return undefined
  const { code, message } = refusal as { code?: unknown; message?: unknown }
  return typeof code === 'string' && typeof message === 'string' && message.trim() !== '' ? message : undefined
}

/**
 * What every Admin form and dialog says of a refusal (P2-R12): the rule's own sentence when it has one (ruleSentence),
 * else the catalogue's message for the problem's code, with the app's own catalogue (useMessageFor). React draws the
 * sentence as text. A `422 validation` names its fields, which a form shows beside them (`fieldErrors`) rather than here.
 */
export function useRefusalFor(): (refusal: unknown) => string {
  const messageFor = useMessageFor()
  return useCallback((refusal: unknown) => ruleSentence(refusal) ?? messageFor(refusal), [messageFor])
}
