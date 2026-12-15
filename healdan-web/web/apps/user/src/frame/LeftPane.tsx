// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link, useNavigate, useRouterState } from '@tanstack/react-router'
import { useEffect, useRef, useState, type KeyboardEvent, type ReactNode } from 'react'
import type { components } from '@healdan/api'
import { PlacesNav, type NavPlace, type PlacesNavBrowse, type PlacesRows } from '@healdan/shell'
import { folderIcon, Icon, IconButton, ItemContextMenu, Menu, MenuItem, NavEntry, plural, t, toast, type ItemMenu, type NavLinkProps } from '@healdan/ui'
import { favoriteTooltip } from '../actions/favoriteName'
import { movingFolder, whyNotDelete } from '../actions/folders'
import { useMyMattersChange } from '../actions/myMatters'
import { whyNotRename } from '../actions/rename'
import { carriesRows, placeOf, ROWS_TYPE, takesDrag, type Place } from '../filing/dropTargets'
import { useFiling } from '../filing/FilingProvider'
import { FavoriteMenuItems, FolderChangeItems, folderMenu, MatterMenuItems, PermissionsItems } from '../menus/ContextMenus'
import { useOrganising } from '../organising/OrganisingProvider'
import { FolderName } from '../organising/RenameField'
import { rowsPayload } from '../organising/rows'
import { idFrom, useCheckouts, useFavorites, useFolder, useMe, useMyMatters, useRecentMatters } from '../queries'
import { isRecentKind } from '../search/scopes'
import { FavoriteNameField } from './FavoriteNameField'
import styles from './LeftPane.module.css'

type S = components['schemas']

// The sections are @healdan/shell's PlacesNav, in its browse mode; what's here is the User app's own: the addresses, Checked
// Out to Me, the Trash, the menus, rename, delete, drag and drop, My Matters' "+" and a favorite's rename.

function currentFolder(pathname: string): string | undefined {
  return /^\/folders\/([^/]+)/.exec(pathname)?.[1]
}

/** The open folder, when the address is one's, so the pane can find its matter */
function useCurrentFolder(pathname: string) {
  return useFolder(idFrom(currentFolder(pathname))).data
}

/** The place the address shows, which the pane marks: `/` is Recent Documents */
function placeAt(pathname: string, here: S['FolderView'] | undefined): NavPlace | undefined {
  if (pathname === '/') return { kind: 'recent', of: 'documents' }
  const recent = /^\/recent\/([^/]+)$/.exec(pathname)?.[1]
  if (isRecentKind(recent)) return { kind: 'recent', of: recent }
  const id = idFrom(currentFolder(pathname))
  if (id === undefined) return undefined
  const name = here?.id === id ? here.name : ''
  return here?.id === id && here.kind === 'matter' ? { kind: 'matter', id, name } : { kind: 'folder', id, name }
}

// A link to a place, the router's. A matter's or a folder's carries its folder as its key, for Recent Matters' menu.
function placeLink(place: NavPlace, props: NavLinkProps) {
  if (place.kind === 'checkedOut') return <Link to="/checked-out" {...props} />
  return place.kind === 'recent' ? (
    <Link to="/recent/$kind" params={{ kind: place.of }} {...props} />
  ) : (
    <Link to="/folders/$id" params={{ id: String(place.id) }} data-menu-key={String(place.id)} {...props} />
  )
}

// Above the sections, as it isn't one: the documents the person has checked out, with how many
function CheckedOutEntry() {
  const pathname = useRouterState({ select: (s) => s.location.pathname })
  const total = useCheckouts().data?.total ?? 0
  return (
    <NavEntry
      link={(props) => <Link to="/checked-out" {...props} />}
      icon={<Icon name="pencil" />}
      current={pathname === '/checked-out'}
      count={total}
      // With a count the name is one string, "Checked Out to Me, 2 documents", read in place of the drawn words and number
      countLabel={`${t('checkedOut.title')}${plural('checkedOutCount', total)}`}
      className={styles.checkedOut}
    >
      {t('checkedOut.title')}
    </NavEntry>
  )
}

/**
 * The Trash, at the foot of the pane, apart from the sections above it (folders and Trash spec 7.1): what the person
 * deleted, and for an administrator everyone's and what was removed.
 */
function TrashEntry() {
  const pathname = useRouterState({ select: (s) => s.location.pathname })
  return (
    <NavEntry link={(props) => <Link to="/trash" {...props} />} icon={<Icon name="trash" />} current={pathname === '/trash'}>
      {t('trash.title')}
    </NavEntry>
  )
}

/** Recent Matters' right-click menu: each link carries its matter's folder as its key */
function useRecentMattersMenu(): ItemMenu {
  const items = useRecentMatters().data?.items ?? []
  const matterAt = (key: string) => items.find((matter) => String(matter.folderId) === key)
  return {
    label: (key) => t('menu.for', { name: matterAt(key)?.display ?? '' }),
    items: (key) => {
      const matter = matterAt(key)
      return matter && <MatterMenuItems folderId={matter.folderId} matterId={matter.id} name={matter.display} />
    },
  }
}

