// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery, type QueryClient } from '@tanstack/react-query'
import { apiPath, type adminComponents } from '@healdan/api'
import { ASK_ON_RETURN, useApi } from '@healdan/shell'
import { adminKey } from '../queries'

type A = adminComponents['schemas']

const LIST = '/v1/admin/settings/email/messages'

/** The keys of Settings > Email > Messages: the list, and under it each message by its key */
export const messageKeys = {
  list: adminKey(LIST),
  one: (key: string) => [...adminKey(LIST), key] as const,
}

/** A message's route, or one below it, the key as one encoded segment, as it can come from the address */
export function messagePath(key: string, action?: 'preview' | 'restore' | 'test'): string {
  return action === undefined ? apiPath`/v1/admin/settings/email/messages/${key}` : apiPath`/v1/admin/settings/email/messages/${key}/${action}`
}

/** The messages Healdan sends, in the page's order, each with whether its text was edited */
export function useEmailMessages() {
  const api = useApi()
  return useQuery({
    queryKey: messageKeys.list,
    queryFn: ({ signal }) => api.get<A['EmailMessageList']>(LIST, undefined, { signal }),
    meta: ASK_ON_RETURN,
  })
}

/** A message as stored, with the values its text can use and its preview; asked only once there's a key */
export function useEmailMessage(key: string | undefined) {
  const api = useApi()
  return useQuery({
    queryKey: messageKeys.one(key ?? ''),
    queryFn: ({ signal }) => api.get<A['EmailMessage']>(messagePath(key!), undefined, { signal }),
    enabled: key !== undefined,
    meta: ASK_ON_RETURN,
  })
}

/**
 * A message as a save or a restore answered it, put where it's read, after any read on its way is cancelled, so an older
 * answer can't land over it; the list is asked again, as its Edited marks follow.
 */
export async function messageChanged(queryClient: QueryClient, message: A['EmailMessage']): Promise<void> {
  await queryClient.cancelQueries({ queryKey: messageKeys.one(message.key), exact: true })
  queryClient.setQueryData(messageKeys.one(message.key), message)
  void queryClient.invalidateQueries({ queryKey: messageKeys.list, exact: true })
}
