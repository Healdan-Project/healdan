// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useLayoutEffect, useRef, useState, type KeyboardEvent, type ReactNode, type RefObject } from 'react'
import type { components } from '@healdan/api'
import { ErrorPanel, useMe } from '@healdan/shell'
import { clientIcon, fileIcon, folderIcon, formatDate, formatVersion, Icon, matterIcon, PlainTable, TableBox } from '@healdan/ui'
import { pressesEnter } from '../enter'
import { t } from '../strings'
import { holderLine } from './holds'
import type { Browse, Selected, Shown } from './useBrowse'
import styles from './browse.module.css'

type S = components['schemas']

/** A row of the list: a folder, which can be selected, or a matter or a client to open, or a document */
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
  if (row.kind === 'client') return { kind: 'client', number: row.client.number, name: row.client.name }
  return null
}

/** The list's columns, in the order a page gives them: the Save page's four, or the Open page's five with Matter */
export type Column = 'title' | 'docNumber' | 'version' | 'matter' | 'edited'

/**
 * A column's heading, whether it holds a number, set at the end, and its class, which a list that fits its width sizes
 * it by (browse.module.css)
 */
const COLUMNS = {
  // Title has none: it takes what the others leave
  title: { heading: 'helper.contents.title', number: false, className: undefined },
  docNumber: { heading: 'helper.contents.docNumber', number: true, className: styles.browseColDocNumber },
  version: { heading: 'helper.contents.version', number: true, className: styles.browseColVersion },
  matter: { heading: 'helper.contents.matter', number: false, className: styles.browseColMatter },
  edited: { heading: 'helper.contents.edited', number: false, className: styles.browseColEdited },
} as const satisfies Record<Column, { heading: `helper.contents.${string}`; number: boolean; className: string | undefined }>

/** A column's classes: its own, and the number's, or Edited's muted words */
function classesOf(column: Column, cell: 'th' | 'td'): string | undefined {
  const own = COLUMNS[column]
  const extra = own.number ? styles.browseNumber : cell === 'td' && column === 'edited' ? styles.browseMuted : undefined
  return [own.className, extra].filter(Boolean).join(' ') || undefined
}

/** The key of the row that shows what is selected */
const keyOf = (selected: Selected | null) => selected && (selected.kind === 'folder' ? `f${selected.folder.id}` : `d${selected.document.docNumber}`)

/** A row's words after its icon, which a list that fits its width cuts short, saying them in full as their tooltip */
function Name({ text, children }: { text: string; children?: ReactNode }) {
  return (
    <span className={styles.browseName} title={text}>
      {children ?? text}
    </span>
  )
}

/** `withClient` false leaves a matter's client out, where the place's own heading says it */
function Title({ row, withClient }: { row: Row; withClient: boolean }) {
  if (row.kind === 'folder') return <><Icon {...folderIcon(row.folder.kind)} /><Name text={row.folder.name} /></>
  if (row.kind === 'matter') {
    const { display, client } = row.matter
    if (!withClient) return <><Icon {...matterIcon} /><Name text={display} /></>
    return <><Icon {...matterIcon} /><Name text={`${display} ${client.name}`}>{display} <span className={styles.browseMuted}>{client.name}</span></Name></>
  }
  if (row.kind === 'client') {
    const { name, number } = row.client
    return <><Icon {...clientIcon} /><Name text={`${name} ${number}`}>{name} <span className={styles.browseMuted}>{number}</span></Name></>
  }
  return <><Icon {...fileIcon(row.document.name)} /><Name text={row.document.name} /></>
}

interface Answer {
  isPending: boolean
  /** A fetch under way, a cached list's refetch too */
  isFetching: boolean
  isError: boolean
  error: unknown
  refetch: () => unknown
}

