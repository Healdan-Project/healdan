// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueries } from '@tanstack/react-query'
import { useState, type ReactElement, type ReactNode } from 'react'
import type { components } from '@healdan/api'
import {
  clientIcon,
  documentIcon,
  emailIcon,
  fileIcon,
  folderIcon,
  Icon,
  matterIcon,
  NavEntry,
  NavList,
  NavNote,
  NavPane,
  NavSection,
  plural,
  t,
  Tree,
  type KindIcon,
  type NavLinkProps,
  type TreeNode,
  type TreeProps,
} from '@healdan/ui'
import { ErrorPanel } from '../frame/ErrorPanel'
import { useMessageFor } from '../frame/messages'
import { fetchSubfolders, shellKeys, useCheckouts, useFavorites, useFolder, useMyMatters, useRecentMatters } from '../queries'
import { useApi } from '../services'
import styles from './PlacesNav.module.css'

type S = components['schemas']

/** What Recent lists, each a list of its own */
export type RecentOf = 'documents' | 'emails' | 'folders' | 'clients'

/**
 * A place the pane opens: one of Recent's lists, a matter (`id` its own folder's, the one `/v1/folders/{id}` opens), a
 * folder, or Checked Out to Me (drawn with `documents`). A matter or folder that a favourite document opens names it,
 * by its doc #, as the one to select there (`select`; pick mode's `documents` alone).
 */
export type NavPlace =
  | { kind: 'recent'; of: RecentOf }
  | { kind: 'matter'; id: number; name: string; select?: number }
  | { kind: 'folder'; id: number; name: string; select?: number }
  | { kind: 'checkedOut' }

/** A row of My Matters, by its id: the matter whose own folder it is, or the folder; neither for a failed matter's message */
export interface PlacesRows {
  matter: (id: string) => S['MatterView'] | undefined
  folder: (id: string) => S['FolderView'] | undefined
}

/** The sections that take an app's right-click menu, around their lists */
export type MenuSection = 'recentMatters' | 'favorites'

/** What the browse mode draws of the app's own: everything the pick mode leaves out */
export interface PlacesNavBrowse {
  /** Drawn before Recent: the User app's Checked Out to Me */
  before?: ReactNode
  /** The pane's foot: the User app's Trash */
  foot?: ReactNode
  /** Wraps a section's list, as the app's right-click menu does; its entries carry their keys through `link` */
  sectionMenu?: (section: MenuSection, children: ReactNode) => ReactNode
  /** A matter's row of My Matters: its ⋯ */
  matterNode?: (matter: S['MatterView']) => Partial<Pick<TreeNode, 'label' | 'menu'>>
  /** A folder's row of My Matters: its ⋯, and its label, which may become a field */
  folderNode?: (folder: S['FolderView']) => Partial<Pick<TreeNode, 'label' | 'menu'>>
  /** My Matters' right-click menu, rename, delete and drag and drop, by the rows' ids */
  tree?: (rows: PlacesRows) => Partial<Pick<TreeProps, 'contextMenu' | 'onRename' | 'onDelete' | 'drag' | 'acceptsDrop' | 'onDrop'>>
  /**
   * A favorite's entry, inside its `<li>`, with the icon of its item's kind. Without it a folder is an entry like any other,
   * and a document, which isn't a place, is left out. A caller whose `sectionMenu` gives My Favorites a menu passes this
   * too, so each entry carries the key its menu finds it by.
   */
  favorite?: (favorite: S['FavoriteView'], icon: ReactNode) => ReactNode
}

export interface PlacesNavProps {
  /** `browse`, the User app's pane; `pick`, its places alone, to choose one: no menus, rename, drag or Trash */
  mode: 'browse' | 'pick'
  /** The place shown, which its entry marks as current; My Matters opens to a folder's matter */
  current?: NavPlace
  onOpen: (place: NavPlace) => void
  /** How an entry is drawn as a link; without it an entry is a button that calls onOpen */
  link?: (place: NavPlace, props: NavLinkProps) => ReactElement
  /** Only read in browse mode */
  browse?: PlacesNavBrowse
  /** Beside My Matters' heading, in either mode: `useAddMatterAction`'s "+", the User app's and the helper's Save page's */
  myMattersAction?: ReactNode
  /**
   * Read in pick mode only: the pane also draws Checked Out to Me with its count, above the sections, Recent's Documents
   * and the documents among My Favorites (a document's entry opens the folder it is in, naming it as the place's `select`).
   * The Save page leaves it off.
   */
  documents?: boolean
}

