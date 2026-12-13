// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type ReactNode } from 'react'
import type { components } from '@healdan/api'
import {
  createFolder,
  shellKeys,
  useApi,
  useFavorite,
  useFolderContents,
  useMe,
  useMessageFor,
  useRecentClients,
  useRecentFolders,
  type NavPlace,
  type PageOf,
} from '@healdan/shell'
import { Breadcrumbs, Button, DialogButtons, Icon, IconButton, Notice, TextField, type Crumb } from '@healdan/ui'
import { t } from '../strings'
import { rowOf, Rows, type Row } from './Rows'
import { SCOPE_NAMES, type Browse, type Shown } from './useBrowse'
import styles from './save.module.css'

type S = components['schemas']

/** What the middle's heading says the place is: a folder's or matter's name, a Recent list's, or what was searched */
function headingOf(shown: Shown, folder: S['FolderView'] | undefined): string {
  if (shown.kind === 'recent') return t(shown.of === 'clients' ? 'helper.recent.clients' : 'helper.recent.folders')
  if (shown.kind === 'search') return t('helper.search.heading', { scope: t(SCOPE_NAMES[shown.scope]), words: shown.words })
  return shown.kind === 'folder' ? (folder?.name ?? shown.name) : shown.name
}

function FolderRows({ id, label, browse }: { id: number; label: string; browse: Browse }) {
  const contents = useFolderContents(id)
  return <Rows label={label} rows={(contents.data ?? []).map(rowOf)} answer={contents} empty={t('helper.contents.empty')} browse={browse} />
}

function RecentFolderRows({ label, browse }: { label: string; browse: Browse }) {
  const recent = useRecentFolders()
  return <Rows label={label} rows={(recent.data?.items ?? []).map(rowOf)} answer={recent} empty={t('helper.contents.empty')} browse={browse} />
}

function RecentClientRows({ label, browse }: { label: string; browse: Browse }) {
  const recent = useRecentClients()
  const rows: Row[] = (recent.data ?? []).map((client) => ({ key: `c${client.number}`, kind: 'client', client }))
  return <Rows label={label} rows={rows} answer={recent} empty={t('helper.contents.empty')} browse={browse} />
}

/** The native window's search: the first 50 found, in the scope chosen (`GET /v1/search`, as the helper's SearchScopes) */
function SearchRows({ search, label, browse }: { search: Extract<Shown, { kind: 'search' }>; label: string; browse: Browse }) {
  const api = useApi()
  const { scope, words, within } = search
  const found = useQuery({
    queryKey: ['helper', 'search', scope, words, within ?? null],
    // With the browser's time zone, as every search carries (R90)
    queryFn: () => {
      const zone = Intl.DateTimeFormat().resolvedOptions().timeZone || undefined
      return api.get<PageOf<S['FolderView'] | S['DocumentView'] | S['MatterView']>>('/v1/search', { scope, q: words, within, limit: 50, zone })
    },
  })
  return <Rows label={label} rows={(found.data?.items ?? []).map(rowOf)} answer={found} empty={t('helper.search.none')} browse={browse} />
}

/** New Folder's name and its two buttons, under the heading: the new folder is made in `parent`, listed and selected */
function NewFolderBar({ parent, onDone }: { parent: S['FolderView']; onDone: (made?: S['FolderView']) => void }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const messageFor = useMessageFor()
  const [name, setName] = useState('')
  const [refusal, setRefusal] = useState<string>()
  const [busy, setBusy] = useState(false)

  async function create() {
    setBusy(true)
    setRefusal(undefined)
    try {
      const made = await createFolder(api, parent.id, name.trim())
      // The folder's lists and the tree's, so the new one is there to select
      await queryClient.invalidateQueries({ queryKey: shellKeys.folder(parent.id) })
      onDone(made)
    } catch (failure) {
      setRefusal(messageFor(failure))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form
      className={styles.saveNewFolder}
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

/** The place's star: in My Favorites or not, as the User app's FavoriteStar */
function Star({ folder }: { folder: S['FolderView'] }) {
  const { favorite, isUnknown, isBusy, toggle } = useFavorite({ folderId: folder.id })
  return <IconButton variant="quiet" icon={favorite ? 'starFilled' : 'star'} label={t(favorite ? 'helper.star.remove' : 'helper.star.add')} isDisabled={isUnknown} isPending={isBusy} onPress={() => void toggle()} />
}

/** The trail from the client and the matter down to the folder shown, each step but the client's opening it */
function trailOf(folder: S['FolderView']): Crumb<NavPlace>[] {
  const steps = folder.path.filter((step) => step.kind !== 'store')
  const crumbs: Crumb<NavPlace>[] = folder.matter ? [{ text: folder.matter.client.name, key: 'client' }] : []
  return [
    ...crumbs,
    ...steps.map((step): Crumb<NavPlace> =>
      step.kind === 'matter'
        ? { text: folder.matter?.display ?? step.name, to: { kind: 'matter', id: step.id, name: folder.matter?.display ?? step.name }, key: String(step.id) }
        : { text: step.name, to: { kind: 'folder', id: step.id, name: step.name }, key: String(step.id) },
    ),
  ]
}

/**
 * The middle of the Save page: the trail, the place's name with its star and New Folder, and what the place holds (the
 * helper's Save page spec, section 6.2).
 */
export function Contents({ browse }: { browse: Browse }) {
  const me = useMe()
  const [naming, setNaming] = useState<number>()
  const { shown, folder } = browse
  const heading = headingOf(shown, folder)
  const label = t('helper.contents.label', { name: heading })
  // New Folder inside a matter's folders, and at a matter's top level only for an administrator, as the User app offers it
  const canMake = folder !== undefined && (folder.kind === 'folder' || (folder.kind === 'matter' && me.data?.admin === true))

  let rows: ReactNode
  if (shown.kind === 'recent') rows = shown.of === 'clients' ? <RecentClientRows label={label} browse={browse} /> : <RecentFolderRows label={label} browse={browse} />
  else if (shown.kind === 'search') rows = <SearchRows search={shown} label={label} browse={browse} />
  else rows = <FolderRows id={shown.id} label={label} browse={browse} />

  return (
    <>
      {folder && <Breadcrumbs kind="path" crumbs={trailOf(folder)} link={(to, props) => <button type="button" {...props} onClick={() => browse.open(to)} />} />}
      <div className={styles.saveHead}>
        <h1>{heading}</h1>
        {folder && <Star folder={folder} />}
        {canMake && (
          <span className={styles.saveHeadEnd}>
            <Button onPress={() => setNaming(folder.id)}>
              <Icon name="folderPlus" />
              {t('helper.newFolder.button')}
            </Button>
          </span>
        )}
      </div>
      {canMake && naming === folder.id && (
        <NewFolderBar
          parent={folder}
          onDone={(made) => {
            setNaming(undefined)
            if (made) browse.select(made)
          }}
        />
      )}
      {rows}
    </>
  )
}