/** The focus that follows Enter on a row into the place it opens */
export interface RowsFocus {
  /** Enter on a row opened the place shown, and its list hasn't taken the focus yet */
  wanted: boolean
  /** Opens the place, asking for the focus to follow into its list */
  follow: (place: Shown) => void
  /** The focus went where it was wanted, or the person took it elsewhere: it no longer follows */
  taken: () => void
  /** Holds the focus while the place loads, or when it has no list to take it: the place's heading */
  stand: RefObject<HTMLElement | null>
}

/** What a page's list is: whether its documents can be selected, what opening one does, and its columns */
export interface ListKind {
  /**
   * `greyed`, the Save page's: a document is there to see what the place holds, and can't be selected; `selectable`, the
   * Open page's
   */
  documents: 'greyed' | 'selectable'
  /** What a double-click or Enter on a selectable document does: the Open page answers `open` with it */
  onOpenDocument?: (document: S['DocumentView']) => void
  columns: readonly Column[]
  /**
   * The columns fit the list's width, the Open page's, whose middle is narrow: Title takes what the others leave, each
   * cuts its words short, and in a narrower window Edited goes, then Matter (browse.module.css). The Save page's are as
   * wide as their words.
   */
  fitted?: boolean
}

interface RowsProps extends ListKind {
  label: string
  rows: Row[]
  answer: Answer
  empty: string
  browse: Browse
  focus: RowsFocus
}

/**
 * The list, a grid of rows: one Tab stop, the arrow keys move between rows (and, where documents are selectable, select
 * the row they move to, as the native Open window's list does), a click or Space selects a folder (or a
 * document, where documents are selectable), and a double-click or Enter opens a folder, matter or client, or a
 * selectable document (`onOpenDocument`; one press of Enter, as `pressesEnter` says). A greyed document does neither
 * (the helper's Save page spec, section 6.2). A held document says who holds it, under its title.
 * When Enter opens a place, the focus follows: the heading holds it while the place loads, then the new list's Tab stop
 * takes it.
 */
