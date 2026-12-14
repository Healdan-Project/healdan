// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { t } from '../strings'

type S = components['schemas']

const HELPER_PREFIX = 'Healdan Helper on '

/** What a computer is called, as the native window says it (the helper's DeviceNames.Short): without the helper's prefix */
function shortName(tokenName: string): string {
  const name = tokenName.trim()
  if (name === '') return t('helper.hold.anotherComputer')
  return name.startsWith(HELPER_PREFIX) && name.length > HELPER_PREFIX.length ? name.slice(HELPER_PREFIX.length).trim() : name
}

/**
 * Who holds a document, as the native Open window says it under the title (the helper's Holds.Text), capitalised as the
 * line starts with it: "Checked out to you on MacBook", or "Checked out to Jane Smith". The API gives the computer only
 * to the person who holds the check-out. Never since when: a hold's `since` moves on every save. Nothing for a free
 * document; every hold reads as someone's while the person (`me`) isn't known yet.
 */
export function holderLine(hold: S['HoldView'] | null, me: number | undefined): string | undefined {
  if (!hold) return undefined
  const mine = me !== undefined && hold.by?.id === me
  const who = hold.by?.name ?? t('helper.hold.someone')
  if (hold.kind === 'lock') return mine ? t('helper.hold.lockedByYou') : t('helper.hold.lockedBy', { who })
  if (!mine) return t('helper.hold.theirs', { who })
  return hold.device ? t('helper.hold.yoursOn', { device: shortName(hold.device.name) }) : t('helper.hold.yours')
}
