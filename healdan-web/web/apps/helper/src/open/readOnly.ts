// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'

type S = components['schemas']

/** A name's extension, with its dot and in lower case, as the helper reads one; none when there is no dot, or it ends one */
function extensionOf(name: string): string {
  const dot = name.lastIndexOf('.')
  return dot < 0 || dot === name.length - 1 ? '' : name.slice(dot).toLowerCase()
}

/**
 * Whether a new copy of the file opens read-only, as it goes to the Mac's default app: its extension isn't one of those
 * the helper's request says open for editing (`editable`, from its AppChooser; the helper pages' spec, section 4.3)
 */
export function opensReadOnly(name: string, editable: readonly string[]): boolean {
  return !editable.includes(extensionOf(name))
}

/**
 * Why the document opens read-only, whatever the person ticks, in the order the native Open window says it: `older`, a
 * file version picked in Versions that isn't the document's own; `mayNotEdit`, the person may open the document but not
 * check it out and nobody holds it (the helper's DocumentDetails.MayNotEdit: a hold says who has it on its own line, and
 * the helper opens it read-only when the time comes); `defaultApp`, a file the Mac's default app opens. Null when the
 * person chooses.
 */
export type ReadOnlyWhy = 'older' | 'mayNotEdit' | 'defaultApp' | null

/**
 * Why `document` opens read-only with the file version `pickedFileVersion` picked (null for none). Older is by file
 * version (spec section 4.2): a row whose file is the document's own is the current file, though its number is newer.
 */
export function readOnlyWhy(document: S['DocumentView'], pickedFileVersion: string | null, editable: readonly string[]): ReadOnlyWhy {
  if (pickedFileVersion !== null && pickedFileVersion !== document.fileVersion) return 'older'
  if (document.canOpen && !document.canEdit && document.hold === null) return 'mayNotEdit'
  if (opensReadOnly(document.name, editable)) return 'defaultApp'
  return null
}

/** The version the page sends for the row picked in Versions: its file version, or null for none, or the document's own */
export function versionToSend(document: S['DocumentView'], row: S['VersionView'] | null): string | null {
  return row === null || row.fileVersion === document.fileVersion ? null : row.fileVersion
}
