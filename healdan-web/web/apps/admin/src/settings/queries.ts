// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery, type QueryClient } from '@tanstack/react-query'
import type { adminComponents, Api } from '@healdan/api'
import { ASK_ON_RETURN, useApi } from '@healdan/shell'
import { adminKey } from '../queries'

type A = adminComponents['schemas']

/**
 * The keys of the Settings pages, under the routes' own segments (adminKey), so `['admin', 'settings']` covers them all.
 * A secret is never under any of them: the server answers only whether one is stored, and only the page's own state holds
 * one typed, until it's sent.
 */
export const settingsKeys = {
  all: adminKey('/v1/admin/settings/firm').slice(0, 2),
  firm: adminKey('/v1/admin/settings/firm'),
  access: adminKey('/v1/admin/settings/access'),
  email: adminKey('/v1/admin/settings/email'),
  documents: adminKey('/v1/admin/settings/documents'),
  indexing: adminKey('/v1/admin/settings/indexing'),
}

/** The settings pages' routes, each a GET of the page and a PUT of its change answered with it as saved */
export type SettingsPath =
  | '/v1/admin/settings/firm'
  | '/v1/admin/settings/access'
  | '/v1/admin/settings/email'
  | '/v1/admin/settings/documents'
  | '/v1/admin/settings/indexing'

const KEYS: Record<SettingsPath, readonly unknown[]> = {
  '/v1/admin/settings/firm': settingsKeys.firm,
  '/v1/admin/settings/access': settingsKeys.access,
  '/v1/admin/settings/email': settingsKeys.email,
  '/v1/admin/settings/documents': settingsKeys.documents,
  '/v1/admin/settings/indexing': settingsKeys.indexing,
}

/** A Settings page as stored, asked again each time the window comes back (spec 6.2), so the later save wins on screen too */
function useSettings<T>(path: SettingsPath) {
  const api = useApi()
  return useQuery({
    queryKey: KEYS[path],
    queryFn: ({ signal }) => api.get<T>(path, undefined, { signal }),
    meta: ASK_ON_RETURN,
  })
}

export const useFirmSettings = () => useSettings<A['FirmSettings']>('/v1/admin/settings/firm')
export const useAccessSettings = () => useSettings<A['AccessSettings']>('/v1/admin/settings/access')
export const useEmailSettings = () => useSettings<A['EmailSettings']>('/v1/admin/settings/email')
export const useDocumentSettings = () => useSettings<A['DocumentSettings']>('/v1/admin/settings/documents')
export const useIndexingSettings = () => useSettings<A['IndexingSettings']>('/v1/admin/settings/indexing')

/**
 * A page's save: its change sent, then the page as saved put where it's read, after any read on its way is cancelled, so
 * an older answer can't land over it. Gives back the page as saved.
 */
export async function saveSettings<T>(api: Api, queryClient: QueryClient, path: SettingsPath, change: object): Promise<T> {
  const saved = await api.send<T>('PUT', path, change)
  await queryClient.cancelQueries({ queryKey: KEYS[path], exact: true })
  queryClient.setQueryData(KEYS[path], saved)
  return saved
}

/** Email as its page holds it: as stored, with the two secrets as typed, none until they are */
export type EmailPage = A['EmailSettings'] & { password: string; clientSecret: string }

const withSecrets = (stored: A['EmailSettings']): EmailPage => ({ ...stored, password: '', clientSecret: '' })

/** Email's page: the stored settings, read as useEmailSettings reads them, with empty secrets for the page to type in */
export function useEmailPage() {
  const api = useApi()
  return useQuery({
    queryKey: KEYS['/v1/admin/settings/email'],
    queryFn: ({ signal }) => api.get<A['EmailSettings']>('/v1/admin/settings/email', undefined, { signal }),
    select: withSecrets,
    meta: ASK_ON_RETURN,
  })
}

/**
 * Settings > About (spec 7.9), read-only: the server as it is now, its environment masked by the server, asked again each
 * time the window comes back
 */
export function useAbout() {
  const api = useApi()
  return useQuery({
    queryKey: adminKey('/v1/admin/about'),
    queryFn: ({ signal }) => api.get<A['About']>('/v1/admin/about', undefined, { signal }),
    meta: ASK_ON_RETURN,
  })
}

/** Where the apps serve their open-source notices, which About's third tab shows and the Help menu opens */
export const NOTICES = '/app/notices.txt'

/**
 * The apps' open-source notices, as the User app serves them (a file of its build, not an API route), read with the
 * page's own cookies; asked once a page, as they change only with a new build
 */
export function useNotices() {
  return useQuery({
    queryKey: ['notices'],
    queryFn: async ({ signal }) => {
      const answer = await fetch(NOTICES, { credentials: 'same-origin', signal })
      if (!answer.ok) throw new Error(`The notices answered HTTP ${answer.status}`)
      return answer.text()
    },
    staleTime: Infinity,
  })
}
