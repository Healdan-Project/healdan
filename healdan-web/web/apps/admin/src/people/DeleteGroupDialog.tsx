// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { apiPath, type adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { plural, t } from '../strings'
import { groupChanged, groupKeys } from './groupQueries'
import styles from './People.module.css'

type A = adminComponents['schemas']

export interface DeleteGroupDialogProps {
  group: A['GroupDetail']
  /** It's deleted: where to go next is the caller's, which the group's page is forgotten after, so it isn't asked again */
  onDeleted?: () => Promise<void> | void
  onClose: () => void
}

/**
 * Delete (spec 8.7), from a group's page and its menu in the list: asks first, naming what it takes: its members' place in
 * it, the folders' permissions it gives, and that it can't be undone.
 */
export function DeleteGroupDialog({ group, onDeleted, onClose }: DeleteGroupDialogProps) {
  const api = useApi()
  const queryClient = useQueryClient()

  async function remove() {
    await api.send<void>('DELETE', apiPath`/v1/admin/groups/${group.id}`)
    toast(t('admin.deleteGroup.done', { name: group.name }))
    await onDeleted?.()
    queryClient.removeQueries({ queryKey: groupKeys.group(group.id) })
    // Its name was in the people's groups, the group menus and the folders' and Stores' access
    groupChanged(queryClient)
  }

  return (
    <Confirm title={t('admin.deleteGroup.title', { name: group.name })} confirm={t('admin.deleteGroup.confirm')} run={remove} onClose={onClose}>
      <p className={styles.line}>{group.members > 0 ? plural('admin.deleteGroup.members', group.members) : t('admin.deleteGroup.nobody')}</p>
      <p className={styles.line}>{group.folders > 0 ? plural('admin.deleteGroup.folders', group.folders) : t('admin.deleteGroup.noFolders')}</p>
      <p className={styles.line}>{t('admin.deleteGroup.final')}</p>
    </Confirm>
  )
}
