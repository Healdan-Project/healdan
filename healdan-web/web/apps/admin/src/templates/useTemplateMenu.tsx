// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { apiPath, type adminComponents } from '@healdan/api'
import { MenuItem, MenuSeparator } from '@healdan/ui'
import { templateHref } from '../addresses'
import { OpenItem, useById, useReadAfresh, useRowDialog, type RowMenu } from '../lists/useRowMenu'
import { t } from '../strings'
import { workspaceKeys } from '../workspace/queries'
import { DeleteTemplateDialog } from './DeleteTemplateDialog'
import { TemplateDialog } from './TemplateDialog'

type A = adminComponents['schemas']

/** A workspace template's right-click menu in the list: Open, then its page's Rename and Delete, which asks first */
export function useTemplateMenu(templates: readonly A['TemplateInfo'][]): RowMenu {
  const byId = useById(templates)
  const readAfresh = useReadAfresh()
  const { dialog, open, openOnce, close } = useRowDialog<{ action: 'rename' | 'delete'; template: A['TemplateInfo'] }>()
  return {
    contextMenu: {
      label: (key) => t('menu.for', { name: byId.get(key)?.name ?? '' }),
      items: (key) => {
        const template = byId.get(key)
        if (template === undefined) return undefined
        return (
          <>
            <OpenItem href={templateHref(template.id)} />
            <MenuSeparator />
            <MenuItem id="rename" icon="pencil" onAction={() => open({ action: 'rename', template })}>
              {t('admin.template.rename')}
            </MenuItem>
            <MenuSeparator />
            {/* Read first, so the question counts the folders in it now */}
            <MenuItem
              id="delete"
              icon="trash"
              onAction={() =>
                openOnce(async () => ({ action: 'delete', template: await readAfresh<A['TemplateInfo']>(workspaceKeys.template(template.id), apiPath`/v1/admin/templates/${template.id}`) }))
              }
            >
              {t('admin.template.delete')}
            </MenuItem>
          </>
        )
      },
    },
    dialogs: (
      <>
        {dialog?.action === 'rename' && <TemplateDialog template={dialog.template} onClose={close} />}
        {dialog?.action === 'delete' && <DeleteTemplateDialog template={dialog.template} onClose={close} />}
      </>
    ),
  }
}
