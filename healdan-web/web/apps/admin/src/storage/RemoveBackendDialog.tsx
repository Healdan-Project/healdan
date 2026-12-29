// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, Dialog, DialogButtons, toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { plural, t } from '../strings'
import { backendsChanged, storageKeys } from './queries'
import clientStyles from '../clients/Clients.module.css'
import styles from './Storage.module.css'

type A = adminComponents['schemas']

export interface RemoveBackendDialogProps {
  backend: A['Backend']
  /** It's removed: where to go next is the caller's, which the backend's page is forgotten after, so it isn't asked again */
  onRemoved?: () => Promise<void> | void
  onClose: () => void
}

/**
 * Remove (spec 7.2), from a backend's page and its menu in the list: asks first; while something keeps the backend, says
 * what and how to free it instead, with no Remove (P3-R38).
 */
export function RemoveBackendDialog({ backend, onRemoved, onClose }: RemoveBackendDialogProps) {
  const api = useApi()
  const queryClient = useQueryClient()

  async function remove() {
    await api.send<void>('DELETE', apiPath`/v1/admin/backends/${backend.id}`)
    toast(t('admin.removeBackend.done', { name: backend.name }))
    await onRemoved?.()
    queryClient.removeQueries({ queryKey: storageKeys.backend(backend.id) })
    backendsChanged(queryClient)
  }

  if (kept(backend)) return <RemoveKept backend={backend} onClose={onClose} />
  return (
    <Confirm title={t('admin.removeBackend.title', { name: backend.name })} confirm={t('admin.removeBackend.confirm')} run={remove} onClose={onClose}>
      <p className={styles.line}>{t('admin.removeBackend.only')}</p>
      <p className={styles.line}>{t('admin.removeBackend.place')}</p>
      {backend.encrypted && <p className={styles.line}>{t('admin.removeBackend.key')}</p>}
    </Confirm>
  )
}

/**
 * Whether something keeps the backend, so Remove would be refused: a Store that keeps its files on it, live or in the Trash
 * (whose restore needs them), or a file recorded or a copy held there. The server's refusal still answers a race, and a
 * backend still being added.
 */
function kept(backend: A['Backend']): boolean {
  return backend.stores.length > 0 || backend.storesInTrash.length > 0 || backend.inUse
}

/** Remove, while something keeps the backend: each thing that does and the way to free it, with no Remove to press */
function RemoveKept({ backend, onClose }: { backend: A['Backend']; onClose: () => void }) {
  const describedBy = useId()
  return (
    <Dialog title={t('admin.removeBackend.keptTitle', { name: backend.name })} isOpen aria-describedby={describedBy} onOpenChange={(isOpen) => !isOpen && onClose()}>
      {(close) => (
        <div className={clientStyles.form}>
          <div id={describedBy} className={clientStyles.form}>
            {backend.stores.length > 0 && <Names lead={plural('admin.removeBackend.stores', backend.stores.length)} names={backend.stores} />}
            {backend.storesInTrash.length > 0 && <Names lead={plural('admin.removeBackend.storesInTrash', backend.storesInTrash.length)} names={backend.storesInTrash} />}
            {backend.inUse && <p className={styles.line}>{t('admin.removeBackend.inUse')}</p>}
          </div>
          <DialogButtons>
            <Button variant="default" onPress={close}>
              {t('admin.removeBackend.close')}
            </Button>
          </DialogButtons>
        </div>
      )}
    </Dialog>
  )
}

/** A sentence, then the Stores it names, each drawn as text */
function Names({ lead, names }: { lead: string; names: string[] }) {
  return (
    <div>
      <p className={styles.line}>{lead}</p>
      <ul className={styles.names}>
        {/* Two Stores in the Trash can share a name, so by place */}
        {names.map((name, index) => (
          <li key={index}>{name}</li>
        ))}
      </ul>
    </div>
  )
}