/** Each of Recent's lists, with its icon: a scope's, in its kind's colour (Documents' takes in every kind) */
// The kinds and icons are the User app's Recent kinds and scope icons (apps/user/src/search/scopes.ts): change both together
const RECENT: { of: RecentOf; icon: KindIcon; picks: boolean }[] = [
  { of: 'documents', icon: documentIcon, picks: false },
  { of: 'emails', icon: emailIcon, picks: false },
  { of: 'folders', icon: folderIcon(), picks: true },
  { of: 'clients', icon: clientIcon, picks: true },
]

/** The folder the current place is, if it is one */
function folderOf(place: NavPlace | undefined): number | undefined {
  return place && (place.kind === 'matter' || place.kind === 'folder') ? place.id : undefined
}

// What a section shows when its list isn't ready, is empty or failed; undefined when the list is there to show. While
// it's on its way the section says so, rather than draw an empty list or tree.
function stateOf(query: { isPending: boolean; isError: boolean; error: unknown; refetch: () => unknown }, empty: boolean): ReactNode {
  if (query.isError) return <ErrorPanel error={query.error} onRetry={() => void query.refetch()} />
  if (query.isPending) return <NavNote>{t('common.loading')}</NavNote>
  return empty ? <NavNote>{t('common.none')}</NavNote> : undefined
}

// "1001.1 – Charter Dispute", then the client smaller and muted (M1's format).
function MatterLabel({ matter }: { matter: S['MatterView'] }) {
  return (
    <>
      {matter.display} <span className={styles.placesNavClient}>{matter.client.name}</span>
    </>
  )
}

const matterPlace = (matter: S['MatterView']): NavPlace => ({ kind: 'matter', id: matter.folderId, name: matter.display })

interface Shared {
  mode: PlacesNavProps['mode']
  current: NavPlace | undefined
  onOpen: PlacesNavProps['onOpen']
  /** Draws an entry's link or button for the place */
  entry: (place: NavPlace) => (props: NavLinkProps) => ReactElement
  browse: PlacesNavBrowse | undefined
  /** Pick mode's documents: Checked Out to Me, Recent's Documents and favourite documents */
  documents: boolean
  myMattersAction: ReactNode
}

/** The app's menu around a section's list, in browse mode */
function withMenu(browse: PlacesNavBrowse | undefined, section: MenuSection, children: ReactNode): ReactNode {
  return browse?.sectionMenu ? browse.sectionMenu(section, children) : children
}

function RecentSection({ mode, documents, current, entry }: Shared) {
  return (
    <NavSection title={t('recent.title')}>
      <NavList>
        {RECENT.filter((recent) => mode === 'browse' || recent.picks || (documents && recent.of === 'documents')).map(({ of, icon }) => (
          <li key={of}>
            <NavEntry link={entry({ kind: 'recent', of })} icon={<Icon {...icon} />} current={current?.kind === 'recent' && current.of === of}>
              {t(`recent.${of}`)}
            </NavEntry>
          </li>
        ))}
      </NavList>
    </NavSection>
  )
}

function RecentMattersSection({ current, entry, browse }: Shared) {
  const recent = useRecentMatters()
  const items = recent.data?.items ?? []
  return (
    <NavSection title={t('recentMatters.title')}>
      {withMenu(
        browse,
        'recentMatters',
        stateOf(recent, recent.isSuccess && items.length === 0) ?? (
          <NavList>
            {items.map((matter) => (
              <li key={matter.id}>
                <NavEntry link={entry(matterPlace(matter))} icon={<Icon {...matterIcon} />} current={folderOf(current) === matter.folderId}>
                  <MatterLabel matter={matter} />
                </NavEntry>
              </li>
            ))}
          </NavList>
        ),
      )}
    </NavSection>
  )
}

