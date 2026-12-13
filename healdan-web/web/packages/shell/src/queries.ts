// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery } from '@tanstack/react-query'
import { apiPath, type Api, type components } from '@healdan/api'
import type { PageOf } from './pages'
import { ASK_ON_RETURN } from './queryClient'
import { useApi } from './services'

type S = components['schemas']

// The keys of what both apps ask for. An app's own keys take these, so invalidating one refreshes what the shell asked.
export const shellKeys = {
  me: ['me'] as const,
  // The person's device tokens (the User app's Signed-in Devices), which a change of password revokes
  devices: ['auth', 'tokens'] as const,
  recentMatters: ['matters', 'recent'] as const,
  folder: (id: number) => ['folders', id] as const,
  // A folder's subfolders: My Matters' tree and the move picker's
  subfolders: (id: number) => ['folders', id, 'subfolders'] as const,
  // The people a property or a picker asks for by what was typed
  users: (q: string) => ['users', q] as const,
  recentFolders: ['folders', 'recent'] as const,
  recentClients: ['clients', 'recent'] as const,
  myMatters: ['matters', 'mine'] as const,
  favorites: ['favorites'] as const,
  document: (docNumber: number) => ['documents', docNumber] as const,
  properties: (docNumber: number) => ['documents', docNumber, 'properties'] as const,
  // The properties a new document filed into the folder would have
  form: (id: number) => ['folders', id, 'form'] as const,
  // Everything a folder holds, as one list. The User app's own `contents` key (the delete question's counts) is another answer, so this one is kept apart.
  contents: (id: number) => ['folders', id, 'contents', 'all'] as const,
}

/**
 * An id or doc # from an address, or undefined when it isn't one: digits only, and no bigger than a number keeps
 * exactly (2^53 - 1), as a bigger one would turn into another number.
 */
export function idFrom(text: string | undefined): number | undefined {
  if (text === undefined || !/^\d{1,16}$/.test(text)) return undefined
  const id = Number(text)
  return Number.isSafeInteger(id) ? id : undefined
}

/** A folder, with its matter and its path from the Store; nothing is asked without an id. */
export function useFolder(id: number | undefined) {
  const api = useApi()
  return useQuery({
    queryKey: shellKeys.folder(id ?? -1),
    queryFn: () => api.get<S['FolderView']>(apiPath`/v1/folders/${id ?? -1}`),
    enabled: id !== undefined,
  })
}

export function useMe() {
  const api = useApi()
  return useQuery({ queryKey: shellKeys.me, queryFn: () => api.get<S['UserView']>('/v1/me') })
}

export function useRecentMatters() {
  const api = useApi()
  return useQuery({ queryKey: shellKeys.recentMatters, queryFn: () => api.get<PageOf<S['MatterView']>>('/v1/matters/recent') })
}

// The API gives at most 200 children at a time (50 unless asked), so a folder with more is read page by page.
const CHILDREN_PAGE = 200

/** A folder's subfolders, search folders included: the tree's, and the move picker's. */
export async function fetchSubfolders(api: Api, id: string): Promise<S['FolderView'][]> {
  const all: S['FolderView'][] = []
  for (let offset = 0; ; ) {
    const page = await api.get<PageOf<S['FolderView'] | S['DocumentView']>>(`/v1/folders/${encodeURIComponent(id)}/children`, {
      type: 'folder',
      limit: CHILDREN_PAGE,
      offset,
    })
    all.push(...page.items.filter((item): item is S['FolderView'] => item.type === 'folder'))
    offset += page.items.length
    if (page.items.length < CHILDREN_PAGE || (page.total != null && offset >= page.total)) return all
  }
}

export function useRecentFolders() {
  const api = useApi()
  return useQuery({ queryKey: shellKeys.recentFolders, queryFn: () => api.get<PageOf<S['FolderView']>>('/v1/folders/recent') })
}

/** The clients of the person's recent matters and My Matters: a plain list, not a page. */
export function useRecentClients() {
  const api = useApi()
  return useQuery({ queryKey: shellKeys.recentClients, queryFn: () => api.get<S['RecentClient'][]>('/v1/clients/recent') })
}

export function useMyMatters() {
  const api = useApi()
  return useQuery({ queryKey: shellKeys.myMatters, queryFn: () => api.get<PageOf<S['MatterView']>>('/v1/matters/mine') })
}

export function useFavorites() {
  const api = useApi()
  return useQuery({ queryKey: shellKeys.favorites, queryFn: () => api.get<PageOf<S['FavoriteView']>>('/v1/me/favorites') })
}

/** A document; `placeholder` (its row in a list) shows at once while the answer comes. */
export function useDocument(docNumber: number, placeholder?: S['DocumentView']) {
  const api = useApi()
  return useQuery({
    queryKey: shellKeys.document(docNumber),
    queryFn: () => api.get<S['DocumentView']>(apiPath`/v1/documents/${docNumber}`),
    placeholderData: placeholder?.docNumber === docNumber ? placeholder : undefined,
    meta: ASK_ON_RETURN,
  })
}

export function useProperties(docNumber: number) {
  const api = useApi()
  return useQuery({
    queryKey: shellKeys.properties(docNumber),
    queryFn: () => api.get<PageOf<S['ProfileField']>>(apiPath`/v1/documents/${docNumber}/properties`),
    meta: ASK_ON_RETURN,
  })
}

/** The properties a new document filed into the folder would have; nothing is asked without an id. */
export function useFolderForm(folderId: number | undefined) {
  const api = useApi()
  return useQuery({
    queryKey: shellKeys.form(folderId ?? -1),
    queryFn: () => api.get<PageOf<S['ProfileField']>>(apiPath`/v1/folders/${folderId ?? -1}/form`),
    enabled: folderId !== undefined,
  })
}

/** Everything a folder holds that the person can read, every page of it, in the order the server gives (subfolders, then documents). */
export function useFolderContents(folderId: number | undefined) {
  const api = useApi()
  return useQuery({
    queryKey: shellKeys.contents(folderId ?? -1),
    // Each page carries the browser's time zone, as every list does (R90), and leaving the folder stops the paging
    queryFn: async ({ signal }) => {
      const zone = Intl.DateTimeFormat().resolvedOptions().timeZone || undefined
      const all: (S['FolderView'] | S['DocumentView'])[] = []
      for (let offset = 0; ; ) {
        if (signal.aborted) throw new DOMException('The folder was left', 'AbortError')
        const page = await api.get<PageOf<S['FolderView'] | S['DocumentView']>>(
          apiPath`/v1/folders/${folderId ?? -1}/children`,
          { limit: CHILDREN_PAGE, offset, ...(zone ? { zone } : {}) },
          { signal },
        )
        all.push(...page.items)
        offset += page.items.length
        if (page.items.length < CHILDREN_PAGE || (page.total != null && offset >= page.total)) return all
      }
    },
    enabled: folderId !== undefined,
    // A folder's list stands in for push updates, so a return to the window asks it again (spec 10.2)
    meta: ASK_ON_RETURN,
  })
}

/** Makes a folder in `parentId`, under the rules the server keeps for a name. */
export function createFolder(api: Api, parentId: number, name: string): Promise<S['FolderView']> {
  return api.send<S['FolderView']>('POST', '/v1/folders', { parentId, name })
}
