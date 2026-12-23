// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { ApiError, apiPath, type components } from '@healdan/api'
import {
  createFolder,
  shellKeys,
  useApi,
  useCheckouts,
  useDocument,
  useFolderContents,
  useLookup,
  useMe,
  useMessageFor,
  useRecentClients,
  useRecentDocuments,
  useRecentFolders,
  type PageOf,
  type RecentOf,
} from '@healdan/shell'
import { Breadcrumbs, Button, DialogButtons, Icon, Notice, TextField, type Crumb } from '@healdan/ui'
import { t } from '../strings'
import { rowOf, Rows, type ListKind, type Row, type RowsFocus } from './Rows'
import { Star } from './Star'
import { SCOPE_NAMES, sameShown, type Browse, type Shown } from './useBrowse'
import styles from './browse.module.css'

type S = components['schemas']

/** Each of Recent's lists' headings */
const RECENT_HEADINGS = {
  documents: 'helper.recent.documents',
  emails: 'helper.recent.emails',
  folders: 'helper.recent.folders',
  clients: 'helper.recent.clients',
} as const satisfies Record<RecentOf, `helper.recent.${RecentOf}`>

/** The number a doc # (`10377v2`, `10377.2`) starts with, as the person typed it */
const numberOf = (ref: string) => /^\d+/.exec(ref)?.[0] ?? ref

/**
 * What the middle's heading says the place is: a folder's, matter's or client's name, a Recent list's, Checked Out to Me,
 * what was searched, or the document a doc # names
 */
function headingOf(shown: Shown, folder: S['FolderView'] | undefined): string {
  if (shown.kind === 'recent') return t(RECENT_HEADINGS[shown.of])
  if (shown.kind === 'checkedOut') return t('helper.checkedOut.heading')
  if (shown.kind === 'search') return t('helper.search.heading', { scope: t(SCOPE_NAMES[shown.scope]), words: shown.words })
  // The User app's words for the answer to a typed #
  if (shown.kind === 'jump') return t('doc.heading', { n: numberOf(shown.ref) })
  return shown.kind === 'folder' ? (folder?.name ?? shown.name) : shown.name
}

/** What every list of the middle takes: its name, the browsing, the focus that follows the list's keys, and the page's kind of list */
interface ListProps extends ListKind {
  label: string
  browse: Browse
  focus: RowsFocus
}

function FolderRows({ id, ...list }: ListProps & { id: number }) {
  const contents = useFolderContents(id)
  return <Rows {...list} rows={(contents.data ?? []).map(rowOf)} answer={contents} empty={t('helper.contents.empty')} />
}

function RecentFolderRows(list: ListProps) {
  const recent = useRecentFolders()
  return <Rows {...list} rows={(recent.data?.items ?? []).map(rowOf)} answer={recent} empty={t('helper.contents.empty')} />
}

function RecentClientRows(list: ListProps) {
  const recent = useRecentClients()
  const rows: Row[] = (recent.data ?? []).map((client) => ({ key: `c${client.number}`, kind: 'client', client }))
  return <Rows {...list} rows={rows} answer={recent} empty={t('helper.contents.empty')} />
}

/** The most a request for matters asks for: the server's own limit */
const MATTERS_PAGE = 200

/** A client's own matters, every page of them, as a folder's list is read; the Clients search finds other clients' too */
function ClientMatterRows({ number, ...list }: ListProps & { number: number }) {
  const api = useApi()
  const matters = useQuery({
    queryKey: ['helper', 'client', number, 'matters'],
    queryFn: async ({ signal }) => {
      const all: S['MatterView'][] = []
      for (;;) {
        const page = await api.get<PageOf<S['MatterView']>>(apiPath`/v1/clients/${number}/matters`, { limit: MATTERS_PAGE, offset: all.length }, { signal })
        all.push(...page.items)
        if (page.items.length === 0 || all.length >= (page.total ?? 0)) return all
      }
    },
  })
  return <Rows {...list} rows={(matters.data ?? []).map(rowOf)} answer={matters} empty={t('helper.contents.empty')} />
}

/** Recent Documents, the Open page's (or Recent Emails, which neither page's pane offers) */
function RecentDocumentRows({ of, ...list }: ListProps & { of: 'documents' | 'emails' }) {
  const recent = useRecentDocuments(of === 'emails' ? 'email' : undefined)
  return <Rows {...list} rows={(recent.data?.items ?? []).map(rowOf)} answer={recent} empty={t('helper.contents.empty')} />
}

/** Checked Out to Me, the Open page's: the latest first, asked again at every return to the window, as the User app's */
function CheckedOutRows(list: ListProps) {
  const checkouts = useCheckouts({ live: true })
  return <Rows {...list} rows={(checkouts.data?.items ?? []).map(rowOf)} answer={checkouts} empty={t('helper.checkedOut.empty')} />
}

