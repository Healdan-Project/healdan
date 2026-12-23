// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { keepPreviousData, useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { apiPath, type components } from '@healdan/api'
import { shellKeys } from '@healdan/shell'
import { listTrash, type TrashSort, type TrashViewName } from './actions/trash'
import type { PageOf } from './pages'
import { ASK_ON_RETURN } from './queryClient'
import { useApi } from './services'

// Moved to @healdan/shell, for the apps to share, and re-exported here for their many importers
export {
  fetchSubfolders,
  idFrom,
  useDocument,
  useFavorites,
  useFolder,
  useMe,
  useMyMatters,
  useProperties,
  useCheckouts,
  useLookup,
  useRecentClients,
  useRecentDocuments,
  useRecentFolders,
  useRecentMatters,
  useVersions,
} from '@healdan/shell'

type S = components['schemas']

// Each list has a key of its own. Folder children are keyed by folder, so opening one matter in the tree asks once, and
// everything of a folder's starts with ['folders', id], so one invalidation refreshes it all.
export const keys = {
  me: shellKeys.me,
  recentDocuments: shellKeys.recentDocuments,
  checkouts: shellKeys.checkouts,
  recentEmails: shellKeys.recentEmails,
  recentFolders: shellKeys.recentFolders,
  recentClients: shellKeys.recentClients,
  // Under ['clients'], as Recent Clients is, so whatever asks that again asks these too
  client: (number: number) => ['clients', number] as const,
  clientMatters: (number: number) => ['clients', number, 'matters'] as const,
  recentMatters: shellKeys.recentMatters,
  myMatters: shellKeys.myMatters,
  favorites: shellKeys.favorites,
  folder: shellKeys.folder,
  // The properties a new document filed into the folder would have
  form: shellKeys.form,
  subfolders: shellKeys.subfolders,
  // What a folder holds that the person can read, which the delete question says
  contents: (id: number) => ['folders', id, 'contents'] as const,
  // Which facets, counted over what the filters leave, and how many documents the folder holds without filters
  facets: (id: number, options: Record<string, unknown>) => ['folders', id, 'facets', options] as const,
  unfiltered: (id: number) => ['folders', id, 'unfiltered'] as const,
  document: shellKeys.document,
  properties: shellKeys.properties,
  versions: shellKeys.versions,
  // Under ['documents', n], so whatever asks the documents' state again (a filing makes an email's links) asks these too
  links: (docNumber: number) => ['documents', docNumber, 'links'] as const,
  // A filed email's message, by file version: apart from ['documents', n], which every list refresh asks again
  messages: (docNumber: number) => ['messages', docNumber] as const,
  message: (docNumber: number, fileVersion: string) => ['messages', docNumber, fileVersion] as const,
  lookup: shellKeys.lookup,
  children: (id: number, options: Record<string, unknown>) => ['folders', id, 'children', options] as const,
  // A search's pages by what was asked, and the counts of its filters' options apart from them
  search: (options: Record<string, unknown>) => ['search', options] as const,
  searchFacets: (options: Record<string, unknown>) => ['search', 'facets', options] as const,
  devices: shellKeys.devices,
  // A view of the Trash, in an order: everything under ['trash'] is asked again after a restore, a remove or a delete
  trash: (view: TrashViewName, sort?: TrashSort, order?: 'asc' | 'desc') => ['trash', view, sort, order] as const,
  // The custom properties a search offers for some Classes, in one order
  propertyColumns: (classes: string[]) => ['propertyColumns', classes] as const,
  // Every custom property, which a list whose documents come from anywhere offers as columns
  allPropertyColumns: ['propertyColumns', { all: true }] as const,
  suggest: (q: string) => ['suggest', q] as const,
  users: shellKeys.users,
}

/** A document's links, typed as the lists' pages are, as the contract's `allOf` leaves the items unknown */
export type LinksPage = PageOf<S['LinkView']> & Pick<S['LinksPage'], 'canRemove'>

/** The links a request asks for at most: the server's own limit, more than a document has */
const LINKS_PAGE = 200

/**
 * A document's links to other documents (user app gaps spec 6.3), asked as the details open: `DocumentView` has no count,
 * as LogicalDOC's counter goes stale. One page, as a document has few.
 */
export function useLinks(docNumber: number) {
  const api = useApi()
  return useQuery({
    queryKey: keys.links(docNumber),
    queryFn: () => api.get<LinksPage>(apiPath`/v1/documents/${docNumber}/links`, { limit: LINKS_PAGE }),
    meta: ASK_ON_RETURN,
  })
}

/**
 * A view of the Trash, paged as a folder's list is (useListing): the next 100 as the end of the rows comes into view, the
 * last order's rows kept while a new one loads, and asked again on each return to the window. `enabled` false asks nothing,
 * while it isn't known yet which view the person may see.
 */
export function useTrash(view: TrashViewName, sort?: TrashSort, order?: 'asc' | 'desc', enabled = true) {
  const api = useApi()
  return useInfiniteQuery({
    queryKey: keys.trash(view, sort, order),
    queryFn: ({ pageParam }) => listTrash(api, { view, sort, order, offset: pageParam }),
    initialPageParam: 0,
    getNextPageParam: (last) => {
      const next = last.offset + (last.items?.length ?? 0)
      // An empty page ends it too, should items have gone since the count
      return (last.items?.length ?? 0) > 0 && next < (last.total ?? 0) ? next : undefined
    },
    enabled,
    placeholderData: keepPreviousData,
    meta: ASK_ON_RETURN,
  })
}
