// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useIsMutating, useMutation, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from '@tanstack/react-router'
import type { components } from '@healdan/api'
import { MenuItem, MenuSeparator, t, toast } from '@healdan/ui'
import { usePermissionsAction } from '../access/AccessProvider'
import { ActionItem } from '../actions/ActionControls'
import type { OrganisingItems } from '../actions/batch'
import { favoriteNameRefusal, hasOwnName, renameFavorite } from '../actions/favoriteName'
import { useFavorite, type Starred } from '../actions/FavoriteStar'
import { anyCopyable } from '../actions/copy'
import { anyDeletable, anyMovable, movingFolder } from '../actions/folders'
import { useMyMattersChange } from '../actions/myMatters'
import { favoriteAction, newTabAction, useDocumentActions, useZipAction, type DocumentAction, type LinkAction } from '../actions/useDocumentActions'
import { useReindex } from '../actions/useReindex'
import { adminMatterHref, docHref, folderHref } from '../addresses'
import { placeOf } from '../filing/dropTargets'
import { mayMakeFolderIn } from '../organising/NewFolder'
import { useOrganising, type RenamePlace } from '../organising/OrganisingProvider'
import { keys, useMe, useMyMatters } from '../queries'
import { useApi } from '../services'

type S = components['schemas']

// The right-click menus (changed after M6: the owner's dogfooding punch list, 2026-11-14). Each offers what the toolbar,
// More, a star or the left pane's + and ⋯ offer for the same thing, from the same rules; none is the only way to do
// anything. Where the item has an address in the app, Open in New Tab ends the menu's first group, as the browser's own
// menu for a link would have offered it. An administrator's own items, which only the menus offer (admin spec 13), are a
// last group: Reindex on a document's, a selection of documents', a folder's and a matter's, and Manage in Admin on a
// matter's. Permissions… (user app gaps spec 9.6) is on one document's, a folder's and a matter's, never a search
// folder's or a Store's.

/**
 * A document's row: the toolbar's Open, Preview, Download (Download as ZIP for several) and Check Out (Check In and Release… instead, for the person's
 * own web check-out; Release… alone for one another of their computers holds; Unlock, or an administrator's Unlock… for
 * someone else's, for a lock), More's Rename, Move To…, Copy To…, Delete and Copy Link, and Favorites. With several
 * selected, Move To…, Copy To… and Delete are enabled, and Release… when they're all the person's own check-outs, as on the toolbar, and Unlock
 * when they're all locks the person may take off. For an administrator, Reindex, of the one document or all of them, by
 * doc #.
 */
export function DocumentMenuItems({ documents }: { documents: S['DocumentView'][] }) {
  const one = documents.length === 1 ? documents[0] : undefined
  const actions = useDocumentActions({ document: one, documents })
  // Only the menu offers these: Favorites is the details' star's change, with one document
  const favorite = favoriteAction(useFavorite(one && { docNumber: one.docNumber }))
  const reindex = useReindex(documents.length > 0 ? { kind: 'documents', docNumbers: documents.map((each) => each.docNumber) } : undefined)
  return (
    <>
      <ActionItem action={actions.open} />
      <ActionItem action={actions.preview} />
      <ActionItem action={newTabAction(one && docHref(one.docNumber))} />
      <MenuSeparator />
      <ActionItem action={actions.download} />
      {actions.checkIn || actions.release ? (
        <>
          <ActionItem action={actions.checkIn} />
          <ActionItem action={actions.release} />
        </>
      ) : (
        <ActionItem action={actions.unlock ?? actions.checkOut} />
      )}
      <MenuSeparator />
      <ActionItem action={actions.rename} />
      <ActionItem action={actions.move} />
      <ActionItem action={actions.copy} />
      <ActionItem action={actions.delete} />
      <MenuSeparator />
      <ActionItem action={actions.permissions} />
      <ActionItem action={actions.copyLink} />
      <ActionItem action={favorite} />
      <AdminItems actions={[reindex]} />
    </>
  )
}

/**
 * A folder's row or tree item: Open, New Folder where the toolbar offers it (mayMakeFolderIn: inside a matter, never in a
 * search folder), Rename, Move To…, Copy To… and Delete (each greyed out where the folder's `canRename`, `canMove` or
 * `canDelete` says no: folder rename spec 5.2, folders and Trash spec 7.5; Copy To… for a search folder), and Favorites, as its star does; for an administrator,
 * Reindex, of the folder and every folder in it, but for a search folder, which holds no documents of its own. `renameIn`
 * is where the field opens.
 */
