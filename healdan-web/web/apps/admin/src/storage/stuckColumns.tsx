// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { numberKey, textKey, textPart, type SortKey, type SortKeys } from '@healdan/shell'
import { formatCount, type TableColumn, type TableRow } from '@healdan/ui'
import { t } from '../strings'
import styles from './Storage.module.css'

type A = adminComponents['schemas']

/** A stuck file's row: the file, keyed by its document and which of its files it is, which one stuck file has alone */
export interface StuckTableRow extends TableRow {
  file: A['StuckFile']
}

export function stuckRowOf(file: A['StuckFile']): StuckTableRow {
  const id = `${file.docId}/${file.resource}`
  return { id, textValue: `${file.docId} ${file.fileName ?? t('admin.stuck.deleted')} ${file.resource}`, file }
}

/**
 * The stuck files' columns (spec 8.6): LogicalDOC's internal id of the document, its file name (or that the document was
 * deleted), which of its files it is, its tries and why its last try failed, each drawn as text on one line. Every one
 * sorts, in the browser, by `stuckSortKeys`.
 */
export function stuckColumns(): TableColumn<StuckTableRow>[] {
  const columns: TableColumn<StuckTableRow>[] = [
    { id: 'document', name: t('admin.stuck.column.document'), isRowHeader: true, align: 'end', width: 120, cell: ({ file }) => String(file.docId) },
    {
      id: 'fileName',
      name: t('admin.stuck.column.fileName'),
      width: '2fr',
      minWidth: 140,
      cell: ({ file }) => (file.fileName === null ? <span className={styles.cellMuted}>{t('admin.stuck.deleted')}</span> : file.fileName),
    },
    { id: 'resource', name: t('admin.stuck.column.resource'), width: 130, cell: ({ file }) => file.resource },
    { id: 'attempts', name: t('admin.stuck.column.attempts'), align: 'end', width: 80, cell: ({ file }) => formatCount(file.attempts) },
    { id: 'lastError', name: t('admin.stuck.column.lastError'), width: '3fr', minWidth: 160, cell: ({ file }) => file.lastError ?? '' },
  ]
  return columns.map((column) => ({ ...column, allowsSorting: true }))
}

/**
 * A resource's key, its runs of digits as numbers between the text around them, so a version's files sort as versions do:
 * `1.2`, `1.9`, `1.10`, then `1.10-thumb.png`. Split on digits, the parts alternate text and number, text first.
 */
export function resourceKey(resource: string): SortKey {
  return resource.split(/(\d+)/).map((part, i) => (i % 2 === 1 ? Number(part) : textPart(part)))
}

/** How each column sorts: a deleted document's file name, and a file with no error, last whichever the order */
export const stuckSortKeys: SortKeys<StuckTableRow> = {
  document: ({ file }) => numberKey(file.docId),
  fileName: ({ file }) => textKey(file.fileName),
  resource: ({ file }) => resourceKey(file.resource),
  attempts: ({ file }) => numberKey(file.attempts),
  lastError: ({ file }) => textKey(file.lastError),
}
