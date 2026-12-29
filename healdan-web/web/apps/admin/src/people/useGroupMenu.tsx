// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { apiPath, type adminComponents } from '@healdan/api'
import { MenuItem, MenuSeparator } from '@healdan/ui'
import { groupHref } from '../addresses'
import { OpenItem, useById, useReadAfresh, useRowDialog, type RowMenu } from '../lists/useRowMenu'
import { t } from '../strings'
import { DeleteGroupDialog } from './DeleteGroupDialog'
import { GroupDescriptionDialog, RenameGroupDialog } from './GroupDialogs'
import { groupKeys } from './groupQueries'
import { deleteRefusal, renameRefusal } from './groupText'

type A = adminComponents['schemas']
type Opened = { action: 'rename' | 'description'; group: A['Group'] } | { action: 'delete'; group: A['GroupDetail'] }

/**
 * A group's right-click menu in the list: Open, then its page's Rename, Edit Description and Delete, which asks first.
 * What the server would refuse is greyed out, as on its page, which says why.
 */
export function useGroupMenu(groups: readonly A['Group'][]): RowMenu {
  const byId = useById(groups)
  const readAfresh = useReadAfresh()
  const { dialog, open, openOnce, close } = useRowDialog<Opened>()
  return {
    contextMenu: {
      label: (key) => t('menu.for', { name: byId.get(key)?.name ?? '' }),
      items: (key) => {
        const group = byId.get(key)
        if (group === undefined) return undefined
        return (
          <>
            <OpenItem href={groupHref(group.id)} />
            <MenuSeparator />
            <MenuItem id="rename" icon="edit" isDisabled={renameRefusal(group) !== undefined} onAction={() => open({ action: 'rename', group })}>
              {t('admin.group.rename')}
            </MenuItem>
            <MenuItem id="description" icon="fileDescription" onAction={() => open({ action: 'description', group })}>
              {t('admin.group.editDescription')}
            </MenuItem>
            <MenuSeparator />
            {/* Read first: a row doesn't say how many folders give it a permission, which the question does */}
            <MenuItem
              id="delete"
              icon="trash"
              isDisabled={group.fixed || deleteRefusal(group) !== undefined}
              onAction={() => openOnce(async () => ({ action: 'delete', group: await readAfresh<A['GroupDetail']>(groupKeys.group(group.id), apiPath`/v1/admin/groups/${group.id}`) }))}
            >
              {t('admin.group.delete')}
            </MenuItem>
          </>
        )
      },
    },
    dialogs: (
      <>
        {dialog?.action === 'rename' && <RenameGroupDialog group={dialog.group} onClose={close} />}
        {dialog?.action === 'description' && <GroupDescriptionDialog group={dialog.group} onClose={close} />}
        {dialog?.action === 'delete' && <DeleteGroupDialog group={dialog.group} onClose={close} />}
      </>
    ),
  }
}
