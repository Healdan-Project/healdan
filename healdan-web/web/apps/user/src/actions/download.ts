// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { ApiError, apiPath, type Api, type components } from '@healdan/api'
import { plural, t, toast } from '@healdan/ui'
import { messageFor } from '../frame/errors'
import type { MovingFolder } from './folders'
import { launchDownload } from './launch'

type S = components['schemas']

/**
 * Downloads a document's file, or one version's: a navigation to `/content` that the web session carries, which the server
 * records and names. `onSignedOut` hears of a session that has ended, which no request of the API client's would see.
 */
export function download(api: Api, document: S['DocumentView'], version?: string, onSignedOut?: () => void): void {
  launchDownload(api.url(apiPath`/v1/documents/${document.docNumber}/content`, version ? { version } : undefined), onSignedOut)
}

/** The most documents and folders one ZIP names together, as its address carries them all (the server's limit too) */
export const ZIP_MOST = 200

/** What a ZIP is of: the selected documents, at the archive's top, and folders, each under its own name with its tree */
export interface ZipItems {
  /** `canOpen` is the Download permission; a document without it is left out, and counted, by the server */
  documents: readonly { docNumber: number; canOpen?: boolean }[]
  /** A folder needs Export (`canExport`), which a drag's folder doesn't carry, and a search folder is left out */
  folders: readonly Pick<MovingFolder, 'id' | 'name' | 'kind' | 'canExport'>[]
}

/**
 * What Download as ZIP is called and whether it's greyed out, from what the app knows (user app gaps spec 8.4): over 200
 * items it says to select fewer or their folder; a folder without the Export permission greys it out and is named in its
 * name, which is its tooltip; and with nothing that could go in (only search folders, which the server leaves out, or
 * documents the person can't download) it's greyed out. The server checks all of it again.
 */
export function zipRule({ documents, folders }: ZipItems): { label: string; isDisabled: boolean } {
  if (documents.length + folders.length > ZIP_MOST) return { label: t('zip.tooMany'), isDisabled: true }
  const plain = folders.filter((folder) => folder.kind !== 'searchFolder')
  const closed = plain.find((folder) => folder.canExport !== true)
  if (closed) return { label: t('zip.needExport', { folder: closed.name }), isDisabled: true }
  const anything = plain.length > 0 || documents.some((document) => document.canOpen !== false)
  return { label: t('zip.download'), isDisabled: !anything }
}

/** The query both routes take: each doc # as `doc` and each folder as `folder`, repeated */
function zipQuery({ documents, folders }: ZipItems): Record<string, string[] | undefined> {
  return {
    doc: documents.length > 0 ? documents.map((one) => String(one.docNumber)) : undefined,
    folder: folders.length > 0 ? folders.map((one) => String(one.id)) : undefined,
  }
}

/**
 * Why a ZIP was refused: the ZIP's own refusals in the server's words, which say the limit or name the folder (a selection
 * over 200, a folder without Export, too much for one archive, nothing to download); any other as the catalogue says it
 */
export function zipRefusal(error: unknown): string {
  if (error instanceof ApiError && [400, 403, 413].includes(error.status) && error.detail) return error.detail
  return messageFor(error)
}

/**
 * Downloads documents and folders as one ZIP (user app gaps spec 8): asks the server what it would hold first, so a refusal
 * is said as one and nothing starts, then starts it as a download is started, through the hidden frame, the same query in
 * its address, and says what it took and how many were left out. A refusal the frame shows (storage that can't be reached)
 * is said as the plan's would be. `onSignedOut` hears of a session that has ended, which no request of the API client's
 * would see.
 */
export async function downloadZip(api: Api, items: ZipItems, onSignedOut?: () => void): Promise<void> {
  const query = zipQuery(items)
  let plan: S['ZipPlan']
  try {
    plan = await api.get<S['ZipPlan']>('/v1/zip/plan', query)
  } catch (error) {
    // A 401 is the app's signed-out page, which says so itself
    if (!(error instanceof ApiError && error.status === 401)) toast(zipRefusal(error))
    return
  }
  launchDownload(api.url('/v1/zip', query), onSignedOut, (refusal) => toast(zipRefusal(refusal)))
  const done = plural('zip.done', plan.documents, { name: plan.name })
  toast(plan.leftOut > 0 ? `${done}. ${plural('zip.leftOut', plan.leftOut)}` : done)
}
