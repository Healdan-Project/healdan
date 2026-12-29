// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { MenuItem, MenuSeparator } from '@healdan/ui'
import { clientHref } from '../addresses'
import { OpenItem, useById, useRowDialog, type RowMenu } from '../lists/useRowMenu'
import { NewMatterDialog } from '../matters/NewMatterDialog'
import { t } from '../strings'
import { ClientDialog } from './ClientDialog'

type A = adminComponents['schemas']

/** A client's right-click menu in the Clients list: Open, then its page's Rename and New Matter, set to it */
export function useClientMenu(clients: readonly A['Client'][]): RowMenu {
  const byId = useById(clients)
  const { dialog, open, close } = useRowDialog<{ action: 'rename' | 'matter'; client: A['ClientBrief'] }>()
  return {
    contextMenu: {
      label: (key) => t('menu.for', { name: byId.get(key)?.name ?? '' }),
      items: (key) => {
        const row = byId.get(key)
        if (row === undefined) return undefined
        const client = { id: row.id, number: row.number, name: row.name }
        return (
          <>
            <OpenItem href={clientHref(client.id)} />
            <MenuSeparator />
            <MenuItem id="rename" icon="pencil" onAction={() => open({ action: 'rename', client })}>
              {t('admin.client.rename')}
            </MenuItem>
            <MenuItem id="matter" icon="plus" onAction={() => open({ action: 'matter', client })}>
              {t('admin.matters.new')}
            </MenuItem>
          </>
        )
      },
    },
    dialogs: (
      <>
        {dialog?.action === 'rename' && <ClientDialog client={dialog.client} onClose={close} />}
        {dialog?.action === 'matter' && <NewMatterDialog client={dialog.client} onClose={close} />}
      </>
    ),
  }
}
