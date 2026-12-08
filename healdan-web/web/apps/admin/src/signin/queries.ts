// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery, type QueryClient } from '@tanstack/react-query'
import { apiPath, type adminComponents } from '@healdan/api'
import { ASK_ON_RETURN, useApi } from '@healdan/shell'
import { usePagedList, type PagedListing } from '../lists/usePagedList'
import { adminKey, adminKeys } from '../queries'

type A = adminComponents['schemas']

/** How many linked people a page of Linked People asks for */
export const LINKED_PAGE = 100

/**
 * The keys of what the Sign-In screens read, under the route's own segments (adminKey), so `['admin', 'sign-in']` covers
 * the list, every provider's page and its linked people. A new provider's page, which nothing stores until its first
 * save, is apart (`newProvider`), so a change elsewhere never asks for it again. A client secret is never under any of
 * them: only the page's own state holds one, until it's sent.
 */
export const signInKeys = {
  all: adminKey('/v1/admin/sign-in'),
  provider: (id: string) => [...adminKey('/v1/admin/sign-in'), 'providers', id] as const,
  newProvider: (id: string, preset: A['SignInPreset']) => ['admin', 'sign-in-new', id, preset] as const,
}

/** The Sign-In screen: the providers, in their buttons' order, the options below them, and whether email is set up */
export function useSignIn() {
  const api = useApi()
  return useQuery({
    queryKey: signInKeys.all,
    queryFn: ({ signal }) => api.get<A['SignInScreen']>('/v1/admin/sign-in', undefined, { signal }),
    meta: ASK_ON_RETURN,
  })
}

/** A provider's page, asked again each time the window comes back (spec 7.2) */
export function useProvider(id: string, enabled = true) {
  const api = useApi()
  return useQuery({
    queryKey: signInKeys.provider(id),
    queryFn: ({ signal }) => api.get<A['SignInProvider']>(apiPath`/v1/admin/sign-in/providers/${id}`, undefined, { signal }),
    enabled,
    meta: ASK_ON_RETURN,
  })
}

/**
 * A new provider's page, filled from its kind's preset (`POST /sign-in/providers`, which stores nothing): Add Provider puts
 * its answer here, and a reload of the page asks again. Never asked again by itself, as nothing about it changes until
 * its first save, and forgotten once no page shows it.
 */
export function useNewProvider(id: string, preset: A['SignInPreset'], enabled = true) {
  const api = useApi()
  return useQuery({
    queryKey: signInKeys.newProvider(id, preset),
    queryFn: () => api.send<A['SignInProvider']>('POST', '/v1/admin/sign-in/providers', { id, preset } satisfies A['NewSignInProvider']),
    enabled,
    staleTime: Infinity,
    gcTime: 0,
    refetchOnWindowFocus: false,
  })
}

/** The people linked to a provider, by username, as the server pages and sorts them, found by `q` */
export function useLinkedPeople(id: string, q: string): PagedListing<A['LinkedPerson']> {
  return usePagedList('/v1/admin/sign-in/providers/{id}/linked', q === '' ? {} : { q }, LINKED_PAGE, { id })
}

/**
 * After a provider, its order or the options changed: the provider's page set to the server's answer at once, then the
 * list, every provider's page and their linked people asked again, as a save can forget the last Check on the server; the
 * groups, which say which providers map them; and the Dashboard, whose sign-in tile and the left pane's counts follow the
 * providers. An unlink tells the people's screens itself (personChanged).
 */
export function signInChanged(queryClient: QueryClient, saved?: A['SignInProvider']): void {
  if (saved !== undefined) queryClient.setQueryData(signInKeys.provider(saved.id), saved)
  void queryClient.invalidateQueries({ queryKey: signInKeys.all })
  void queryClient.invalidateQueries({ queryKey: adminKeys.groups })
  void queryClient.invalidateQueries({ queryKey: adminKeys.dashboard })
}