/** My Matters' "+": it adds the open folder's matter, when it's in one that isn't in My Matters yet */
function useAddMatter(here: S['FolderView'] | undefined): ReactNode {
  const mine = useMyMatters()
  const change = useMyMattersChange()
  const workspace = here?.path.find((step) => step.kind === 'matter')?.id
  const kept = mine.isSuccess && (mine.data?.items ?? []).some((matter) => matter.folderId === workspace)
  return workspace !== undefined && mine.isSuccess && !kept ? (
    <IconButton variant="quiet" size="small" icon="plus" label={t('myMatters.add')} onPress={() => void change('PUT', workspace)} />
  ) : undefined
}

/** My Matters' rows of the app's own: their ⋯, a folder's name that becomes a field, and the tree's keys, drag and drop */
function useMyMattersTree(): Pick<PlacesNavBrowse, 'matterNode' | 'folderNode' | 'tree'> {
  const change = useMyMattersChange()
  const filing = useFiling()
  const organising = useOrganising()
  const me = useMe()

  /** What a row stands for as a place to drop files: a folder's kind says a search folder refuses, a matter its top level */
  function placeFor(rows: PlacesRows, id: string): Place | undefined {
    const matter = rows.matter(id)
    if (matter) return { id: matter.folderId, kind: 'matter', name: matter.display, matterId: matter.id, matter: matter.display }
    const folder = rows.folder(id)
    return folder && placeOf(folder)
  }

  /** The folder a drag of its row moves: none for a matter or a Store, nor for a folder whose name is a field now */
  function draggableFolder(rows: PlacesRows, id: string): S['FolderView'] | undefined {
    const folder = rows.folder(id)
    if (!folder || folder.kind === 'matter' || folder.kind === 'store') return undefined
    if (organising.renaming?.place === 'tree' && organising.renaming.key === `f${folder.id}`) return undefined
    return folder
  }

  return {
    matterNode: (matter) => ({
      menu: (
        <Menu variant="quiet" icon="dots" size="small" aria-label={t('tree.more', { name: matter.display })}>
          <MenuItem id="rename" icon="edit" isDisabled>
            {t('rename.menu')}
          </MenuItem>
          <PermissionsItems folder={{ id: matter.folderId, name: matter.display, kind: 'matter' }} />
          <MenuItem id="remove" icon="minus" onAction={() => void change('DELETE', matter.folderId)}>
            {t('myMatters.remove')}
          </MenuItem>
        </Menu>
      ),
    }),
    folderNode: (folder) => ({
      label: (
        <>
          <Icon {...folderIcon(folder.kind)} />
          <FolderName folder={folder} place="tree" className={styles.text} />
        </>
      ),
      menu: (
        <Menu variant="quiet" icon="dots" size="small" aria-label={t('tree.more', { name: folder.name })}>
          <MenuItem id="rename" icon="edit" isDisabled={!folder.canRename} onAction={() => organising.startRename(`f${folder.id}`, 'tree')}>
            {t('rename.menu')}
          </MenuItem>
          <FolderChangeItems folder={folder} />
          <PermissionsItems folder={folder} />
        </Menu>
      ),
    }),
    tree: (rows) => ({
      contextMenu: {
        label: (id) => t('menu.for', { name: rows.matter(id)?.display ?? rows.folder(id)?.name ?? '' }),
        // A matter has its own menu, as its ⋯ has, and a folder its row's in a list; a folder that failed to load has none
        items: (id) => {
          const matter = rows.matter(id)
          if (matter) return <MatterMenuItems folderId={matter.folderId} matterId={matter.id} name={matter.display} />
          const folder = rows.folder(id)
          return folder && folderMenu(folder, 'tree')
        },
      },
      onRename: (id) => {
        if (rows.matter(id)) return toast(t('rename.matterFolder'))
        const folder = rows.folder(id)
        if (!folder) return
        const why = whyNotRename(folder, me.data?.admin)
        if (why) toast(why)
        else organising.startRename(`f${folder.id}`, 'tree')
      },
      onDelete: (id) => {
        // A matter's own folder is deleted by an administrator, on the matter's page in the Admin app (folders and Trash spec 2.2)
        if (rows.matter(id)) return toast(t('delete.matterFolder'))
        const folder = rows.folder(id)
        if (!folder) return
        const why = whyNotDelete(folder, me.data?.admin)
        if (why) toast(t(why))
        else organising.askDelete({ documents: [], folders: [movingFolder(folder)] })
      },
      // A folder drags, as a folder's row in a list does, to move it (folders and Trash spec 7.5); a matter doesn't, nor a
      // folder whose name is a field now. The payload is made only once a drag starts
      drag: {
        type: ROWS_TYPE,
        can: (id) => draggableFolder(rows, id) !== undefined,
        data: (id) => {
          const folder = draggableFolder(rows, id)
          return folder && rowsPayload([], [movingFolder(folder)])
        },
      },
      // Files are filed into the folder, and the list's own rows and the tree's folders are moved there; both light it up
      acceptsDrop: (id, types) => placeFor(rows, id) !== undefined && (takesDrag(types) || carriesRows(types)),
      onDrop: (id, event) => {
        const place = placeFor(rows, id)
        if (!place) return
        if (carriesRows(Array.from(event.dataTransfer.types))) organising.dropRows(event, place)
        else filing.drop(event, place)
      },
    }),
  }
}

