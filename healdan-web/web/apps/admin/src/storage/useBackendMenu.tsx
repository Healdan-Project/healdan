// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useRef, useState } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { MenuItem, MenuSeparator } from '@healdan/ui'
import { backendHref } from '../addresses'
import { OpenItem, useById, useReadAfresh, useRowDialog, type RowMenu } from '../lists/useRowMenu'
import { t } from '../strings'
import { BackendDialog } from './BackendDialog'
import { TestBackendDialog, useBackendTest, type Tested } from './BackendTest'
import { storageKeys } from './queries'
import { RemoveBackendDialog } from './RemoveBackendDialog'

type A = adminComponents['schemas']

/**
 * A backend's right-click menu in the list: Open, then its page's Test, whose answer is a dialog, Edit, and Remove, which
 * asks first, or says what keeps the backend; never on Original. Its recovery key's actions stay on its page.
 */
export function useBackendMenu(backends: readonly A['Backend'][]): RowMenu {
  const byId = useById(backends)
  const readAfresh = useReadAfresh()
  const testBackend = useBackendTest()
  const { dialog, open, openOnce, close } = useRowDialog<{ action: 'test' | 'edit' | 'remove'; backend: A['Backend'] }>()
  const [tested, setTested] = useState<Tested>()
  // Each Test's own number, so one whose dialog was closed says nothing in the next one's
  const asked = useRef(0)

  function test(backend: A['Backend']) {
    const mine = ++asked.current
    const say = (answer: Tested) => {
      if (mine === asked.current) setTested(answer)
    }
    setTested(undefined)
    open({ action: 'test', backend })
    testBackend(backend.id).then(
      (problems) => say({ problems }),
      (failure: unknown) => say({ failure }),
    )
  }

  /** Reads the backend first, so the form holds its settings, and the question what keeps it, as they are now */
  const openRead = (action: 'edit' | 'remove', id: number) =>
    openOnce(async () => ({ action, backend: await readAfresh<A['Backend']>(storageKeys.backend(id), apiPath`/v1/admin/backends/${id}`) }))

  return {
    contextMenu: {
      label: (key) => t('menu.for', { name: byId.get(key)?.name ?? '' }),
      items: (key) => {
        const backend = byId.get(key)
        if (backend === undefined) return undefined
        return (
          <>
            <OpenItem href={backendHref(backend.id)} />
            <MenuSeparator />
            <MenuItem id="test" icon="plugConnected" onAction={() => test(backend)}>
              {t('admin.backend.test')}
            </MenuItem>
            <MenuItem id="edit" icon="pencil" onAction={() => openRead('edit', backend.id)}>
              {t('admin.backend.edit')}
            </MenuItem>
            {!backend.original && (
              <>
                <MenuSeparator />
                <MenuItem id="remove" icon="trash" onAction={() => openRead('remove', backend.id)}>
                  {t('admin.backend.remove')}
                </MenuItem>
              </>
            )}
          </>
        )
      },
    },
    dialogs: (
      <>
        {dialog?.action === 'test' && <TestBackendDialog name={dialog.backend.name} tested={tested} onClose={close} />}
        {dialog?.action === 'edit' && <BackendDialog backend={dialog.backend} onClose={close} />}
        {dialog?.action === 'remove' && <RemoveBackendDialog backend={dialog.backend} onClose={close} />}
      </>
    ),
  }
}
