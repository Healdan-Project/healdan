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
  /** A message in every language; in one, `in` */
  one: (key: string) => [...adminKey(LIST), key] as const,
  in: (key: string, language: string) => [...adminKey(LIST), key, language] as const,
}

/** The language every message has text in, which those without their own are sent */
export const ENGLISH = 'en'

/** The language parameter of a message's routes; none for English, their default */
export function inLanguage(language: string): { language?: string } {
  return language === ENGLISH ? {} : { language }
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

/** A message as stored in a language, English unless one is given, with the values its text can use and its preview; asked only once there's a key */
export function useEmailMessage(key: string | undefined, language = ENGLISH) {
  const api = useApi()
  return useQuery({
    queryKey: messageKeys.in(key ?? '', language),
    queryFn: ({ signal }) => api.get<A['EmailMessage']>(messagePath(key!), inLanguage(language), { signal }),
    enabled: key !== undefined,
    meta: ASK_ON_RETURN,
  })
}

/**
 * A message as a save, a restore or a removal answered it, put where it's read, after any read of the message on its way
 * is cancelled, so an older answer can't land over it; the list, whose Edited marks follow, and the message in its other
 * languages, which name those that have text and start from the English one, are asked again.
 */
export async function messageChanged(queryClient: QueryClient, message: A['EmailMessage']): Promise<void> {
  await queryClient.cancelQueries({ queryKey: messageKeys.one(message.key) })
  queryClient.setQueryData(messageKeys.in(message.key, message.language), message)
  void queryClient.invalidateQueries({ queryKey: messageKeys.one(message.key), predicate: ({ queryKey }) => queryKey.at(-1) !== message.language })
  void queryClient.invalidateQueries({ queryKey: messageKeys.list, exact: true })
}
