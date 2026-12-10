// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { QueryClient } from '@tanstack/react-query'
import type { adminComponents } from '@healdan/api'
import { usePagedList, type PagedListing, type SortOrder } from '../lists/usePagedList'
import { personChanged } from '../people/queries'
import { adminKey } from '../queries'

type A = adminComponents['schemas']

/** Rows come 100 at a time, as the end of the list comes into view, as the other lists' do */
export const MONITORING_PAGE = 100

/** What the server sorts Checked Out by, which are also its columns' ids */
export const checkoutSorts = ['since', 'docNumber', 'title', 'checkedOutTo'] as const
export type CheckoutSort = (typeof checkoutSorts)[number]

export function isCheckoutSort(value: unknown): value is CheckoutSort {
  return checkoutSorts.some((sort) => sort === value)
}

/** The ages Older Than offers, in days */
export const olderThanDays = [7, 30, 90] as const

/** The filters and order of `GET /v1/admin/checkouts`: none is every check-out, the oldest first */
export interface CheckoutListQuery {
  user?: number
  matter?: number
  olderThan?: number
  sort?: CheckoutSort
  order?: SortOrder
}

/** What the server sorts Signed In by, which are also its columns' ids but Address's, which it sorts as `address` */
export const sessionSorts = ['person', 'through', 'signedIn', 'lastActive', 'address'] as const
export type SessionSort = (typeof sessionSorts)[number]

export function isSessionSort(value: unknown): value is SessionSort {
  return sessionSorts.some((sort) => sort === value)
}

export const sessionThroughs = ['browser', 'device'] as const satisfies readonly A['SessionRow']['through'][]

export function isSessionThrough(value: unknown): value is A['SessionRow']['through'] {
  return sessionThroughs.some((through) => through === value)
}

/** The filters and order of `GET /v1/admin/sessions`: none is every session, by person */
export interface SessionListQuery {
  user?: number
  through?: A['SessionRow']['through']
  sort?: SessionSort
  order?: SortOrder
}

/** Everyone's check-outs (Stage 2 spec 7.10), paged, under `['admin', 'checkouts', query]` */
export function useCheckoutList(query: CheckoutListQuery): PagedListing<A['CheckoutRow']> {
  return usePagedList('/v1/admin/checkouts', query, MONITORING_PAGE)
}

/** The sessions open now (Stage 2 spec 7.11), paged, under `['admin', 'sessions', query]` */
export function useSessionList(query: SessionListQuery): PagedListing<A['SessionRow']> {
  return usePagedList('/v1/admin/sessions', query, MONITORING_PAGE)
}

/**
 * After check-outs were released, here or on a person's page: Checked Out is read again, and each holder's page, with
 * their check-outs and the lists that count them
 */
export function checkoutsChanged(queryClient: QueryClient, holders: readonly number[]) {
  void queryClient.invalidateQueries({ queryKey: adminKey('/v1/admin/checkouts') })
  for (const id of new Set(holders)) personChanged(queryClient, id, { checkouts: true })
}

/** After a session was signed out, or found gone: Signed In is read again, and the person's page, with their devices */
export function sessionsChanged(queryClient: QueryClient, person: number) {
  void queryClient.invalidateQueries({ queryKey: adminKey('/v1/admin/sessions') })
  personChanged(queryClient, person, { devices: true })
}
