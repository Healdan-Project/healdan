// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { apiPath, type components } from '@healdan/api'
import { IconButton, t, toast } from '@healdan/ui'
import { useMessageFor } from '../frame/messages'
import { shellKeys, useMyMatters } from '../queries'
import { useApi } from '../services'

type S = components['schemas']

/**
 * A change to My Matters (`PUT` adds the matter, `DELETE` takes it out), then the list asked again; a refusal is said in a
 * toast. The User app's left pane's + and ⋯ and a matter's right-click menu make it, and the helper's Save page's +.
 */
export function useMyMattersChange() {
  const api = useApi()
  const queryClient = useQueryClient()
  const messageFor = useMessageFor()
  return async (method: 'PUT' | 'DELETE', folderId: number) => {
    try {
      await api.send(method, apiPath`/v1/me/matters/${folderId}`)
      // Recent Clients are those of recent matters and My Matters
      await Promise.all([queryClient.invalidateQueries({ queryKey: shellKeys.myMatters }), queryClient.invalidateQueries({ queryKey: shellKeys.recentClients })])
    } catch (error) {
      toast(messageFor(error))
    }
  }
}

/**
 * My Matters' "+", for `PlacesNav`'s `myMattersAction`: it adds the folder's matter, when the folder is in one that isn't
 * in My Matters yet; nothing otherwise, or while My Matters isn't known. The User app gives it the open folder, the
 * helper's Save page the folder it saves into, else the one shown.
 */
export function useAddMatterAction(here: S['FolderView'] | null | undefined): ReactNode {
  const mine = useMyMatters()
  const change = useMyMattersChange()
  const workspace = here?.path.find((step) => step.kind === 'matter')?.id
  const kept = mine.isSuccess && (mine.data?.items ?? []).some((matter) => matter.folderId === workspace)
  return workspace !== undefined && mine.isSuccess && !kept ? (
    <IconButton variant="quiet" size="small" icon="plus" label={t('myMatters.add')} onPress={() => void change('PUT', workspace)} />
  ) : undefined
}