/** A lookup or a document that answers 404, which is the same for one that isn't there and one the person can't read */
const isNotFound = (error: unknown) => error instanceof ApiError && error.status === 404

/** The User app's words for a # nothing answers: the number as typed, which is all the person knows */
const notFound = (ref: string) => <p className={styles.browseNote}>{t('doc.notFound', { n: numberOf(ref) })}</p>

/**
 * The Open page's doc # (helper pages spec, section 4.2): the server's lookup resolves it as the User app's search box
 * does, and the list is that one document, selected, with the version the # named, if it named one, for the page to pick
 */
function JumpRows({ jump, ...list }: ListProps & { jump: string }) {
  const lookup = useLookup(jump)
  if (lookup.isError && isNotFound(lookup.error)) return notFound(jump)
  // Loading…, or the panel that offers to try again, until the lookup answers
  if (!lookup.data) return <Rows {...list} rows={[]} answer={lookup} empty="" />
  // A version is picked only when the # named one, as the User app marks one
  const named = !/^\d+$/.test(jump)
  return <FoundRows {...list} jump={jump} docNumber={lookup.data.docNumber} version={named ? lookup.data.version : undefined} />
}

function FoundRows({ jump, docNumber, version, ...list }: ListProps & { jump: string; docNumber: number; version: string | undefined }) {
  const answer = useDocument(docNumber)
  const document = answer.data
  const { selected, select } = list.browse
  const chosen = selected?.kind === 'document' ? selected.document.docNumber : undefined
  // The one row is the selection, and stays it while the # is shown: showing the same # again selects it again
  useEffect(() => {
    if (document && chosen !== document.docNumber) select({ kind: 'document', document, version })
  }, [document, chosen, version, select])
  // The document went away after the lookup found it: the same words as a lookup that found nothing
  if (answer.isError && isNotFound(answer.error)) return notFound(jump)
  return <Rows {...list} rows={document ? [rowOf(document)] : []} answer={answer} empty="" />
}

/** The most a search shows, as the native window's (Browser.SearchLimit) */
const SEARCH_LIMIT = 50

/** The native window's search: the first 50 found, in the scope chosen (`GET /v1/search`, as the helper's SearchScopes) */
function SearchRows({ search, ...list }: ListProps & { search: Extract<Shown, { kind: 'search' }> }) {
  const api = useApi()
  const { scope, words, within } = search
  const found = useQuery({
    queryKey: ['helper', 'search', scope, words, within ?? null],
    // With the browser's time zone, as every search carries (R90)
    queryFn: () => {
      const zone = Intl.DateTimeFormat().resolvedOptions().timeZone || undefined
      return api.get<PageOf<S['FolderView'] | S['DocumentView'] | S['MatterView']>>('/v1/search', { scope, q: words, within, limit: SEARCH_LIMIT, zone })
    },
  })
  const items = found.data?.items ?? []
  return (
    <>
      <Rows {...list} rows={items.map(rowOf)} answer={found} empty={t('helper.search.none')} />
      {items.length >= SEARCH_LIMIT && (
        <Notice tone="info" className={styles.browseMore}>
          {t('helper.search.more', { n: SEARCH_LIMIT })}
        </Notice>
      )}
    </>
  )
}

/**
 * New Folder's name and its two buttons, under the heading: the new folder is made in `parent`, listed, and selected if
 * the person is still there
 */