export function FolderMenuItems({ folder, renameIn }: { folder: S['FolderView']; renameIn: RenamePlace }) {
  const navigate = useNavigate()
  const me = useMe()
  const organising = useOrganising()
  const favorite = useFavorite({ folderId: folder.id })
  const place = placeOf(folder)
  // Only a plain folder is reindexed as a folder: a search folder holds no documents of its own, and a Store or a matter's
  // own folder has its own menu (folderMenu). The API lists no folder alias or document shortcut, so no row is one.
  const reindex = useReindex(folder.kind === 'folder' ? { kind: 'folder', targetId: folder.id } : undefined)
  const permissions = usePermissionsAction(folder)
  return (
    <>
      <MenuItem id="open" icon="arrowRight" onAction={() => void navigate({ to: '/folders/$id', params: { id: String(folder.id) } })}>
        {t('details.open')}
      </MenuItem>
      <ActionItem action={newTabAction(folderHref(folder.id))} />
      <MenuSeparator />
      {mayMakeFolderIn(place, me.data?.admin) && (
        <MenuItem id="newFolder" icon="folderPlus" onAction={() => organising.askNewFolder(place)}>
          {t('newFolder.button')}
        </MenuItem>
      )}
      {/* Greyed out where the server says it can't be renamed: F2 says why */}
      <MenuItem id="rename" icon="edit" isDisabled={!folder.canRename} onAction={() => organising.startRename(`f${folder.id}`, renameIn)}>
        {t('rename.menu')}
      </MenuItem>
      <FolderChangeItems folder={folder} />
      <MenuSeparator />
      <ActionItem action={permissions} />
      <ActionItem action={favoriteAction(favorite)} />
      <AdminItems actions={[reindex]} />
    </>
  )
}

/**
 * Move To…, Copy To…, Download as ZIP and Delete for one folder, greyed out where its `canMove` and `canDelete` say no (folders
 * and Trash spec 7.5), Copy To… for a search folder, which can't be copied (user app gaps spec 7.4), and Download as ZIP
 * without the Export permission (spec 8.4): in its right-click menu, the tree's ⋯ and the open folder's heading ⋯, after
 * Rename. A matter's own folder has none of them but Download as ZIP, which its heading's ⋯ offers (ZipItem).
 */
export function FolderChangeItems({ folder }: { folder: S['FolderView'] }) {
  const organising = useOrganising()
  const items: OrganisingItems = { documents: [], folders: [movingFolder(folder)] }
  return (
    <>
      <MenuItem id="move" icon="folderSymlink" isDisabled={!folder.canMove} onAction={() => organising.askMove(items)}>
        {t('move.menu')}
      </MenuItem>
      <MenuItem id="copy" icon="copy" isDisabled={!anyCopyable(items)} onAction={() => organising.askCopy(items)}>
        {t('copy.to')}
      </MenuItem>
      <ZipItem items={items} />
      <MenuItem id="delete" icon="trash" isDisabled={!folder.canDelete} onAction={() => organising.askDelete(items)}>
        {t('delete.menu')}
      </MenuItem>
    </>
  )
}

/**
 * A selection of several with a folder in it: Move To…, Copy To… and Delete, which take folders and documents together, each
 * its own call (folders and Trash spec 7.5; user app gaps spec 7.4), and Download as ZIP, one archive of all of it (spec
 * 8.4). Move To…, Copy To… and Delete are there while anything in it can be moved, copied or deleted: a folder that can't is
 * said in Refusals while the rest is moved, copied or deleted.
 */
export function SelectionMenuItems({ items }: { items: OrganisingItems }) {
  const organising = useOrganising()
  return (
    <>
      <MenuItem id="move" icon="folderSymlink" isDisabled={!anyMovable(items)} onAction={() => organising.askMove(items)}>
        {t('move.menu')}
      </MenuItem>
      <MenuItem id="copy" icon="copy" isDisabled={!anyCopyable(items)} onAction={() => organising.askCopy(items)}>
        {t('copy.to')}
      </MenuItem>
      <ZipItem items={items} />
      <MenuItem id="delete" icon="trash" isDisabled={!anyDeletable(items)} onAction={() => organising.askDelete(items)}>
        {t('delete.menu')}
      </MenuItem>
    </>
  )
}

/**
 * Permissions… for a folder or a matter's own folder, after a separator, as the last group of a ⋯ that has no Favorites
 * (the tree's and the heading's); nothing for a folder the dialog doesn't take
 */
export function PermissionsItems({ folder }: { folder: { id: number; name: string; kind: S['FolderView']['kind'] } }) {
  const permissions = usePermissionsAction(folder)
  if (!permissions) return null
  return (
    <>
      <MenuSeparator />
      <ActionItem action={permissions} />
    </>
  )
}

/** Download as ZIP, of a folder or a selection, greyed out and named by why where it can't be (useZipAction) */
export function ZipItem({ items }: { items: OrganisingItems }) {
  return <ActionItem action={useZipAction(items)} />
}

/**
 * A matter (in My Matters, Recent Matters or a search's list): Open, Open in New Tab, Rename greyed out (a matter's own folder
 * takes the matter's name), Permissions… of its own folder (`name` titles the dialog), and Add to or Remove from My
 * Matters, as + and ⋯ do; for an administrator, Reindex, of the matter's workspace, and Manage in Admin, the matter's page in the Admin app (`matterId` is the matter's own id, not its
 * folder's), in a new tab, as Open in New Tab opens it. A matter's own folder whose answer names no matter (`matterId`
 * null) has the rest, and neither.
 */
