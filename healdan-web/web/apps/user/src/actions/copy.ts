// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { ApiError, apiPath, type Api, type components } from '@healdan/api'
import { t, type StringKey } from '@healdan/ui'
import { refusalOf, type Place } from '../filing/dropTargets'
import { refusalText } from '../filing/refusal'
import type { Movable, OneItem, OrganisingItems } from './batch'
import type { MovingFolder } from './folders'

type S = components['schemas']

/** Copies the document into the folder, linked to it when asked (user app gaps spec 7.1) */
export function copyDocument(api: Api, docNumber: number, folderId: number, link: boolean): Promise<S['DocumentCopy']> {
  return api.send('POST', apiPath`/v1/documents/${docNumber}/copy`, { folderId, link } satisfies S['CopyRequest'])
}

/** Copies the folder, with what the person can use inside it, into the folder (spec 7.2) */
export function copyFolder(api: Api, id: number, folderId: number, link: boolean): Promise<S['FolderCopy']> {
  return api.send('POST', apiPath`/v1/folders/${id}/copy`, { folderId, link } satisfies S['CopyRequest'])
}

/** Whether a folder can be copied: a plain folder inside a matter, never a search folder (a matter's own folder has no item) */
function copyable(folder: Pick<MovingFolder, 'kind'>): boolean {
  return folder.kind === undefined || folder.kind === 'folder'
}

/** Whether a selection holds anything that can be copied: a document, or a folder that isn't a search folder */
export function anyCopyable(items: { documents: readonly unknown[]; folders: readonly Pick<MovingFolder, 'kind'>[] }): boolean {
  return items.documents.length > 0 || items.folders.some(copyable)
}

/** What a copy into a place will do: what it copies, and what it refuses before any call, with why */
export interface CopyPlan {
  documents: Movable[]
  folders: MovingFolder[]
  refused: (OneItem & { reason: StringKey })[]
}

/**
 * Works out a copy before any call is made, as planMove does a move, but for a copy: what's in the place already is copied
 * there too. A document goes only where documents can be filed, and needs Write there (`canFile`, M1). A folder isn't
 * copied into itself or its own tree, nor a search folder at all, nor into a Store or a search folder, nor by anyone but an
 * administrator into a matter's top level, nor into a folder the person can't add to (`canFile`, as a folder in a matter
 * gives Add with Write). The server checks all of it again.
 */
export function planCopy(items: OrganisingItems, place: Place, admin: boolean | undefined): CopyPlan {
  const plan: CopyPlan = { documents: [], folders: [], refused: [] }
  for (const folder of items.folders) {
    const reason = folderRule(folder, place, admin)
    if (reason) plan.refused.push({ folder, reason })
    else plan.folders.push(folder)
  }
  const documentRule = refusalOf(place)
  for (const document of items.documents) {
    if (documentRule) plan.refused.push({ document, reason: documentRule })
    else plan.documents.push(document)
  }
  return plan
}

function folderRule(folder: MovingFolder, place: Place, admin: boolean | undefined): StringKey | undefined {
  if (folder.id === place.id || place.path?.includes(folder.id) === true) return 'copy.intoItself'
  if (!copyable(folder)) return 'problems.not-copyable'
  if (place.kind === 'store' || place.kind === 'searchFolder') return 'filing.chooseFolder'
  if (place.kind === 'matter') return admin ? undefined : 'copy.adminsOnlyInto'
  if (place.canFile === false) return 'copy.noAdd'
  return undefined
}

/**
 * The words for each check a copy's `forbidden` or `admins-only` names in its `cause`: a document's copy's and a folder's
 * alike, so no Write on the folder it goes into reads the same from both (`DocumentCopies`, `FolderCopies`)
 */
const COPY_CAUSES: Partial<Record<NonNullable<S['Problem']['cause']>, StringKey>> = {
  'no-write': 'copy.noWrite',
  'no-download': 'copy.noDownload',
  protected: 'copy.protected',
  'no-add': 'copy.noAdd',
  'into-top-level': 'copy.adminsOnlyInto',
}

/**
 * Why a document or a folder wasn't copied, from the catalogue: a `forbidden` or an `admins-only` by its `cause`, a folder
 * too large to copy at once in the copy's words (the shared `too-large` is a file's), a `409 refused` by its own sentence,
 * which is the rule's (a listener's veto, a folder gone while it was copied), as the app's other dialogs say one, and the
 * rest as any refusal is said (an `already-filed` names the copy the matter holds, `not-copyable` and `name-taken` their
 * catalogue's words; a `refused` without a sentence the catalogue's).
 */
export function copyRefusal(error: unknown, meId: number | undefined): string {
  if (error instanceof ApiError) {
    const cause = (error.body as Partial<S['Problem']> | null)?.cause
    const copyCause = cause !== undefined && cause !== null && Object.hasOwn(COPY_CAUSES, cause) ? COPY_CAUSES[cause] : undefined
    if ((error.code === 'forbidden' || error.code === 'admins-only') && copyCause !== undefined) return t(copyCause)
    if (error.code === 'too-large') return t('copy.tooLarge')
    if (error.status === 409 && error.code === 'refused' && error.detail) return error.detail
  }
  return refusalText(error, meId)
}
