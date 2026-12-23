// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createColumnLayouts, STANDARD_FOLDER_COLUMNS } from '@healdan/shell'
import { userPreferences } from '../preferences'

// The User app's kinds of list and the columns each starts with (spec 4.8). Their layouts are kept in this browser as
// `healdan.columns.<kind>`, by the rules every app shares (@healdan/shell's createColumnLayouts).

export type DocumentListKind = 'folder' | 'documents' | 'all' | 'emails' | 'recentDocuments' | 'recentEmails' | 'checkedOut' | 'beside'
export type ListKind =
  | DocumentListKind
  | 'folders'
  | 'matters'
  | 'clients'
  | 'recentFolders'
  | 'recentClients'
  | 'clientMatters'
  | 'trashMine'
  | 'trashEveryone'
  | 'trashRemoved'

/** The columns each kind of document list starts with. Mutable only so that a test can stand in for a later release. */
export const DEFAULT_SHOWN: Record<DocumentListKind, string[]> = {
  folder: [...STANDARD_FOLDER_COLUMNS],
  documents: ['title', 'docNumber', 'version', 'matter', 'author', 'edited'],
  all: ['title', 'docNumber', 'version', 'matter', 'author', 'edited'],
  emails: ['title', 'docNumber', 'matter', 'from', 'sent'],
  recentDocuments: ['title', 'docNumber', 'version', 'matter', 'author', 'edited', 'lastUsed'],
  recentEmails: ['title', 'docNumber', 'matter', 'from', 'sent', 'lastUsed'],
  checkedOut: ['title', 'docNumber', 'version', 'matter', 'computer', 'checkedOut', 'edited'],
  beside: ['title', 'docNumber', 'edited'],
}

export const { readLayout, keepLayout, forgetLayout, shownIds, useColumnLayout, useListWidths } = createColumnLayouts<ListKind, DocumentListKind>({
  preferences: userPreferences,
  defaults: DEFAULT_SHOWN,
  migrate(kind, widths) {
    // The Matters and Clients scopes' first column was `title` until it took its sort's name, `matter`: a width kept for it
    // then is its width now, and the old entry goes at the next change
    if ((kind === 'matters' || kind === 'clients') && widths.title !== undefined) {
      widths.matter ??= widths.title
      delete widths.title
    }
  },
})