export function MatterMenuItems({ folderId, matterId, name }: { folderId: number; matterId: number | null; name: string }) {
  const navigate = useNavigate()
  // Only decides what's offered: the Admin app asks the server again
  const admin = useMe().data?.admin === true
  const mine = useMyMatters()
  const change = useMyMattersChange()
  const kept = mine.data?.items.some((matter) => matter.folderId === folderId) === true
  const reindex = useReindex(matterId === null ? undefined : { kind: 'matter', targetId: matterId })
  const permissions = usePermissionsAction({ id: folderId, name, kind: 'matter' })
  const manage: LinkAction | undefined = admin && matterId !== null
    ? { id: 'manageInAdmin', label: t('menu.manageInAdmin'), icon: 'settings', isDisabled: false, href: adminMatterHref(matterId) }
    : undefined
  return (
    <>
      <MenuItem id="open" icon="arrowRight" onAction={() => void navigate({ to: '/folders/$id', params: { id: String(folderId) } })}>
        {t('details.open')}
      </MenuItem>
      <ActionItem action={newTabAction(folderHref(folderId))} />
      <MenuSeparator />
      {/* A matter's own folder takes the matter's name: Edit, on the matter's page in the Admin app (folder rename spec 5.2) */}
      <MenuItem id="rename" icon="edit" isDisabled>
        {t('rename.menu')}
      </MenuItem>
      <MenuSeparator />
      <ActionItem action={permissions} />
      <MenuItem id="myMatters" icon={kept ? 'minus' : 'plus'} isDisabled={!mine.isSuccess} onAction={() => void change(kept ? 'DELETE' : 'PUT', folderId)}>
        {kept ? t('myMatters.remove') : t('myMatters.addMenu')}
      </MenuItem>
      <AdminItems actions={[reindex, manage]} />
    </>
  )
}

/** A menu's last group, an administrator's own items, after a separator; nothing when none is offered */
function AdminItems({ actions }: { actions: (DocumentAction | LinkAction | undefined)[] }) {
  const offered = actions.filter((action) => action !== undefined)
  if (offered.length === 0) return null
  return (
    <>
      <MenuSeparator />
      {offered.map((action) => (
        <ActionItem key={action.id} action={action} />
      ))}
    </>
  )
}

/**
 * An item of My Favorites: Open, as its link does; Rename Favorite, as F2 does, and Use Original Name once it has a name of its
 * own; and Remove from Favorites (its star's change, which follows its state)
 */
export function FavoriteMenuItems({ favorite, onRename }: { favorite: S['FavoriteView']; onRename: () => void }) {
  const navigate = useNavigate()
  const item = favorite.item
  const star: Starred = item.type === 'document' ? { docNumber: item.docNumber } : { folderId: item.id }
  const bookmark = useFavorite(star)
  const original = useOriginalName(favorite)
  const open = () =>
    item.type === 'document' ? void navigate({ to: '/doc/$ref', params: { ref: String(item.docNumber) } }) : void navigate({ to: '/folders/$id', params: { id: String(item.id) } })
  return (
    <>
      <MenuItem id="open" icon="arrowRight" onAction={open}>
        {t('details.open')}
      </MenuItem>
      <ActionItem action={newTabAction(item.type === 'document' ? docHref(item.docNumber) : folderHref(item.id))} />
      <MenuSeparator />
      <MenuItem id="rename" icon="edit" isDisabled={original.isPending} onAction={onRename}>
        {t('favorites.rename')}
      </MenuItem>
      {hasOwnName(favorite) && (
        <MenuItem id="originalName" icon="restore" isDisabled={original.isPending} onAction={() => void original.put()}>
          {t('favorites.useOriginalName')}
        </MenuItem>
      )}
      <ActionItem action={favoriteAction(bookmark)} />
    </>
  )
}

/** Use Original Name: the favorite takes its item's name back, and follows it again */
function useOriginalName(favorite: S['FavoriteView']) {
  const api = useApi()
  const queryClient = useQueryClient()
  const key = ['favoriteName', favorite.id] as const
  const isPending = useIsMutating({ mutationKey: key }) > 0
  const mutation = useMutation({
    mutationKey: key,
    mutationFn: async () => {
      try {
        await renameFavorite(api, favorite.id, null)
      } catch (error) {
        toast(favoriteNameRefusal(error))
      } finally {
        await queryClient.invalidateQueries({ queryKey: keys.favorites })
      }
    },
  })
  return { isPending, put: () => mutation.mutateAsync() }
}

/** A folder of any kind: a matter's top level has the matter's menu, and a Store, which opens as no folder, has none */
export function folderMenu(folder: S['FolderView'], renameIn: RenamePlace) {
  if (folder.kind === 'store') return undefined
  if (folder.kind === 'matter') return <MatterMenuItems folderId={folder.id} matterId={folder.matter?.id ?? null} name={folder.name} />
  return <FolderMenuItems folder={folder} renameIn={renameIn} />
}