function NewFolderBar({ parent, onDone }: { parent: S['FolderView']; onDone: (made?: S['FolderView']) => void }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const messageFor = useMessageFor()
  const [name, setName] = useState('')
  const [refusal, setRefusal] = useState<string>()
  const [busy, setBusy] = useState(false)
  // Whether the bar is still drawn: a move to another place takes it away, and a folder made after that isn't selected
  const drawn = useRef(false)
  useEffect(() => {
    drawn.current = true
    return () => {
      drawn.current = false
    }
  }, [])

  async function create() {
    setBusy(true)
    setRefusal(undefined)
    try {
      const made = await createFolder(api, parent.id, name.trim())
      // The folder's lists and the tree's, so the new one is there to select
      await queryClient.invalidateQueries({ queryKey: shellKeys.folder(parent.id) })
      if (drawn.current) onDone(made)
    } catch (failure) {
      setRefusal(messageFor(failure))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form
      className={styles.browseNewFolder}
      onSubmit={(event) => {
        event.preventDefault()
        if (name.trim() !== '' && !busy) void create()
      }}
      onKeyDown={(event) => {
        // Esc closes the bar, not the window
        if (event.key !== 'Escape') return
        event.preventDefault()
        onDone()
      }}
    >
      <TextField label={t('helper.newFolder.name')} autoFocus value={name} onChange={setName} />
      <DialogButtons>
        <Button onPress={() => onDone()}>{t('helper.newFolder.cancel')}</Button>
        <Button type="submit" variant="default" isDisabled={name.trim() === ''} isPending={busy}>
          {t('helper.newFolder.create')}
        </Button>
      </DialogButtons>
      {refusal && <Notice>{refusal}</Notice>}
    </form>
  )
}

/** The trail from the client and the matter down to the folder shown, each step but the client's opening it */
function trailOf(folder: S['FolderView']): Crumb<Shown>[] {
  const steps = folder.path.filter((step) => step.kind !== 'store')
  const crumbs: Crumb<Shown>[] = folder.matter ? [{ text: folder.matter.client.name, key: 'client' }] : []
  return [
    ...crumbs,
    ...steps.map((step): Crumb<Shown> =>
      step.kind === 'matter'
        ? { text: folder.matter?.display ?? step.name, to: { kind: 'matter', id: step.id, name: folder.matter?.display ?? step.name }, key: String(step.id) }
        : { text: step.name, to: { kind: 'folder', id: step.id, name: step.name }, key: String(step.id) },
    ),
  ]
}

export interface ContentsProps extends ListKind {
  browse: Browse
  /** Whether the heading offers New Folder: the Save page's does, the Open page's doesn't, as the native windows */
  newFolder: boolean
}

/**
 * The middle of the Save and Open pages: the trail, the place's name with its star and New Folder (the Save page's), and
 * what the place holds (the helper's Save page spec, section 6.2), or the document a doc # names (the Open page's).
 */
export function Contents({ browse, documents, onOpenDocument, columns, fitted, newFolder }: ContentsProps) {
  const me = useMe()
  const [naming, setNaming] = useState<number>()
  // The place Enter on a row opened, whose list the focus follows into. A move from anywhere else (the top bar, the pane,
  // a crumb) shows another place, which forgets it.
  const [following, setFollowing] = useState<Shown | null>(null)
  const stand = useRef<HTMLHeadingElement>(null)
  const { shown, folder } = browse
  if (following !== null && !sameShown(following, shown)) setFollowing(null)
  // New Folder's bar belongs to the folder it was opened in: leaving that folder closes it, so it isn't there on return
  if (naming !== undefined && naming !== folder?.id) setNaming(undefined)
  const heading = headingOf(shown, folder)
  const label = t('helper.contents.label', { name: heading })
  // New Folder inside a matter's folders, and at a matter's top level only for an administrator, as the User app offers it
  const canMake = newFolder && folder !== undefined && (folder.kind === 'folder' || (folder.kind === 'matter' && me.data?.admin === true))

  let rows: ReactNode
  const focus: RowsFocus = {
    wanted: following !== null && sameShown(following, shown),
    follow: (place) => {
      setFollowing(place)
      browse.open(place)
    },
    taken: () => setFollowing(null),
    stand,
  }
  const list = { label, browse, focus, documents, onOpenDocument, columns, fitted }
  if (shown.kind === 'recent') {
    if (shown.of === 'clients') rows = <RecentClientRows {...list} />
    else if (shown.of === 'folders') rows = <RecentFolderRows {...list} />
    else rows = <RecentDocumentRows {...list} of={shown.of} />
  } else if (shown.kind === 'client') rows = <ClientMatterRows {...list} number={shown.number} />
  else if (shown.kind === 'checkedOut') rows = <CheckedOutRows {...list} />
  else if (shown.kind === 'search') rows = <SearchRows {...list} search={shown} />
  else if (shown.kind === 'jump') rows = <JumpRows {...list} jump={shown.ref} />
  else rows = <FolderRows {...list} id={shown.id} />

  return (
    <>
      {folder && <Breadcrumbs kind="path" crumbs={trailOf(folder)} link={(to, props) => <button type="button" {...props} onClick={() => browse.open(to)} />} />}
      <div className={styles.browseHead}>
        <h1 ref={stand} tabIndex={-1}>
          {heading}
        </h1>
        {folder && <Star of={{ folderId: folder.id }} />}
        {canMake && (
          <span className={styles.browseHeadEnd}>
            <Button onPress={() => setNaming(folder.id)}>
              <span className={styles.browseWithIcon}>
                <Icon name="folderPlus" size={14} />
                {t('helper.newFolder.button')}
              </span>
            </Button>
          </span>
        )}
      </div>
      {shown.kind === 'client' && <p className={styles.browseUnderHead}>{t('client.number', { n: shown.number })}</p>}
      {canMake && naming === folder.id && (
        <NewFolderBar
          parent={folder}
          onDone={(made) => {
            setNaming(undefined)
            if (made) browse.select({ kind: 'folder', folder: made })
          }}
        />
      )}
      {rows}
    </>
  )
}
