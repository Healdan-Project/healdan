// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery, type QueryClient } from '@tanstack/react-query'
import { apiPath, type adminComponents } from '@healdan/api'
import { ASK_ON_RETURN, useApi } from '@healdan/shell'
import { usePagedList, type PagedListing, type SortOrder } from '../lists/usePagedList'
import { adminKeys } from '../queries'
import { peopleKeys } from './queries'

type A = adminComponents['schemas']

/** Groups and members come 100 at a time, as the end of the list comes into view or Show More is pressed */
export const GROUPS_PAGE = 100

/**
 * The keys of what the Groups screens ask for, all under `groups`, where every group menu and search is too: a group by its
 * id (the key the Users list's Group filter names one by), and its members, by their words, under it.
 */
export const groupKeys = {
  groups: adminKeys.groups,
  group: (id: number) => [...adminKeys.groups, id] as const,
  members: (id: number) => [...adminKeys.groups, id, 'members'] as const,
}

/** What the server sorts the Groups list by, which are also its columns' ids */
export const groupSorts = ['name', 'description', 'members'] as const
export type GroupSort = (typeof groupSorts)[number]

export function isGroupSort(value: unknown): value is GroupSort {
  return groupSorts.some((sort) => sort === value)
}

/** The words and order of `GET /v1/admin/groups`: none is every group, by name */
export interface GroupListQuery {
  q?: string
  sort?: GroupSort
  order?: SortOrder
}

/** The Groups list, paged (spec 8.7): `GET /v1/admin/groups`, 100 at a time, those whose name holds the words */
export function useGroupList(query: GroupListQuery): PagedListing<A['Group']> {
  return usePagedList('/v1/admin/groups', query, GROUPS_PAGE)
}

/** What the server sorts a group's members by, which are also their columns' ids */
export const memberSorts = ['name', 'username', 'status'] as const
export type MemberSort = (typeof memberSorts)[number]

export function isMemberSort(value: unknown): value is MemberSort {
  return memberSorts.some((sort) => sort === value)
}

/** The words and order of a group's members: none is every member, by name */
export interface MemberListQuery {
  q?: string
  sort?: MemberSort
  order?: SortOrder
}

/**
 * A group's members, paged: `GET /v1/admin/groups/{id}/members`, those whose name, username or email holds the words, in the
 * order the server sorts them by, as the browser may hold only some of them
 */
export function useGroupMembers(id: number, query: MemberListQuery): PagedListing<A['GroupMember']> {
  return usePagedList('/v1/admin/groups/{id}/members', query, GROUPS_PAGE, { id })
}

/** A group, for its page. Each return to the window asks again however fresh it is (spec 7.2). */
export function useGroup(id: number) {
  const api = useApi()
  return useQuery({
    queryKey: groupKeys.group(id),
    queryFn: ({ signal }) => api.get<A['GroupDetail']>(apiPath`/v1/admin/groups/${id}`, undefined, { signal }),
    meta: ASK_ON_RETURN,
  })
}

/**
 * After a change to a group's name, description or existence: its page has the server's answer at once, when there is one,
 * and everything else the app holds is asked again when next shown, as a group's name is in many answers (the people's
 * groups, a Store's and a folder's access, the group menus). Only what's on screen is asked at once.
 */
export function groupChanged(queryClient: QueryClient, group?: A['GroupDetail']) {
  if (group !== undefined) queryClient.setQueryData(groupKeys.group(group.id), group)
  void queryClient.invalidateQueries({
    queryKey: ['admin'],
    predicate: ({ queryKey }) => group === undefined || queryKey.length !== 3 || queryKey[1] !== 'groups' || queryKey[2] !== group.id,
  })
}

/**
 * After a member is added or taken out: every group and list of groups (the group's count, its members, the others'
 * counts) is asked again, and so is every person's page and list of people, which name their groups. It settles once
 * those on the page have been read again.
 */
export async function membersChanged(queryClient: QueryClient): Promise<void> {
  await Promise.all([
    queryClient.invalidateQueries({ queryKey: groupKeys.groups }),
    queryClient.invalidateQueries({ queryKey: peopleKeys.users }),
  ])
}
