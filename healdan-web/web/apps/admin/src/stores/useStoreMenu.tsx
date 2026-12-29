// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { apiPath, type adminComponents } from '@healdan/api'
import { MenuItem, MenuSeparator } from '@healdan/ui'
import { storeHref } from '../addresses'
import { OpenItem, useById, useReadAfresh, useRowDialog, type RowMenu } from '../lists/useRowMenu'
import { NewMatterDialog } from '../matters/NewMatterDialog'
import { SwitchBackendDialog } from '../storage/SwitchBackendDialog'
import { t } from '../strings'
import { DeleteStoreDialog } from './DeleteStoreDialog'
import { storeKeys } from './queries'
import { RenameStoreDialog } from './RenameStoreDialog'

type A = adminComponents['schemas']

/**
 * A Store's right-click menu in the list: Open, then its page's Rename, Change Backend (on a server that uses storage
 * backends), New Matter, set to it, and Delete, which asks first, naming the matters it takes.
 */
export function useStoreMenu(stores: readonly A['StoreInfo'][]): RowMenu {
  const byId = useById(stores)
  const readAfresh = useReadAfresh()
  const { dialog, open, openOnce, close } = useRowDialog<{ action: 'rename' | 'backend' | 'matter' | 'delete'; store: A['StoreInfo'] }>()
  return {
    contextMenu: {
      label: (key) => t('menu.for', { name: byId.get(key)?.name ?? '' }),
      items: (key) => {
        const store = byId.get(key)
        if (store === undefined) return undefined
        return (
          <>
            <OpenItem href={storeHref(store.id)} />
            <MenuSeparator />
            <MenuItem id="rename" icon="pencil" onAction={() => open({ action: 'rename', store })}>
              {t('admin.store.rename')}
            </MenuItem>
            {store.backend !== null && (
              <MenuItem id="backend" icon="database" onAction={() => open({ action: 'backend', store })}>
                {t('admin.store.changeBackend')}
              </MenuItem>
            )}
            <MenuItem id="matter" icon="plus" onAction={() => open({ action: 'matter', store })}>
              {t('admin.matters.new')}
            </MenuItem>
            <MenuSeparator />
            {/* Read first, so the question counts the matters in it now */}
            <MenuItem
              id="delete"
              icon="trash"
              onAction={() => openOnce(async () => ({ action: 'delete', store: await readAfresh<A['StoreInfo']>(storeKeys.store(store.id), apiPath`/v1/admin/stores/${store.id}`) }))}
            >
              {t('admin.store.delete')}
            </MenuItem>
          </>
        )
      },
    },
    dialogs: (
      <>
        {dialog?.action === 'rename' && <RenameStoreDialog store={dialog.store} onClose={close} />}
        {dialog?.action === 'backend' && dialog.store.backend !== null && <SwitchBackendDialog store={dialog.store} current={dialog.store.backend} onClose={close} />}
        {dialog?.action === 'matter' && <NewMatterDialog storeId={dialog.store.id} onClose={close} />}
        {dialog?.action === 'delete' && <DeleteStoreDialog store={dialog.store} onClose={close} />}
      </>
    ),
  }
}
