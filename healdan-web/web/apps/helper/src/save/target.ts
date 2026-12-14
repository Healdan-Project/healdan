// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { t } from '../strings'
import { folderIdOf, type Selected, type Shown } from '../browse/useBrowse'

type S = components['schemas']

/**
 * The folder a new document goes in: the folder selected in the list, else the folder shown, else none. A matter's own
 * folder shown is none, as its top level takes no documents (the native window's Browser.TargetFolder).
 */
export function targetOf(shown: Shown, selected: Selected | null, folder: S['FolderView'] | undefined): S['FolderView'] | null {
  if (selected?.kind === 'folder') return selected.folder
  return shown.kind === 'folder' && folder !== undefined && folder.id === folderIdOf(shown) ? folder : null
}

/** Whether a document can be filed in the folder: an ordinary folder the person may add to, not a matter's own or a search folder */
export const takesDocuments = (folder: S['FolderView'] | null): folder is S['FolderView'] => folder !== null && folder.kind === 'folder' && folder.canFile

export interface SaveState {
  target: S['FolderView'] | null
  /** The target's form: `loading` or `failed` until its fields are known, `ready` once they are */
  form: 'loading' | 'failed' | 'ready'
  /** The office app the helper names, which the line for no formats names */
  app: string
  /** The name it would be filed under (finalName) */
  name: string
  formats: readonly string[]
  /** The format chosen, whose extension counts in the name's length */
  format: string | null
  /** The required fields with no value, in the form's order */
  missing: readonly { label: string }[]
  signedOut: boolean
}

/**
 * Why Save is off, the first reason that applies, or null when it's on: Save is on only once the target can take
 * documents, its form is there, the document has a name the helper takes, and every required field has a value (the
 * helper's Save page spec, section 6.2)
 */
export function whySaveIsOff({ target, form, app, name, formats, format, missing, signedOut }: SaveState): string | null {
  if (signedOut) return t('helper.save.signedOut')
  if (formats.length === 0) return noFormatsLine(app)
  if (!takesDocuments(target)) return t('helper.save.chooseFolder')
  if (form === 'loading') return t('helper.save.formLoading')
  if (form === 'failed') return t('helper.save.formFailed')
  const problem = nameProblem(name, format, formats)
  if (problem) return problem
  if (missing.length > 0) return t('helper.save.missing', { label: missing[0]!.label })
  return null
}

/**
 * The line for a request with no formats: the native window's, which names LibreOffice, with the app the helper names
 * instead (an add-in's Word or Excel), or a line that names no app when the helper names none
 */
export function noFormatsLine(app: string): string {
  return app.trim() === '' ? t('helper.save.noFormatsAnyApp') : t('helper.save.noFormats', { app: app.trim() })
}

/** The API's limit for a name, with its extension (the helper's DocumentNames.MaxLength) */
export const NAME_MOST = 255

/** What a name can't hold: / or \, or a control character (.NET's char.IsControl: U+0000 to U+001F, U+007F to U+009F) */
const NOT_IN_A_NAME = /[/\\\u0000-\u001f\u007f-\u009f]/

/**
 * Why the helper won't file `name` (the final name, finalName's) in `format`, in the native Save window's words, or null
 * when it will. It is the helper's own rule, which it holds too and checks again on every save the page sends
 * (DocumentNames.Problem, and SavePageBridge's refusal of an offered extension alone): the helper doesn't act on a save
 * that breaks it, so a change to the rule is a change on both sides. An empty name, and an offered extension alone,
 * which the native window would let through, are the page's own "Give the document a name."
 */
export function nameProblem(name: string, format: string | null, formats: readonly string[]): string | null {
  if (name.trim() === '') return t('helper.save.noName')
  if (NOT_IN_A_NAME.test(name)) return t('helper.save.nameCharacters')
  const length = name.trim().length + (format ? format.replace(/^\.+/, '').length + 1 : 0)
  if (length > NAME_MOST) return t('helper.save.nameTooLong', { n: NAME_MOST })
  if (name.startsWith('.') && formats.some((one) => one.toLowerCase() === name.slice(1).toLowerCase())) return t('helper.save.noName')
  return null
}

/**
 * The name to file under, from what was typed, exactly as the helper's SaveNewRequest.FinalName makes it: trimmed, and
 * without the first offered format's extension it ends with (the formats in the helper's order), which the format chosen
 * adds ("Lease.docx" saved as .odt is "Lease.odt"); an extension alone is left, for nameProblem to refuse.
 */
export function finalName(typed: string, formats: readonly string[]): string {
  const name = typed.trim()
  const lower = name.toLowerCase()
  const offered = formats.find((format) => name.length > format.length + 1 && lower.endsWith(`.${format.toLowerCase()}`))
  return (offered ? name.slice(0, -(offered.length + 1)) : name).trim()
}

/** Save as New Document's starting name: the original's, as Healdan has it, without its extension */
export function startingName(original: string): string {
  const dot = original.lastIndexOf('.')
  return (dot > 0 ? original.slice(0, dot) : original).trim()
}
