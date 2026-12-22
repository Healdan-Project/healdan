// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { t, type StringKey } from '@healdan/ui'

/** A built-in column of a folder's list, which the server's `BuiltInListColumn` names. A Class's properties are columns too, by ids of their own. */
export type FolderColumn = components['schemas']['BuiltInListColumn']

/**
 * Every built-in column, which every folder's list offers, in spec §4.7's order: the User app's folder list and the Admin app's list columns
 * by Class both choose among them.
 */
export const FOLDER_COLUMN_IDS: readonly FolderColumn[] = ['title', 'docNumber', 'version', 'author', 'edited', 'matter', 'client', 'location', 'filed', 'size', 'type', 'class', 'subclass', 'typist', 'from', 'to', 'sent']

/** The columns a folder's list shows when nothing else is chosen */
export const STANDARD_FOLDER_COLUMNS: readonly FolderColumn[] = ['title', 'docNumber', 'version', 'author', 'edited']

const NAMES: Record<FolderColumn, StringKey> = {
  title: 'list.title',
  docNumber: 'list.docNumber',
  version: 'list.version',
  author: 'list.author',
  edited: 'list.edited',
  matter: 'list.matter',
  client: 'list.client',
  location: 'list.location',
  filed: 'list.filed',
  size: 'list.size',
  type: 'list.type',
  class: 'list.class',
  subclass: 'list.subclass',
  typist: 'list.typist',
  from: 'list.from',
  to: 'list.to',
  sent: 'list.sent',
}

/** The folder list's built-in columns with the names its headings have; Matter's is the firm's own word, read when this is called */
export function folderColumnNames(): { id: string; name: string }[] {
  return FOLDER_COLUMN_IDS.map((id) => ({ id, name: t(NAMES[id]) }))
}
