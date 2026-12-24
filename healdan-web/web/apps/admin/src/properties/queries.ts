// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery, type QueryClient } from '@tanstack/react-query'
import { ApiError, type adminComponents, type Api } from '@healdan/api'
import { ASK_ON_RETURN, useApi } from '@healdan/shell'
import { adminKey } from '../queries'
import { settingsKeys } from '../settings/queries'
import { inWords, plural, t } from '../strings'
import { workspaceKeys } from '../workspace/queries'

type A = adminComponents['schemas']

/** The page's key, under the route's own segments (adminKey) */
export const propertiesKeys = {
  page: adminKey('/v1/admin/properties'),
}

/**
 * Settings > Properties: the Classes with their Subclasses, the custom properties and the built-in ones, asked again each
 * time the window comes back, so another administrator's change shows
 */
export function useProperties() {
  const api = useApi()
  return useQuery({
    queryKey: propertiesKeys.page,
    queryFn: ({ signal }) => api.get<A['PropertiesPage']>('/v1/admin/properties', undefined, { signal }),
    meta: ASK_ON_RETURN,
  })
}

/** The routes a change goes to */
export type PropertiesPath =
  | '/v1/admin/properties/classes'
  | '/v1/admin/properties/classes/order'
  | '/v1/admin/properties/classes/columns'
  | '/v1/admin/properties/subclasses'
  | '/v1/admin/properties/subclasses/order'
  | '/v1/admin/properties/custom'
  | '/v1/admin/properties/custom/order'
  | '/v1/admin/properties/custom/hidden'

/** What names the Class, the Subclass, the property or the choice a change acts on: always the query, never the path */
export type PropertiesQuery = { class?: string; subclass?: string; name?: string; choice?: string }

/**
 * A change, made at once: sent, then the page it answers put where it's read, after any read on its way is cancelled,
 * so an older answer can't land over it. Firm Settings' Classes, which the Default Class is chosen from, are asked again,
 * as a rename or a removal changes them, and so are the Workspace Editor's folder properties (their values, Classes and
 * choices), its search folders' rules and the properties those can name, which name the words too; a folder's access names none. A refusal of a Remove that met a holder the page didn't show, or any `409` or
 * `404`, makes the page read again, as it no longer says what holds what. Gives back the page.
 */
export async function changeProperties(
  api: Api,
  queryClient: QueryClient,
  method: 'POST' | 'PUT' | 'DELETE',
  path: PropertiesPath,
  body?: object,
  query?: PropertiesQuery,
): Promise<A['PropertiesPage']> {
  try {
    const page = await api.send<A['PropertiesPage']>(method, path, body, query)
    await queryClient.cancelQueries({ queryKey: propertiesKeys.page, exact: true })
    queryClient.setQueryData(propertiesKeys.page, page)
    void queryClient.invalidateQueries({ queryKey: settingsKeys.firm })
    void queryClient.invalidateQueries({ queryKey: workspaceKeys.folders, predicate: ({ queryKey }) => queryKey[3] === 'properties' })
    void queryClient.invalidateQueries({ queryKey: workspaceKeys.searchFolders })
    void queryClient.invalidateQueries({ queryKey: workspaceKeys.propertyColumns })
    return page
  } catch (error) {
    if (error instanceof ApiError && (error.status === 409 || error.status === 404)) void queryClient.invalidateQueries({ queryKey: propertiesKeys.page })
    throw error
  }
}

/** What an `in-use` refusal says holds the word: how many of each, the Trash's apart */
interface Holders {
  documents?: unknown
  folders?: unknown
  searchFolders?: unknown
  inTrash?: unknown
  /** The first of the search folders, five at most; none for a Class or a Subclass */
  searchFolderNames?: A['NamedSearchFolder'][]
}

const count = (value: unknown) => (typeof value === 'number' && value > 0 ? value : 0)

/**
 * A Remove's refusal as the page says it: an `in-use` one, which a holder the page didn't show met, as a sentence that
 * names how many of each kind hold the word, the items in the Trash among them, which the list's counts leave out (spec
 * 7.7), and the search folders whose rules name it, up to the five the server names, given as a problem a check found
 * (`{ code, message }`), which Refusal draws as it is; any other as it came. `change` is what was refused: a removal, or
 * a change of the Classes a property applies to.
 */
export function inUseOf(error: unknown, name: string, change: 'removal' | 'classes' = 'removal'): unknown {
  if (!(error instanceof ApiError) || error.code !== 'in-use') return error
  const holders = (error.body ?? {}) as Holders
  const parts = (
    [
      ['admin.settings.properties.holders.documents', count(holders.documents)],
      ['admin.settings.properties.holders.folders', count(holders.folders)],
      ['admin.settings.properties.holders.searchFolders', count(holders.searchFolders)],
      ['admin.settings.properties.holders.inTrash', count(holders.inTrash)],
    ] as const
  )
    .filter(([, n]) => n > 0)
    .map(([key, n]) => plural(key, n))
  if (parts.length === 0) return error
  const message = t(change === 'classes' ? 'admin.settings.properties.property.classesInUse' : 'admin.settings.properties.inUse', { name, holders: inWords(parts) })
  return { code: 'in-use', message: [message, ...namedBy(holders, change)].join(' ') }
}

/** The sentence that names the search folders, if any are named; how many there are in all is in the one before it */
function namedBy({ searchFolderNames: named = [], searchFolders, inTrash }: Holders, change: 'removal' | 'classes'): string[] {
  if (named.length === 0) return []
  const names = named
    .map((one) => {
      const where = [one.in, one.trash ? t('admin.settings.properties.namedInTrash') : null].filter((part) => part !== null).join(', ')
      return where === '' ? one.name : t('admin.settings.properties.named', { name: one.name, where })
    })
    .join(', ')
  // A removal's count of the Trash takes in documents and folders, so only the search folders outside it, which are named
  // first, are sure to be more than those named. A change of the Classes counts search folders alone.
  const known = count(searchFolders) + (change === 'classes' ? count(inTrash) : 0)
  return [known > named.length ? t('admin.settings.properties.namedByFirst', { n: named.length, names }) : t('admin.settings.properties.namedBy', { names })]
}

/** A custom property's kind, as the page names it */
export function kindLabel(kind: A['CustomPropertyKind']): string {
  return t(`admin.settings.properties.kind.${kind}`)
}

export const KINDS: A['CustomPropertyKind'][] = ['TEXT', 'NUMBER', 'DATE', 'YES_NO', 'LIST', 'PERSON']

/** The longest a name may be, in characters as the server counts them (code points): ClassOptions.MAX_LENGTH */
export const NAME_MAX = 235

/** Whether a name is longer than the server takes */
export function tooLong(name: string): boolean {
  return [...name.trim()].length > NAME_MAX
}
