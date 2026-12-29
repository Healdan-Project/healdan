// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef, useState } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { MenuItem, MenuSeparator, toast } from '@healdan/ui'
import { userHref } from '../addresses'
import { OpenItem, useById, useReadAfresh, useRowDialog, type RowMenu } from '../lists/useRowMenu'
import { providerName } from '../signin/text'
import { UnlinkDialog } from '../signin/UnlinkDialog'
import { t } from '../strings'
import { useRefusalFor } from '../strings/refusals'
import { DisableUserDialog, SignOutUserDialog, useRestoreAccess } from './AccountQuestions'
import { DeleteUserDialog } from './DeleteUserDialog'
import { EditUserDialog } from './EditUserDialog'
import { peopleKeys, useUser } from './queries'
import { ResetPasswordDialog } from './ResetPasswordDialog'
import { providerOf } from './text'

type A = adminComponents['schemas']
type Opened = { action: 'edit' | 'reset' | 'signOut' | 'disable' | 'delete'; person: A['User'] } | { action: 'unlink'; person: A['User']; provider: A['ProviderBrief'] }

/** Delete, on the person as they're read again while it's open: a refusal may ask for a new owner for matters the menu's read didn't know of */
function DeletePerson({ person, onClose }: { person: A['User']; onClose: () => void }) {
  const asked = useUser(person.id)
  return <DeleteUserDialog person={asked.data ?? person} onDeleted={onClose} onClose={onClose} />
}

/**
 * A person's right-click menu in the Users list: Open, then what their page offers, as it offers it: Edit, Reset Password
 * or Unlink, Sign Out Everywhere, Clear Sign-In Block while blocked, and Disable, or Enable and Delete… while disabled.
 * Unlink, Sign Out Everywhere and Disable ask first, and Delete asks for the username. The person is read as the menu
 * opens, as a row doesn't say what the server would refuse: until then everything but Open is greyed out, and so is an
 * action it would refuse from then on, as on their page, which says why.
 */
export function useUserMenu(users: readonly A['UserRow'][]): RowMenu {
  const byId = useById(users)
  const readAfresh = useReadAfresh()
  const refusalFor = useRefusalFor()
  const restoreAccess = useRestoreAccess()
  const { dialog, open, close } = useRowDialog<Opened>()
  const [read, setRead] = useState<A['User']>()
  // The menu last opened, so an answer for an earlier one, or once the list has gone, is dropped
  const asked = useRef(0)
  useEffect(
    () => () => {
      asked.current += 1
    },
    [],
  )

  function readPerson(id: number) {
    const mine = ++asked.current
    setRead(undefined)
    readAfresh<A['User']>(peopleKeys.user(id), apiPath`/v1/admin/users/${id}`).then(
      (person) => mine === asked.current && setRead(person),
      (error: unknown) => mine === asked.current && toast(refusalFor(error)),
    )
  }

  /** Enable and Clear Sign-In Block, which go at once; a refusal is a toast, as the row has nowhere to say it */
  function restore(id: number, action: 'enable' | 'clear-block') {
    restoreAccess(id, action).catch((error: unknown) => toast(refusalFor(error)))
  }

  return {
    contextMenu: {
      label: (key) => t('menu.for', { name: byId.get(key)?.name ?? '' }),
      onOpen: (key) => {
        const row = byId.get(key)
        if (row !== undefined) readPerson(row.id)
      },
      items: (key) => {
        const row = byId.get(key)
        if (row === undefined) return undefined
        const person = read?.id === row.id ? read : undefined
        const { status } = person ?? row
        const provider = providerOf(person ?? row)
        const show = (action: Exclude<Opened['action'], 'unlink'>) => () => {
          if (person !== undefined) open({ action, person })
        }
        const refused = (action: 'resetPassword' | 'enable' | 'disable' | 'delete') => person === undefined || person.refusals[action] !== null
        return (
          <>
            <OpenItem href={userHref(row.id)} />
            <MenuSeparator />
            <MenuItem id="edit" icon="pencil" isDisabled={person === undefined} onAction={show('edit')}>
              {t('admin.user.edit')}
            </MenuItem>
            {provider === undefined ? (
              <MenuItem id="reset" icon="key" isDisabled={refused('resetPassword')} onAction={show('reset')}>
                {t('admin.user.resetPassword')}
              </MenuItem>
            ) : (
              <MenuItem id="unlink" icon="unlink" isDisabled={person === undefined} onAction={() => person !== undefined && open({ action: 'unlink', person, provider })}>
                {t('admin.user.unlink', { provider: providerName(provider.label) })}
              </MenuItem>
            )}
            <MenuItem id="signOut" icon="logout" isDisabled={person === undefined} onAction={show('signOut')}>
              {t('admin.user.signOut')}
            </MenuItem>
            {status === 'blocked' && (
              <MenuItem id="clearBlock" icon="lockOpen" isDisabled={person === undefined} onAction={() => restore(row.id, 'clear-block')}>
                {t('admin.user.clearBlock')}
              </MenuItem>
            )}
            <MenuSeparator />
            {status === 'disabled' ? (
              <>
                <MenuItem id="enable" icon="userCheck" isDisabled={refused('enable')} onAction={() => restore(row.id, 'enable')}>
                  {t('admin.user.enable')}
                </MenuItem>
                <MenuItem id="delete" icon="trash" isDisabled={refused('delete')} onAction={show('delete')}>
                  {t('admin.user.delete')}
                </MenuItem>
              </>
            ) : (
              <MenuItem id="disable" icon="userOff" isDisabled={refused('disable')} onAction={show('disable')}>
                {t('admin.user.disable')}
              </MenuItem>
            )}
          </>
        )
      },
    },
    dialogs: (
      <>
        {dialog?.action === 'edit' && <EditUserDialog person={dialog.person} onClose={close} />}
        {dialog?.action === 'reset' && <ResetPasswordDialog person={dialog.person} onClose={close} />}
        {dialog?.action === 'unlink' && (
          <UnlinkDialog
            person={{ id: dialog.person.id, name: dialog.person.name, email: dialog.person.email, devices: dialog.person.devices }}
            provider={dialog.provider}
            onDone={close}
          />
        )}
        {dialog?.action === 'signOut' && <SignOutUserDialog person={dialog.person} onClose={close} />}
        {dialog?.action === 'disable' && <DisableUserDialog person={dialog.person} onClose={close} />}
        {dialog?.action === 'delete' && <DeletePerson person={dialog.person} onClose={close} />}
      </>
    ),
  }
}
