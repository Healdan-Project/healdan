// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import type { components } from '@healdan/api'
import { useFolder, type NavPlace } from '@healdan/shell'

type S = components['schemas']

/** The search box's scopes, the native Save window's (the helper's SearchScope), in its order */
export const SCOPES = ['folders', 'documents', 'matters', 'clients'] as const
export type SearchScope = (typeof SCOPES)[number]

/** A scope's name, as the search box offers it */
export const SCOPE_NAMES = {
  folders: 'helper.scope.folders',
  documents: 'helper.scope.documents',
  matters: 'helper.scope.matters',
  clients: 'helper.scope.clients',
} as const satisfies Record<SearchScope, `helper.scope.${SearchScope}`>

/** Only folders and documents can be searched within a place (the helper's SearchScopes.TakesWithin) */
export const takesWithin = (scope: SearchScope) => scope === 'folders' || scope === 'documents'

/**
 * What the middle shows: a place of the left pane's (Checked Out to Me and Recent Documents only on the Open page, whose
 * pane draws documents), a client, whose matters it lists, what was searched, within a folder when `within` is given, or
 * the document a doc # names (`ref`, as docReferenceOf gives it), which only the Open page's search box goes to
 */
export type Shown =
  | NavPlace
  | { kind: 'client'; number: number; name: string }
  | { kind: 'search'; scope: SearchScope; words: string; within?: number }
  | { kind: 'jump'; ref: string }

/** What is shown, when it's a place of the left pane's, for the pane to mark: a client, a search and a doc # aren't */
export const navPlaceOf = (shown: Shown): NavPlace | undefined => (shown.kind === 'client' || shown.kind === 'search' || shown.kind === 'jump' ? undefined : shown)

/**
 * What is selected in the list: a folder, or a document where documents can be chosen (the Open page's), with the
 * version a doc # named when the search box went to it (`#10377 v2`), which the Open page picks in Versions at first
 */
export type Selected = { kind: 'folder'; folder: S['FolderView'] } | { kind: 'document'; document: S['DocumentView']; version?: string }

/** The folder `/v1/folders/{id}` opens for what is shown: a matter's own, or a folder; none for a list */
export const folderIdOf = (shown: Shown): number | undefined => (shown.kind === 'matter' || shown.kind === 'folder' ? shown.id : undefined)

/** The place above a folder: its parent folder, or the matter for a matter's first folder; none above a matter */
function parentOf(folder: S['FolderView'] | undefined): Shown | null {
  const step = folder?.path[folder.path.length - 2]
  if (!folder || !step || step.kind === 'store') return null
  if (step.kind === 'matter') return { kind: 'matter', id: step.id, name: folder.matter?.display ?? step.name }
  return { kind: 'folder', id: step.id, name: step.name }
}

/** Whether two places shown are the same place */
export const sameShown = (a: Shown, b: Shown) => JSON.stringify(a) === JSON.stringify(b)

/** A place to go, apart from the document it names to select there (a favourite document's folder, from the pane) */
function placeAndChoice(place: Shown): { place: Shown; select: number | undefined } {
  if ((place.kind !== 'folder' && place.kind !== 'matter') || place.select === undefined) return { place, select: undefined }
  const { select, ...bare } = place
  return { place: bare, select }
}

/**
 * Where the Save or Open page is, with Back, Forward and Up: a history kept in memory, as the native window's Browser
 * keeps its, and what is selected in the list, which going anywhere forgets, unless the place names a document to select
 * (`toSelect`, by its doc #), which the list selects once it has it (`Rows`). `folder` is the shown folder's view, once
 * known.
 */
export function useBrowse(start: Shown) {
  const [history, setHistory] = useState({ at: 0, places: [start] })
  const [selected, setSelected] = useState<Selected | null>(null)
  const [toSelect, setToSelect] = useState<number | null>(null)
  const shown = history.places[history.at]!
  const id = folderIdOf(shown)
  const answer = useFolder(id).data
  const folder = answer && answer.id === id ? answer : undefined
  const parent = parentOf(folder)

  function move(at: number) {
    if (at < 0 || at >= history.places.length) return
    setHistory({ ...history, at })
    setSelected(null)
    setToSelect(null)
  }

  // The history keeps the place alone. A document it names is selected there once the list has it; the place shown
  // already keeps what is selected until then, so the details don't empty in between.
  function open(to: Shown) {
    const { place, select } = placeAndChoice(to)
    setToSelect(select ?? null)
    if (sameShown(place, shown)) {
      if (select === undefined) setSelected(null)
      return
    }
    setSelected(null)
    setHistory({ at: history.at + 1, places: [...history.places.slice(0, history.at + 1), place] })
  }

  return {
    shown,
    folder,
    selected,
    toSelect,
    open,
    select: setSelected,
    /** The list has selected the document the place named, or hasn't it */
    selectedAsAsked: () => setToSelect(null),
    back: () => move(history.at - 1),
    forward: () => move(history.at + 1),
    up: () => {
      if (parent) open(parent)
    },
    canBack: history.at > 0,
    canForward: history.at < history.places.length - 1,
    canUp: parent !== null,
  }
}

export type Browse = ReturnType<typeof useBrowse>
