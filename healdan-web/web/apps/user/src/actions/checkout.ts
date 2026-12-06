// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { apiPath, type Api, type components } from '@healdan/api'
import { formatDateAndTime, formatDateTime, t } from '@healdan/ui'

type S = components['schemas']

/**
 * What a document's `hold` means to the person looking (R14). The web page is no device, so it can't take over a
 * check-out a device holds: it says who holds it, and never offers a take-over.
 */
export type HoldState =
  | { kind: 'free' }
  /** The person's own check-out from the web page, which belongs to no computer: Check In and Release work */
  | { kind: 'yours'; hold: S['HoldView'] }
  /** The person's own check-out on a computer, which releases it */
  | { kind: 'yourDevice'; hold: S['HoldView'] }
  | { kind: 'theirs'; hold: S['HoldView'] }
  /** `mine` when the person took the lock themselves */
  | { kind: 'locked'; hold: S['HoldView']; mine: boolean }

export function holdState(hold: S['HoldView'] | null, meId: number | undefined): HoldState {
  if (!hold) return { kind: 'free' }
  const mine = meId !== undefined && hold.by?.id === meId
  if (hold.kind === 'lock') return { kind: 'locked', hold, mine }
  if (mine) return hold.device ? { kind: 'yourDevice', hold } : { kind: 'yours', hold }
  return { kind: 'theirs', hold }
}

/**
 * Who has it, as a list row's marker says it, in its name and its tooltip: "Checked out by Priya Nair", "Locked by you".
 * No time and no computer, which the details' Check-Out Info has; nothing for a free document.
 */
export function holdLabel(state: HoldState): string | undefined {
  if (state.kind === 'free') return undefined
  const who = state.hold.by?.name ?? t('hold.someone')
  switch (state.kind) {
    case 'yours':
    case 'yourDevice':
      return t('hold.checkedOutByYou')
    case 'theirs':
      return t('hold.checkedOutBy', { who })
    case 'locked':
      return state.mine ? t('hold.lockedByYou') : t('hold.lockedBy', { who })
  }
}

/**
 * Who has it and since when, as a sentence, where a question or a refusal says why something can't be done: "Checked out
 * by Jamie Clarke since 3 Nov 2026, 10:00."; nothing for a free document.
 */
export function holdSentence(state: HoldState): string | undefined {
  if (state.kind === 'free') return undefined
  const { hold } = state
  const since = hold.since ? formatDateTime(hold.since) : undefined
  const who = hold.by?.name ?? t('hold.someone')
  switch (state.kind) {
    case 'yours':
      return since ? t('hold.yours', { since }) : t('hold.yoursUndated')
    case 'yourDevice':
      return since ? t('hold.yourDevice', { device: hold.device?.name ?? '', since }) : t('hold.yourDeviceUndated', { device: hold.device?.name ?? '' })
    case 'theirs':
      return since ? t('hold.theirs', { who, since }) : t('hold.theirsUndated', { who })
    case 'locked':
      return state.mine ? (since ? t('hold.lockedYou', { since }) : t('hold.lockedYouUndated')) : since ? t('hold.locked', { who, since }) : t('hold.lockedUndated', { who })
  }
}

/**
 * Whether the person may take a lock off (CE's Lock action, made in the Classic Interface): their own, or anyone's for an
 * administrator, as `DELETE /v1/documents/{n}/checkout` allows. Anyone else is refused (`409 locked`), so isn't offered it.
 */
export function mayUnlock(state: HoldState, admin: boolean | undefined): boolean {
  return state.kind === 'locked' && (state.mine || admin === true)
}

/** Who locked it and when, for an administrator's question before unlocking it: "Helen Ashcombe locked it on Nov 7, 2026 at 10:14 AM." */
export function lockedSentence(hold: S['HoldView']): string {
  const who = hold.by?.name ?? t('hold.someoneUser')
  const when = hold.since ? formatDateAndTime(hold.since) : undefined
  return when ? t('unlock.lockedOn', { who, date: when.date, time: when.time }) : t('unlock.lockedUndated', { who })
}

