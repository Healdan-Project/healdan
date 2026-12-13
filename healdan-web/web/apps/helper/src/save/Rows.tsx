// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef, useState, type KeyboardEvent, type RefObject } from 'react'
import type { components } from '@healdan/api'
import { ErrorPanel } from '@healdan/shell'
import { clientIcon, fileIcon, folderIcon, formatDate, formatVersion, Icon, matterIcon, PlainTable, TableBox } from '@healdan/ui'
import { t } from '../strings'
import type { Browse, Shown } from './useBrowse'
import styles from './save.module.css'

type S = components['schemas']

/** A row of the list: a folder, which can be selected, or a matter or a client to open, or a document, greyed */
export type Row =
  | { key: string; kind: 'folder'; folder: S['FolderView'] }
  | { key: string; kind: 'matter'; matter: S['MatterView'] }
  | { key: string; kind: 'client'; client: S['RecentClient'] }
  | { key: string; kind: 'document'; document: S['DocumentView'] }

export function rowOf(item: S['FolderView'] | S['DocumentView'] | S['MatterView']): Row {
  if (item.type === 'folder') return { key: `f${item.id}`, kind: 'folder', folder: item }
  if (item.type === 'matter') return { key: `m${item.id}`, kind: 'matter', matter: item }
  return { key: `d${item.docNumber}`, kind: 'document', document: item }
}

/** Where a row opens to; a document opens nowhere */
function placeOf(row: Row): Shown | null {
  if (row.kind === 'folder') {
    const folder = row.folder
    return folder.kind === 'matter' ? { kind: 'matter', id: folder.id, name: folder.matter?.display ?? folder.name } : { kind: 'folder', id: folder.id, name: folder.name }
  }
  if (row.kind === 'matter') return { kind: 'matter', id: row.matter.folderId, name: row.matter.display }
  // A client has no list of its own: opening one searches its matters, as the User app's Recent Clients does
  if (row.kind === 'client') return { kind: 'search', scope: 'clients', words: String(row.client.number) }
  return null
}

function Title({ row }: { row: Row }) {
  if (row.kind === 'folder') return <><Icon {...folderIcon(row.folder.kind)} />{row.folder.name}</>
  if (row.kind === 'matter') return <><Icon {...matterIcon} />{row.matter.display} <span className={styles.saveMuted}>{row.matter.client.name}</span></>
  if (row.kind === 'client') return <><Icon {...clientIcon} />{row.client.name} <span className={styles.saveMuted}>{row.client.number}</span></>
  return <><Icon {...fileIcon(row.document.name)} />{row.document.name}</>
}

interface Answer {
  isPending: boolean
  isError: boolean
  error: unknown
  refetch: () => unknown
}

/** What moves the keyboard's focus with the person when the list's keys take them elsewhere */
export interface RowsFocus {
  /** The list's keys moved to this place: the focus goes into its list once it's drawn */
  wanted: boolean
  /** Moves, and asks for the focus to follow */
  follow: (move: () => void) => void
  /** The focus has gone where it was wanted */
  taken: () => void
  /** Holds the focus while the place loads, or when it has no list to take it: the place's heading */
  stand: RefObject<HTMLElement | null>
}

interface RowsProps {
  label: string
  rows: Row[]
  answer: Answer
  empty: string
  browse: Browse
  focus: RowsFocus
}

/**
 * The move a key asks for in the list, as file browsers have them: Back (Alt+Left, or Cmd+[ on a Mac), Forward
 * (Alt+Right, Cmd+]) and Up (Alt+Up, Cmd+Up). Undefined for any other key; null when there's nowhere to go that way.
 */
function moveOf(event: KeyboardEvent, browse: Browse): (() => void) | null | undefined {
  const alt = event.altKey && !event.metaKey && !event.ctrlKey
  const cmd = event.metaKey && !event.altKey && !event.ctrlKey
  if ((alt && event.key === 'ArrowLeft') || (cmd && event.key === '[')) return browse.canBack ? browse.back : null
  if ((alt && event.key === 'ArrowRight') || (cmd && event.key === ']')) return browse.canForward ? browse.forward : null
  if ((alt || cmd) && event.key === 'ArrowUp') return browse.canUp ? browse.up : null
  return undefined
}

