// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { useMemo } from 'react'
import { apiPath, type components } from '@healdan/api'
import type { PageOf } from '../pages'
import { keys } from '../queries'
import { nextOffset } from '../search/useSearchResults'
import { useApi } from '../services'
import { PAGE_SIZE, distinct, pagedState } from './useListing'

type S = components['schemas']

/** A client by its number: 404 for one with no matter the person can read, as for one that doesn't exist */
export function useClient(number: number) {
  const api = useApi()
  return useQuery({ queryKey: keys.client(number), queryFn: () => api.get<S['ClientRef']>(apiPath`/v1/clients/${number}`) })
}

/** The client's matters that the person can read, by number, paged as a folder's list is. No other client's are among them. */
export function useClientMatters(number: number) {
  const api = useApi()
  const query = useInfiniteQuery({
    queryKey: keys.clientMatters(number),
    queryFn: ({ pageParam }) => api.get<PageOf<S['MatterView']>>(apiPath`/v1/clients/${number}/matters`, { offset: pageParam, limit: PAGE_SIZE }),
    initialPageParam: 0,
    getNextPageParam: (last, all) => nextOffset(last, all.reduce((n, page) => n + page.items.length, 0)),
  })
  const pages = query.data?.pages
  const rows = useMemo(() => distinct(pages?.flatMap((page) => page.items) ?? []), [pages])
  return { rows, total: pages?.at(-1)?.total ?? undefined, ...pagedState(query, true) }
}