const HELPER_PREFIX = 'Healdan Helper on '

/**
 * Where a check-out is held, for the Checked Out to Me list: the computer (the helper's token name without "Healdan
 * Helper on ") and the app. A check-out from the web page has no computer.
 */
export function computerLabel(hold: S['HoldView'] | null): { computer: string; app: string | null } {
  if (!hold?.heldOn) return { computer: t('checkedOut.webPage'), app: null }
  const { name, app } = hold.heldOn
  const short = (name?.startsWith(HELPER_PREFIX) ? name.slice(HELPER_PREFIX.length) : name)?.trim()
  return { computer: short ? short : t('checkedOut.unknownComputer'), app }
}

export function checkOut(api: Api, docNumber: number): Promise<S['DocumentView']> {
  return api.send('POST', apiPath`/v1/documents/${docNumber}/checkout`)
}

/**
 * Ends the person's own check-out, or a lock: theirs, or anyone's for an administrator. A check-out another of their
 * computers holds is refused (`409 held-elsewhere`) unless `elsewhere` is the id of the computer the person was warned
 * would lose its unsaved work (spec 4.1); if the check-out has moved since, it stays where it is, and the release is
 * refused.
 */
export function release(api: Api, docNumber: number, options: { elsewhere?: string } = {}): Promise<S['DocumentView']> {
  return api.send('DELETE', apiPath`/v1/documents/${docNumber}/checkout`, undefined, options.elsewhere ? { elsewhere: options.elsewhere } : undefined)
}

/** What marks a document's own check-out, check-in or release while it runs (useCheckout), so every control that offers one waits for it */
export const holdKey = (docNumber: number | undefined) => ['hold', docNumber] as const

/** What marks a release or an unlock of several documents while it runs (ReleaseProvider), whose variables are its ReleaseBatch */
export const RELEASE_KEY = ['hold', 'release'] as const

/**
 * A document of a release, with the id of the other computer of the person's that holds it (`hold.device.id`), or
 * undefined when the web page holds it, as it does for every lock. ReleaseProvider decides that once, when Release is
 * pressed, and the decision is the one rule for what the warning lists, which computer it lists it under, and what is
 * sent as `elsewhere`.
 */
export type ReleaseTarget = S['DocumentView'] & { elsewhere: string | undefined }

/** What ReleaseProvider's mutation ends: check-outs, or locks (`unlock`), which it says in its own words */
export interface ReleaseBatch {
  targets: readonly ReleaseTarget[]
  unlock: boolean
}

export interface SaveOptions {
  /** `snapshot` for an ordinary save (2.1 becomes 2.2), `version` for the next major number (2.2 becomes 3.0) */
  kind: 'snapshot' | 'version'
  /** True when the save is only to be made while the document is the person's own check-out; false saves a free document and checks it in */
  ifHeld: boolean
}

/** Saves a file as the document's next version, from the version the person saw (`ifVersion`), under the document's own name. */
export function saveVersion(api: Api, document: S['DocumentView'], file: File, options: SaveOptions): Promise<S['DocumentView']> {
  const form = new FormData()
  // The document's own name, so a browser's name for the file can't change it
  const version = { kind: options.kind, name: document.name, ifHeld: options.ifHeld, ifVersion: document.version }
  form.append('version', new Blob([JSON.stringify(version)], { type: 'application/json' }))
  form.append('file', file, file.name)
  return api.send('POST', apiPath`/v1/documents/${document.docNumber}/versions`, form)
}

/** Saves a file as the document's next snapshot and checks it in; it must be the person's own check-out (`ifHeld`) and the version they saw. */
export function checkIn(api: Api, document: S['DocumentView'], file: File): Promise<S['DocumentView']> {
  return saveVersion(api, document, file, { kind: 'snapshot', ifHeld: true })
}

/** What a check-in's file picker offers: the document's extension with its dot, as the server keeps it; anything for a name without one */
export function checkInAccept(name: string): string | undefined {
  const dot = name.lastIndexOf('.')
  return dot > 0 && dot < name.length - 1 ? name.slice(dot) : undefined
}