/**
 * My Favorites' entries of the app's own (changed after M6: the owner's dogfooding punch list, 2026-11-14): a document's link
 * as well as a folder's, each with a tooltip saying what it really is and where, and F2 or its menu's Rename Favorite making
 * the name a field.
 */
function useFavoriteEntries(): Pick<PlacesNavBrowse, 'favorite'> & { menu: (list: ReactNode) => ReactNode } {
  const items = useFavorites().data?.items ?? []
  // The favorite whose name is a field now
  const [renaming, setRenaming] = useState<number>()
  // Each link carries its bookmark's id as its key
  const favoriteAt = (key: string) => items.find((favorite) => String(favorite.id) === key)
  const menu: ItemMenu = {
    label: (key) => t('menu.for', { name: favoriteAt(key)?.name ?? '' }),
    items: (key) => {
      const favorite = favoriteAt(key)
      return favorite && <FavoriteMenuItems favorite={favorite} onRename={() => setRenaming(favorite.id)} />
    },
  }
  const list = useRef<HTMLDivElement>(null)
  const entry = (favorite: S['FavoriteView']) => ({
    title: favoriteTooltip(favorite),
    'data-menu-key': String(favorite.id),
    onKeyDown: (event: KeyboardEvent) => {
      if (event.key !== 'F2' || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return
      event.preventDefault()
      setRenaming(favorite.id)
    },
  })
  // The favorite whose link takes the focus back once the field has given way to it
  const refocus = useRef<number | undefined>(undefined)
  function renamed(id: number, focusLink: boolean) {
    refocus.current = focusLink ? id : undefined
    setRenaming(undefined)
  }
  // After the render that draws the link again, not in the next frame: after a save, React draws it in a task of its own,
  // which a frame can come before, and the link then wasn't there to focus (in Chromium and WebKit alike)
  useEffect(() => {
    const id = refocus.current
    if (id === undefined || renaming !== undefined) return
    refocus.current = undefined
    list.current?.querySelector<HTMLElement>(`[data-menu-key="${id}"]`)?.focus()
  }, [renaming])
  return {
    menu: (children) => (
      <ItemContextMenu attribute="data-menu-key" menu={menu}>
        {/* For the refocus above, which finds the favorite's link among this section's alone */}
        <div ref={list}>{children}</div>
      </ItemContextMenu>
    ),
    favorite: (favorite, icon) => {
      const item = favorite.item
      return renaming === favorite.id ? (
        <FavoriteNameField favorite={favorite} icon={icon} onDone={(focusLink) => renamed(favorite.id, focusLink)} />
      ) : (
        <NavEntry
          link={(props) =>
            item.type === 'document' ? (
              <Link to="/doc/$ref" params={{ ref: String(item.docNumber) }} {...entry(favorite)} {...props} />
            ) : (
              <Link to="/folders/$id" params={{ id: String(item.id) }} {...entry(favorite)} {...props} />
            )
          }
          icon={icon}
        >
          {favorite.name}
        </NavEntry>
      )
    },
  }
}

export function LeftPane() {
  const navigate = useNavigate()
  const pathname = useRouterState({ select: (s) => s.location.pathname })
  const here = useCurrentFolder(pathname)
  const recentMenu = useRecentMattersMenu()
  const add = useAddMatter(here)
  const tree = useMyMattersTree()
  const favorites = useFavoriteEntries()
  return (
    <PlacesNav
      mode="browse"
      current={placeAt(pathname, here)}
      link={placeLink}
      onOpen={(place) =>
        void (place.kind === 'checkedOut'
          ? navigate({ to: '/checked-out' })
          : place.kind === 'recent'
            ? navigate({ to: '/recent/$kind', params: { kind: place.of } })
            : navigate({ to: '/folders/$id', params: { id: String(place.id) } }))
      }
      browse={{
        // Checked Out to Me stays above the sections, as it isn't one, and the Trash is the pane's foot
        before: <CheckedOutEntry />,
        foot: <TrashEntry />,
        myMattersAction: add,
        sectionMenu: (section, children) =>
          section === 'favorites' ? (
            favorites.menu(children)
          ) : (
            <ItemContextMenu attribute="data-menu-key" menu={recentMenu}>
              {children}
            </ItemContextMenu>
          ),
        favorite: favorites.favorite,
        ...tree,
      }}
    />
  )
}
