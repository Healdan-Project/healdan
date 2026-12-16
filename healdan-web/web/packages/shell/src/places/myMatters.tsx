// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useRef, type ReactNode } from 'react'
import { apiPath, type components } from '@healdan/api'
import { IconButton, t, toast } from '@healdan/ui'
import { useMessageFor } from '../frame/messages'
import { shellKeys, useMyMatters } from '../queries'
import { useApi } from '../services'

type S = components['schemas']

/** What marks a change to My Matters while it runs, so a page can wait for it before it closes */
const changeKey = ['myMatters', 'change'] as const

/**
 * A change to My Matters (`PUT` adds the matter, `DELETE` takes it out), then the list asked again; a refusal is said in a
 * toast. The User app's left pane's + and ⋯ and a matter's right-click menu make it, and the helper's Save page's +.
 */
export function useMyMattersChange() {
  const api = useApi()
  const queryClient = useQueryClient()
  const messageFor = useMessageFor()
  const { mutateAsync } = useMutation({
    mutationKey: changeKey,
    mutationFn: ({ method, folderId }: { method: 'PUT' | 'DELETE'; folderId: number }) => api.send(method, apiPath`/v1/me/matters/${folderId}`),
  })
  return async (method: 'PUT' | 'DELETE', folderId: number) => {
    try {
      await mutateAsync({ method, folderId })
      // Recent Clients are those of recent matters and My Matters
      await Promise.all([queryClient.invalidateQueries({ queryKey: shellKeys.myMatters }), queryClient.invalidateQueries({ queryKey: shellKeys.recentClients })])
    } catch (error) {
      toast(messageFor(error))
    }
  }
}

/**
 * Null when no change to My Matters is on its way, else what settles once none is: the helper's Save page answers only
 * then, as its answer ends the session and closes the window, which would refuse or cut off a change still sent (#418)
 */
export function useMyMattersSettled(): () => Promise<void> | null {
  const queryClient = useQueryClient()
  return useCallback(() => {
    const busy = () => queryClient.isMutating({ mutationKey: changeKey }) > 0
    if (!busy()) return null
    return new Promise<void>((resolve) => {
      const stop = queryClient.getMutationCache().subscribe(() => {
        if (busy()) return
        stop()
        resolve()
      })
    })
  }, [queryClient])
}

/**
 * My Matters' "+", for `PlacesNav`'s `myMattersAction`: it adds the folder's matter, when the folder is in one that isn't
 * in My Matters yet; nothing otherwise, or while My Matters isn't known. The User app gives it the open folder, the
 * helper's Save page the folder it saves into, else the one shown. Pressed, it goes once the matter is in My Matters, and
 * a focus it took with it goes to the matter's row in the tree, rather than to the page.
 */
export function useAddMatterAction(here: S['FolderView'] | null | undefined): ReactNode {
  const mine = useMyMatters()
  const change = useMyMattersChange()
  const workspace = here?.path.find((step) => step.kind === 'matter')?.id
  const kept = mine.isSuccess && (mine.data?.items ?? []).some((matter) => matter.folderId === workspace)
  // The matter a press added, whose row takes the focus once My Matters has it
  const focusTo = useRef<number>(undefined)
  useEffect(() => {
    const to = focusTo.current
    if (to === undefined || !kept || to !== workspace) return
    focusTo.current = undefined
    // The tree draws the row a frame or so after the list has it; a second at most is waited for. Only a focus the +
    // took with it, which has fallen to the page, goes there: one the person put anywhere else stays.
    let frame = 0
    let tries = 60
    const move = () => {
      const now = document.activeElement
      if (now !== null && now !== document.body) return
      const row = document.querySelector<HTMLElement>(`[role="row"][data-tree-key="${to}"]`)
      if (row) row.focus()
      else if (--tries > 0) frame = requestAnimationFrame(move)
    }
    move()
    return () => cancelAnimationFrame(frame)
  }, [kept, workspace])
  return workspace !== undefined && mine.isSuccess && !kept ? (
    <IconButton
      variant="quiet"
      size="small"
      icon="plus"
      label={t('myMatters.add')}
      onPress={() => {
        focusTo.current = workspace
        void change('PUT', workspace)
      }}
    />
  ) : undefined
}