function MyMattersSection({ current, onOpen, browse, myMattersAction }: Shared) {
  const api = useApi()
  const messageFor = useMessageFor()
  const mine = useMyMatters()
  const [expanded, setExpanded] = useState<Set<string>>(new Set())
  const matters = mine.data?.items ?? []

  // The current folder's matter, from its path: the workspace's folder is what My Matters holds.
  const shown = folderOf(current)
  const path = useFolder(shown).data?.path ?? []
  const top = path.findIndex((step) => step.kind === 'matter')
  const workspace = top >= 0 ? path[top]!.id : undefined
  const kept = mine.isSuccess && matters.some((matter) => matter.folderId === workspace)

  // The tree opens to the current folder: each folder above it, from its matter down, is expanded once it's known.
  const trail = kept ? path.slice(top, -1).map((step) => String(step.id)) : []
  const [opened, setOpened] = useState('')
  if (trail.join('/') !== opened) {
    setOpened(trail.join('/'))
    if (trail.some((id) => !expanded.has(id))) setExpanded(new Set([...expanded, ...trail]))
  }

  // A node's subfolders are asked for when it is first expanded; the answer stays for the cache's 30 seconds.
  const open = [...expanded]
  const loaded = useQueries({
    queries: open.map((id) => ({
      queryKey: shellKeys.subfolders(Number(id)),
      queryFn: () => fetchSubfolders(api, id),
    })),
  })
  const answers = new Map(open.map((id, i) => [id, loaded[i]]))

  // What each folder row is, for opening it and for the app's own handling of its row
  const folders = new Map<string, S['FolderView']>()
  const rows: PlacesRows = {
    matter: (id) => matters.find((matter) => String(matter.folderId) === id),
    folder: (id) => folders.get(id),
  }

  function childrenOf(id: string): TreeNode[] | undefined {
    const answer = answers.get(id)
    if (answer?.data) return answer.data.map(folderNode)
    if (answer?.isError) {
      const text = messageFor(answer.error)
      return [{ id: `${id}:error`, textValue: text, label: <span className={styles.placesNavClient}>{text}</span> }]
    }
    return undefined
  }

  function folderNode(folder: S['FolderView']): TreeNode {
    const id = String(folder.id)
    folders.set(id, folder)
    return {
      id,
      textValue: folder.name,
      label: (
        <>
          <Icon {...folderIcon(folder.kind)} />
          <span className={styles.placesNavText}>{folder.name}</span>
        </>
      ),
      expandable: folder.kind === 'folder',
      children: expanded.has(id) ? childrenOf(id) : undefined,
      ...browse?.folderNode?.(folder),
    }
  }

  const nodes: TreeNode[] = matters.map((matter) => {
    const id = String(matter.folderId)
    return {
      id,
      textValue: `${matter.display} ${matter.client.name}`,
      label: (
        <>
          <Icon {...matterIcon} />
          <span className={styles.placesNavText}>
            <MatterLabel matter={matter} />
          </span>
        </>
      ),
      expandable: true,
      children: expanded.has(id) ? childrenOf(id) : undefined,
      ...browse?.matterNode?.(matter),
    }
  })

  return (
    <NavSection title={t('myMatters.title')} action={myMattersAction}>
      {stateOf(mine, mine.isSuccess && matters.length === 0) ?? (
        <Tree
          aria-label={t('myMatters.tree')}
          nodes={nodes}
          expanded={expanded}
          onExpandedChange={setExpanded}
          current={shown === undefined ? undefined : String(shown)}
          {...browse?.tree?.(rows)}
          onAction={(id) => {
            // A matter's row or a folder's; a failed node's message is neither, and opens nothing
            const matter = rows.matter(id)
            if (matter) return onOpen(matterPlace(matter))
            const folder = rows.folder(id)
            if (folder) onOpen({ kind: 'folder', id: folder.id, name: folder.name })
          }}
        />
      )}
    </NavSection>
  )
}

