// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery } from '@tanstack/react-query'
import { apiPath, type Api, type components } from '@healdan/api'
import { levelOf, type AccessKind, type Grant, type Permission, type Search } from '@healdan/shell'
import type { PageOf } from '../pages'
import { useApi } from '../services'

type S = components['schemas']

// The public contract's Permission is the shell's, name for name: a permission added to or taken from either fails to
// compile here, as the Admin app's levels.ts checks the admin contract's
type Same<A, B> = [A] extends [B] ? ([B] extends [A] ? true : false) : false
const contractNamesThem: Same<S['Permission'], Permission> = true
void contractNamesThem

/**
 * Who can use a folder or a document, under the item's own key, so whatever asks a folder's or a document's state again
 * asks this too
 */
export const accessKeys = {
  folder: (id: number) => ['folders', id, 'access'] as const,
  document: (docNumber: number) => ['documents', docNumber, 'access'] as const,
}

/**
 * The query's options: the dialog asks again as it opens (`fresh`), whatever the cache holds, so a change is made to what
 * the server has now, not what the Access tab read a while ago
 */
interface Asked {
  fresh?: boolean
  enabled?: boolean
}

export function useFolderAccess(id: number, { fresh = false, enabled = true }: Asked = {}) {
  const api = useApi()
  return useQuery({
    queryKey: accessKeys.folder(id),
    queryFn: ({ signal }) => api.get<S['FolderAccessView']>(apiPath`/v1/folders/${id}/access`, undefined, { signal }),
    refetchOnMount: fresh ? 'always' : true,
    enabled,
  })
}

export function useDocumentAccess(docNumber: number, { fresh = false, enabled = true }: Asked = {}) {
  const api = useApi()
  return useQuery({
    queryKey: accessKeys.document(docNumber),
    queryFn: ({ signal }) => api.get<S['DocumentAccessView']>(apiPath`/v1/documents/${docNumber}/access`, undefined, { signal }),
    refetchOnMount: fresh ? 'always' : true,
    enabled,
  })
}

/** Add Person or Group's searches: groups by name (`GET /v1/groups`, 20 at most), and people who can sign in */
export function accessSearches(api: Api): { searchGroups: Search; searchPeople: Search } {
  return {
    searchGroups: (q, signal) => api.get<S['GroupHit'][]>('/v1/groups', { q }, { signal }),
    searchPeople: (q, signal) => api.get<PageOf<S['UserHit']>>('/v1/users', { q }, { signal }).then((page) => page.items),
  }
}

/**
 * What a save sends for a row (`Grant`): a row the server listed by its group's id, a person's own group's included, as
 * it came; a person added here by their id. A row for a group or a person deleted since the list was read is refused by
 * name (`409 refused`, "… no longer exists."), and the dialog keeps the changes. Its level is the named one its
 * permissions are exactly, on the folder or the document, or `custom`, which keeps a row as it's stored.
 */
export function grantBody(grant: Grant, kind: AccessKind): S['Grant'] {
  const level = levelOf(grant.permissions, kind)
  if (grant.groupId !== null) return { groupId: grant.groupId, level }
  if (grant.userId !== null) return { userId: grant.userId, level }
  throw new Error(`The row ${grant.key} names neither a group nor a person`)
}