export function Rows({ label, rows, answer, empty, browse, focus, documents, onOpenDocument, columns, fitted = false }: RowsProps) {
  const me = useMe().data?.id
  const [focused, setFocused] = useState<string>()
  const table = useRef<HTMLTableElement>(null)
  // The document the place named to select (a favourite document's), once the list has come: selected, and its row brought
  // into view after the draw that marks it. The focus stays where the person chose the place. Before the browser draws,
  // so a place shown already never shows its old selection's details in between. A list that hasn't it (a cached one,
  // from before the document came or moved) waits for a refetch under way, and then selects nothing, so Open never acts
  // on the document selected before.
  const reveal = useRef<string | null>(null)
  const asked = browse.toSelect
  useLayoutEffect(() => {
    if (asked === null || answer.isPending) return
    const row = rows.find((one) => one.kind === 'document' && one.document.docNumber === asked)
    if (row?.kind === 'document' && documents === 'selectable') {
      browse.select({ kind: 'document', document: row.document })
      reveal.current = row.key
    } else if (documents === 'selectable') {
      if (answer.isFetching) return
      browse.select(null)
    }
    browse.selectedAsAsked()
  })
  useEffect(() => {
    if (reveal.current === null || keyOf(browse.selected) !== reveal.current) return
    reveal.current = null
    table.current?.querySelector<HTMLElement>('tbody tr[aria-selected="true"]')?.scrollIntoView?.({ block: 'nearest' })
  })
  useEffect(() => {
    if (!focus.wanted) return
    // Only while the focus is still the list's: nowhere (the row it left is gone), on the heading that holds it, or in the
    // list itself. Once the person has put it anywhere else (Name, New Folder, the star, a crumb, the top bar, the pane),
    // it stays there and no longer follows.
    const now = document.activeElement
    const stand = focus.stand.current
    if (!(now === null || now === document.body || now === stand || table.current?.contains(now))) return focus.taken()
    const stop = table.current?.querySelector<HTMLElement>('tbody tr[tabindex="0"]')
    ;(stop ?? stand)?.focus()
    if (!answer.isPending) focus.taken()
  })
  if (answer.isError) return <ErrorPanel error={answer.error} onRetry={() => void answer.refetch()} />
  if (answer.isPending) return <p className={styles.browseNote}>{t('common.loading')}</p>
  if (rows.length === 0) return <p className={styles.browseNote}>{empty}</p>
  const selectedKey = keyOf(browse.selected)
  const stop = [focused, selectedKey].find((key) => rows.some((row) => row.key === key)) ?? rows[0]!.key

  const select = (row: Row) => {
    if (row.kind === 'folder') browse.select({ kind: 'folder', folder: row.folder })
    else if (row.kind === 'document' && documents === 'selectable') browse.select({ kind: 'document', document: row.document })
  }
  const open = (row: Row) => {
    const place = placeOf(row)
    if (place) browse.open(place)
    else if (row.kind === 'document' && documents === 'selectable') onOpenDocument?.(row.document)
  }
  function onKeyDown(event: KeyboardEvent<HTMLTableRowElement>, row: Row) {
    const element = event.currentTarget
    const next = event.key === 'ArrowDown' ? element.nextElementSibling : event.key === 'ArrowUp' ? element.previousElementSibling : undefined
    if (next !== undefined) {
      if (!(next instanceof HTMLTableRowElement)) return event.preventDefault()
      next.focus()
      // The Open page's list chooses the row the arrows move to, as the native list does, so Enter and Open act on the
      // document the details show; the Save page's keeps its selection, the folder it saves into
      const moved = rows[next.sectionRowIndex]
      if (documents === 'selectable' && moved) select(moved)
    } else if (event.key === 'Enter') {
      // One press of Enter, as pressesEnter says: one held down goes one place down, not a place a key repeat
      if (!pressesEnter(event)) return event.preventDefault()
      const place = placeOf(row)
      if (place) focus.follow(place)
      else if (row.kind === 'document' && documents === 'selectable') onOpenDocument?.(row.document)
    }
    else if (event.key === ' ') select(row)
    else return
    event.preventDefault()
  }

  return (
    <TableBox className={fitted ? `${styles.browseTable} ${styles.browseFittedBox}` : styles.browseTable}>
      <PlainTable ref={table} role="grid" aria-label={label} wrap="never" className={fitted ? styles.browseFitted : undefined}>
        <thead>
          <tr>
            {columns.map((column) => (
              <th key={column} scope="col" className={classesOf(column, 'th')}>
                {t(COLUMNS[column].heading)}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => {
            const document = row.kind === 'document' ? row.document : null
            const greyed = document !== null && documents === 'greyed'
            const selectable = row.kind === 'folder' || (document !== null && !greyed)
            const holder = document ? holderLine(document.hold, me) : undefined
            // A matter's own row names it in its title
            const matter = row.kind === 'folder' ? row.folder.matter?.display : document?.matter?.display
            const cells: Record<Column, ReactNode> = {
              title: (
                <>
                  <span className={styles.browseTitle}>
                    <Title row={row} withClient={browse.shown.kind !== 'client'} />
                  </span>
                  {holder && <span className={styles.browseHolder}>{holder}</span>}
                </>
              ),
              docNumber: document && document.docNumber,
              version: document && formatVersion(document.fileVersion),
              matter: matter && <span title={matter}>{matter}</span>,
              edited: document && formatDate(document.lastModified),
            }
            return (
              <tr
                key={row.key}
                tabIndex={row.key === stop ? 0 : -1}
                className={greyed ? styles.browseDocumentRow : styles.browseRow}
                aria-selected={selectable ? row.key === selectedKey : undefined}
                aria-disabled={greyed ? true : undefined}
                onFocus={() => setFocused(row.key)}
                onClick={() => select(row)}
                onDoubleClick={() => open(row)}
                onKeyDown={(event) => onKeyDown(event, row)}
              >
                {columns.map((column) => (
                  <td key={column} className={classesOf(column, 'td')}>
                    {cells[column]}
                  </td>
                ))}
              </tr>
            )
          })}
        </tbody>
      </PlainTable>
    </TableBox>
  )
}