/** A favorite's icon: its item's kind */
function favoriteIcon(favorite: S['FavoriteView']): ReactNode {
  const item = favorite.item
  return item.type === 'document' ? <Icon {...fileIcon(item.name)} /> : <Icon {...folderIcon(item.kind)} />
}

/**
 * The place a favorite opens: a folder is its own, a document its folder, whose matter's own top folder is the matter,
 * with the document to select there
 */
function favoritePlace(item: S['FavoriteView']['item']): NavPlace {
  if (item.type === 'document') {
    const { folder, docNumber: select } = item
    return folder.kind === 'matter' ? { kind: 'matter', id: folder.id, name: item.matter?.display ?? folder.name, select } : { kind: 'folder', id: folder.id, name: folder.name, select }
  }
  return { kind: item.kind === 'matter' ? 'matter' : 'folder', id: item.id, name: item.name }
}

/**
 * My Favorites, by each favorite's own name, in the server's order (changed after M6: the owner's dogfooding punch list,
 * 2026-11-14). The pick mode, and a browse mode that draws none of its own, leave documents out.
 */
function FavoritesSection({ mode, documents, entry, browse }: Shared) {
  const favorites = useFavorites()
  const own = mode === 'browse' ? browse?.favorite : undefined
  const items = (favorites.data?.items ?? []).filter((favorite) => own !== undefined || documents || favorite.item.type === 'folder')
  return (
    <NavSection title={t('favorites.mine')}>
      {withMenu(
        browse,
        'favorites',
        stateOf(favorites, favorites.isSuccess && items.length === 0) ?? (
          <NavList>
            {items.map((favorite) => {
              const item = favorite.item
              return (
                <li key={favorite.id}>
                  {own ? (
                    own(favorite, favoriteIcon(favorite))
                  ) : (
                    <NavEntry link={entry(favoritePlace(item))} icon={favoriteIcon(favorite)}>
                      {favorite.name}
                    </NavEntry>
                  )}
                </li>
              )
            })}
          </NavList>
        ),
      )}
    </NavSection>
  )
}

// Checked Out to Me above the sections, as the User app draws it, for the pick mode's documents
function CheckedOutEntry({ current, entry }: Shared) {
  const total = useCheckouts().data?.total ?? 0
  return (
    <NavEntry
      link={entry({ kind: 'checkedOut' })}
      icon={<Icon name="pencil" />}
      current={current?.kind === 'checkedOut'}
      count={total}
      // With a count the name is one string, "Checked Out to Me, 2 documents", read in place of the drawn words and number
      countLabel={`${t('checkedOut.title')}${plural('checkedOutCount', total)}`}
      className={styles.placesNavCheckedOut}
    >
      {t('checkedOut.title')}
    </NavEntry>
  )
}

/**
 * The places an app's left pane lists: Recent, Recent Matters, My Matters as a tree and My Favorites (shared UI audit
 * §5 step 4). `browse` is the User app's pane, its menus, rename, drag and drop, Checked Out to Me and Trash passed in
 * through `browse`; `pick` lists only places to choose from, for the helper's pages. `myMattersAction`, the "+", is drawn
 * beside My Matters' heading in either mode.
 */
export function PlacesNav({ mode, current, onOpen, link, browse, myMattersAction, documents = false }: PlacesNavProps): ReactElement {
  const shared: Shared = {
    mode,
    current,
    onOpen,
    browse: mode === 'browse' ? browse : undefined,
    documents: mode === 'pick' && documents,
    myMattersAction,
    entry: (place) =>
      link
        ? (props) => link(place, props)
        : // A button opens no page, so the marked one is the current place, not the current page
          (props) => (
            <button
              type="button"
              {...props}
              aria-current={props['aria-current'] ? 'location' : undefined}
              className={`${props.className} ${styles.placesNavButton}`}
              onClick={() => onOpen(place)}
            />
          ),
  }
  return (
    <NavPane foot={shared.browse?.foot}>
      {shared.browse?.before}
      {shared.documents && <CheckedOutEntry {...shared} />}
      <RecentSection {...shared} />
      <RecentMattersSection {...shared} />
      <MyMattersSection {...shared} />
      <FavoritesSection {...shared} />
    </NavPane>
  )
}
