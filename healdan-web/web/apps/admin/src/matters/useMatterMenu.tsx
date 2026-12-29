// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { apiPath, type adminComponents } from '@healdan/api'
import { MenuItem, MenuSeparator } from '@healdan/ui'
import { matterHref, reindexHref, userAppFolderHref } from '../addresses'
import { useFollow } from '../frame/ServerLink'
import { OpenItem, useById, useReadAfresh, useRowDialog, type RowMenu } from '../lists/useRowMenu'
import { t } from '../strings'
import { workspaceKeys } from '../workspace/queries'
import { DeleteMatterDialog } from './DeleteMatterDialog'
import { EditMatterDialog } from './EditMatterDialog'
import { MoveMatterDialog } from './MoveMatterDialog'

type A = adminComponents['schemas']
type Opened = { action: 'edit'; matter: A['Matter'] } | { action: 'move' | 'delete'; matter: A['MatterRow'] }

/**
 * A matter's right-click menu, in the Matters list and in a client's and a Store's: Open and Open in Healdan, then its
 * page's Edit, Move to Another Store, Reindex and Delete, which asks first, naming what the matter holds.
 */
export function useMatterMenu(matters: readonly A['MatterRow'][]): RowMenu {
  const byId = useById(matters)
  const follow = useFollow()
  const readAfresh = useReadAfresh()
  const { dialog, open, openOnce, close } = useRowDialog<Opened>()
  return {
    contextMenu: {
      label: (key) => {
        const matter = byId.get(key)
        return t('menu.for', { name: matter === undefined ? '' : t('matter.label', { number: matter.number, name: matter.name }) })
      },
      items: (key) => {
        const matter = byId.get(key)
        if (matter === undefined) return undefined
        return (
          <>
            <OpenItem href={matterHref(matter.id)} />
            <MenuItem id="healdan" icon="arrowUpRight" href={userAppFolderHref(matter.folderId)}>
              {t('admin.matter.open')}
            </MenuItem>
            <MenuSeparator />
            {/* Read first: a row has no description, which Edit would show as blank */}
            <MenuItem
              id="edit"
              icon="pencil"
              onAction={() => openOnce(async () => ({ action: 'edit', matter: await readAfresh<A['Matter']>(workspaceKeys.matter(matter.id), apiPath`/v1/admin/matters/${matter.id}`) }))}
            >
              {t('admin.matter.edit')}
            </MenuItem>
            <MenuItem id="move" icon="folderSymlink" onAction={() => open({ action: 'move', matter })}>
              {t('admin.matter.move')}
            </MenuItem>
            <MenuItem id="reindex" icon="fileSearch" onAction={() => follow(reindexHref('matter', matter.id))}>
              {t('admin.matter.reindex')}
            </MenuItem>
            <MenuSeparator />
            <MenuItem id="delete" icon="trash" onAction={() => open({ action: 'delete', matter })}>
              {t('admin.matter.delete')}
            </MenuItem>
          </>
        )
      },
    },
    dialogs: (
      <>
        {dialog?.action === 'edit' && <EditMatterDialog matter={dialog.matter} onClose={close} />}
        {dialog?.action === 'move' && <MoveMatterDialog matter={dialog.matter} onClose={close} />}
        {dialog?.action === 'delete' && <DeleteMatterDialog matter={dialog.matter} onClose={close} />}
      </>
    ),
  }
}
