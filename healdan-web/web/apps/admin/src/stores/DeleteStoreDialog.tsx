// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { apiPath, type adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { t } from '../strings'
import { storeKeys, storesChanged } from './queries'
import { mattersInSentence, ORIGINAL_BACKEND_ID } from './text'
import page from '../matters/MatterPage.module.css'

type A = adminComponents['schemas']

export interface DeleteStoreDialogProps {
  store: A['StoreInfo']
  /** It's in the Trash: where to go next is the caller's, which the Store's page is forgotten after, so it isn't asked again */
  onDeleted?: () => Promise<void> | void
  onClose: () => void
}

/**
 * Delete (spec 8.6), from a Store's page and its menu in the list: asks first, naming the matters it takes, where it's
 * restored, and the backend that's kept for it meanwhile.
 */
export function DeleteStoreDialog({ store, onDeleted, onClose }: DeleteStoreDialogProps) {
  const api = useApi()
  const queryClient = useQueryClient()

  async function remove() {
    await api.send<A['DeletedFolder']>('DELETE', apiPath`/v1/admin/stores/${store.id}`)
    toast(t('admin.deleteStore.done', { name: store.name }))
    await onDeleted?.()
    queryClient.removeQueries({ queryKey: storeKeys.store(store.id) })
    storesChanged(queryClient, undefined, { matters: true })
  }

  return (
    <Confirm title={t('admin.deleteStore.title', { name: store.name })} confirm={t('admin.deleteStore.confirm')} run={remove} onClose={onClose}>
      <p className={page.line}>
        {store.matters > 0 ? t('admin.deleteStore.holds', { name: store.name, count: mattersInSentence(store.matters) }) : t('admin.deleteStore.empty', { name: store.name })}
      </p>
      <p className={page.line}>{t('admin.deleteStore.restore')}</p>
      {/* Its files stay where they are for its restore, so that backend is kept until it's restored and moved (P3-R38) */}
      {store.backend !== null && store.backend.id !== ORIGINAL_BACKEND_ID && <p className={page.line}>{t('admin.deleteStore.backend', { backend: store.backend.name })}</p>}
    </Confirm>
  )
}
