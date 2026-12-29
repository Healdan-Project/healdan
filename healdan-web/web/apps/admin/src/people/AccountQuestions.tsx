// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { useApi, useMe } from '@healdan/shell'
import { toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { plural, t } from '../strings'
import { peopleChanged, personChanged } from './queries'
import styles from './People.module.css'

type A = adminComponents['schemas']

export interface AccountQuestionProps {
  person: A['User']
  onClose: () => void
}

/** Disable (spec 8.7), from a person's page and their menu in the list: asks first, naming the devices it signs out */
export function DisableUserDialog({ person, onClose }: AccountQuestionProps) {
  const api = useApi()
  const queryClient = useQueryClient()

  async function disable() {
    const saved = await api.send<A['User']>('POST', apiPath`/v1/admin/users/${person.id}/disable`)
    // The devices it signed out
    peopleChanged(queryClient, saved, { devices: true })
    toast(t('admin.disableUser.done', { name: saved.name }))
  }

  return (
    <Confirm title={t('admin.disableUser.title', { name: person.name })} confirm={t('admin.disableUser.confirm')} run={disable} onClose={onClose}>
      <p className={styles.line}>{t('admin.disableUser.line')}</p>
      <p className={styles.line}>{person.devices > 0 ? plural('admin.disableUser.devices', person.devices) : t('admin.disableUser.noDevices')}</p>
    </Confirm>
  )
}

/** Sign Out Everywhere (spec 8.7), from a person's page and their menu in the list: asks first, saying when it's the caller too */
export function SignOutUserDialog({ person, onClose }: AccountQuestionProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const own = useMe().data?.id === person.id

  async function signOut() {
    const out = await api.send<A['SignedOut']>('POST', apiPath`/v1/admin/users/${person.id}/sign-out`)
    toast(
      out.sessions === 0 && out.devices === 0
        ? t('admin.signOutUser.nothing', { name: person.name })
        : t('admin.signOutUser.done', { name: person.name, sessions: plural('admin.signOutUser.sessions', out.sessions), devices: plural('admin.signOutUser.devices', out.devices) }),
    )
    // Signed out here too, when it was the caller's own: the next request is a 401, which signs the app out
    personChanged(queryClient, person.id, { devices: true })
  }

  return (
    <Confirm title={t('admin.signOutUser.title', { name: person.name })} confirm={t('admin.signOutUser.confirm')} run={signOut} onClose={onClose}>
      <p className={styles.line}>{t('admin.signOutUser.line')}</p>
      {own && <p className={styles.line}>{t('admin.signOutUser.yourself')}</p>}
    </Confirm>
  )
}

/** Enable and Clear Sign-In Block: nothing is taken away, so nothing is asked. What the server refuses is thrown. */
export function useRestoreAccess(): (id: number, action: 'enable' | 'clear-block') => Promise<void> {
  const api = useApi()
  const queryClient = useQueryClient()
  return useCallback(
    async (id, action) => {
      const saved = await api.send<A['User']>('POST', action === 'enable' ? apiPath`/v1/admin/users/${id}/enable` : apiPath`/v1/admin/users/${id}/clear-block`)
      peopleChanged(queryClient, saved)
      toast(t(action === 'enable' ? 'admin.user.enabled' : 'admin.user.blockCleared', { name: saved.name }))
    },
    [api, queryClient],
  )
}
