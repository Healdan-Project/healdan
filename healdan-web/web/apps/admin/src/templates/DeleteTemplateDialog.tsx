// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { apiPath, type adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { plural, t } from '../strings'
import { workspaceKeys } from '../workspace/queries'
import page from '../matters/MatterPage.module.css'

type A = adminComponents['schemas']

export interface DeleteTemplateDialogProps {
  template: A['TemplateInfo']
  /** It's in the Trash: where to go next is the caller's, which the template's page is forgotten after, so it isn't asked again */
  onDeleted?: () => Promise<void> | void
  onClose: () => void
}

/**
 * Delete (spec 8.5), from a template's page and its menu in the list: asks first, naming what it holds, that matters
 * already made from it stay as they are, and where it's restored.
 */
export function DeleteTemplateDialog({ template, onDeleted, onClose }: DeleteTemplateDialogProps) {
  const api = useApi()
  const queryClient = useQueryClient()

  async function remove() {
    // The User app's Trash won't restore it (it restores into a Store only, and answers a template 409 place-gone), but
    // Workspace Templates' Deleted tab does, whose list is read again with the templates' key below
    await api.send<A['DeletedFolder']>('DELETE', apiPath`/v1/admin/templates/${template.id}`)
    toast(t('admin.deleteTemplate.done', { name: template.name }))
    await onDeleted?.()
    queryClient.removeQueries({ queryKey: workspaceKeys.template(template.id) })
    void queryClient.invalidateQueries({ queryKey: workspaceKeys.templates })
  }

  return (
    <Confirm title={t('admin.deleteTemplate.title', { name: template.name })} confirm={t('admin.deleteTemplate.confirm')} run={remove} onClose={onClose}>
      {template.folders > 0 && <p className={page.line}>{t('admin.deleteTemplate.holds', { folders: plural('folders', template.folders) })}</p>}
      <p className={page.line}>{t('admin.deleteTemplate.unchanged')}</p>
      {/* The Trash's Restore offers no folder of the Templates Store, but the list's Deleted tab restores it there */}
      <p className={page.line}>{t('admin.deleteTemplate.trash')}</p>
    </Confirm>
  )
}
