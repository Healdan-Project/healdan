// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { t } from '../strings'
import { folderIdOf, type Shown } from './useBrowse'

type S = components['schemas']

/**
 * The folder a new document goes in: the folder selected in the list, else the folder shown, else none. A matter's own
 * folder shown is none, as its top level takes no documents (the native window's Browser.TargetFolder).
 */
export function targetOf(shown: Shown, selected: S['FolderView'] | null, folder: S['FolderView'] | undefined): S['FolderView'] | null {
  if (selected) return selected
  return shown.kind === 'folder' && folder !== undefined && folder.id === folderIdOf(shown) ? folder : null
}

/** Whether a document can be filed in the folder: an ordinary folder the person may add to, not a matter's own or a search folder */
export const takesDocuments = (folder: S['FolderView'] | null): folder is S['FolderView'] => folder !== null && folder.kind === 'folder' && folder.canFile

export interface SaveState {
  target: S['FolderView'] | null
  /** The target's form: `loading` or `failed` until its fields are known, `ready` once they are */
  form: 'loading' | 'failed' | 'ready'
  /** The name it would be filed under (finalName) */
  name: string
  formats: readonly string[]
  /** The required fields with no value, in the form's order */
  missing: readonly { label: string }[]
  signedOut: boolean
}

/**
 * Why Save is off, the first reason that applies, or null when it's on: Save is on only once the target can take
 * documents, its form is there, the document has a name, and every required field has a value (the helper's Save page
 * spec, section 6.2)
 */
export function whySaveIsOff({ target, form, name, formats, missing, signedOut }: SaveState): string | null {
  if (signedOut) return t('helper.save.signedOut')
  if (formats.length === 0) return t('helper.save.noFormats')
  if (!takesDocuments(target)) return t('helper.save.chooseFolder')
  if (form === 'loading') return t('helper.save.formLoading')
  if (form === 'failed') return t('helper.save.formFailed')
  if (name.trim() === '') return t('helper.save.noName')
  if (missing.length > 0) return t('helper.save.missing', { label: missing[0]!.label })
  return null
}

/**
 * The name to file under, from what was typed: trimmed, and without an extension of the formats offered, which the format
 * chosen adds ("Lease.docx" saved as .odt is "Lease.odt"). An offered extension alone is no name.
 */
export function finalName(typed: string, formats: string[]): string {
  const name = typed.trim()
  const lower = name.toLowerCase()
  const offered = formats.find((format) => lower.endsWith(`.${format.toLowerCase()}`))
  return (offered ? name.slice(0, -(offered.length + 1)) : name).trim()
}

/** Save as New Document's starting name: the original's, as Healdan has it, without its extension */
export function startingName(original: string): string {
  const dot = original.lastIndexOf('.')
  return (dot > 0 ? original.slice(0, dot) : original).trim()
}