/**
 * The list, a grid of rows: one Tab stop, the arrow keys move between rows, a click or Space selects a folder, and a
 * double-click or Enter opens a folder, matter or client. A document is there to see what the place holds, greyed, and
 * does neither (the helper's Save page spec, section 6.2). When Enter or a move's key takes the person to another place,
 * the focus follows: the heading holds it while the place loads, then the new list's Tab stop takes it.
 */
export function Rows({ label, rows, answer, empty, browse, focus }: RowsProps) {
  const [focused, setFocused] = useState<string>()
  const table = useRef<HTMLTableElement>(null)
  useEffect(() => {
    if (!focus.wanted) return
    const stop = table.current?.querySelector<HTMLElement>('tbody tr[tabindex="0"]')
    ;(stop ?? focus.stand.current)?.focus()
    if (!answer.isPending) focus.taken()
  })
  if (answer.isError) return <ErrorPanel error={answer.error} onRetry={() => void answer.refetch()} />
  if (answer.isPending) return <p className={styles.saveNote}>{t('common.loading')}</p>
  if (rows.length === 0) return <p className={styles.saveNote}>{empty}</p>
  const selectedKey = browse.selected && `f${browse.selected.id}`
  const stop = [focused, selectedKey].find((key) => rows.some((row) => row.key === key)) ?? rows[0]!.key

  const select = (row: Row) => {
    if (row.kind === 'folder') browse.select(row.folder)
  }
  const open = (row: Row) => {
    const place = placeOf(row)
    if (place) browse.open(place)
  }
  function onKeyDown(event: KeyboardEvent<HTMLTableRowElement>, row: Row) {
    const move = moveOf(event, browse)
    if (move !== undefined) {
      // Taken even when there's nowhere to go, as a browser's Alt+Left would leave the page
      event.preventDefault()
      if (move) focus.follow(move)
      return
    }
    const element = event.currentTarget
    const next = event.key === 'ArrowDown' ? element.nextElementSibling : event.key === 'ArrowUp' ? element.previousElementSibling : undefined
    if (next !== undefined) {
      if (next instanceof HTMLElement) next.focus()
    } else if (event.key === 'Enter') {
      if (placeOf(row)) focus.follow(() => open(row))
    }
    else if (event.key === ' ') select(row)
    else return
    event.preventDefault()
  }

  return (
    <TableBox className={styles.saveTable}>
      <PlainTable ref={table} role="grid" aria-label={label} wrap="never">
        <thead>
          <tr>
            <th scope="col">{t('helper.contents.title')}</th>
            <th scope="col" className={styles.saveNumber}>{t('helper.contents.docNumber')}</th>
            <th scope="col" className={styles.saveNumber}>{t('helper.contents.version')}</th>
            <th scope="col">{t('helper.contents.edited')}</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => {
            const document = row.kind === 'document' ? row.document : null
            return (
              <tr
                key={row.key}
                tabIndex={row.key === stop ? 0 : -1}
                className={document ? styles.saveDocumentRow : styles.saveRow}
                aria-selected={row.kind === 'folder' ? row.key === selectedKey : undefined}
                aria-disabled={document ? true : undefined}
                onFocus={() => setFocused(row.key)}
                onClick={() => select(row)}
                onDoubleClick={() => open(row)}
                onKeyDown={(event) => onKeyDown(event, row)}
              >
                <td>
                  <span className={styles.saveTitle}>
                    <Title row={row} />
                  </span>
                </td>
                <td className={styles.saveNumber}>{document && document.docNumber}</td>
                <td className={styles.saveNumber}>{document && formatVersion(document.fileVersion)}</td>
                <td className={styles.saveMuted}>{document && formatDate(document.lastModified)}</td>
              </tr>
            )
          })}
        </tbody>
      </PlainTable>
    </TableBox>
  )
}
