// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery, type QueryClient } from '@tanstack/react-query'
import { apiPath, type adminComponents, type Api } from '@healdan/api'
import { ASK_ON_RETURN, useApi } from '@healdan/shell'
import { adminKey } from '../queries'

type A = adminComponents['schemas']

/** The Detail Levels tab's key, which the Server Log's tabs read too, for the count in its name */
export const levelsKey = adminKey('/v1/admin/log/levels')

/** The parts of the server whose detail level was changed (Stage 2 spec 7.13), asked again on each return to the window */
export function useLogLevels() {
  const api = useApi()
  return useQuery({
    queryKey: levelsKey,
    queryFn: ({ signal }) => api.get<A['LogLevels']>('/v1/admin/log/levels', undefined, { signal }),
    meta: ASK_ON_RETURN,
  })
}

/** The tab as a change answered it, put where it's read, after any read on its way is cancelled */
async function answered(queryClient: QueryClient, levels: A['LogLevels']): Promise<A['LogLevels']> {
  await queryClient.cancelQueries({ queryKey: levelsKey, exact: true })
  queryClient.setQueryData(levelsKey, levels)
  return levels
}

/** Sets a part's level (`PUT /log/levels/{logger}`), the name as one segment of the path, and gives back the tab as it is now */
export async function setLevel(api: Api, queryClient: QueryClient, logger: string, level: A['LogLevelName']): Promise<A['LogLevels']> {
  return answered(queryClient, await api.send<A['LogLevels']>('PUT', apiPath`/v1/admin/log/levels/${logger}`, { level } satisfies A['LogLevelChange']))
}

/** Puts a part back at the level it shipped with (`DELETE /log/levels/{logger}`), and gives back the tab as it is now */
export async function resetLevel(api: Api, queryClient: QueryClient, logger: string): Promise<A['LogLevels']> {
  return answered(queryClient, await api.send<A['LogLevels']>('DELETE', apiPath`/v1/admin/log/levels/${logger}`))
}

/** The levels a part can be set to: what the server offers, never quieter than Error, nor anything it doesn't name */
export const LEVELS: readonly A['LogLevelName'][] = ['ERROR', 'WARN', 'INFO', 'DEBUG', 'TRACE']

/** The longest name a part may have, as the server takes one */
export const MAX_PART = 245

/** A part's name as the server takes one: Java identifiers joined by dots, `$` allowed, never the root */
const PART = /^[A-Za-z_$][A-Za-z0-9_$]*(\.[A-Za-z_$][A-Za-z0-9_$]*)*$/

/** Whether a part may be set to the level: never Debug or Trace on a name with no dot (`org`), which covers too much of the server */
export function levelFits(name: string, level: A['LogLevelName']): boolean {
  return name.trim().includes('.') || (level !== 'DEBUG' && level !== 'TRACE')
}

/**
 * What's wrong with a part's name typed, at the level chosen, as the server would say it, as a catalogue key; undefined
 * for nothing typed or a name it takes
 */
export function partProblem(name: string, level?: A['LogLevelName']): 'admin.addPart.root' | 'admin.addPart.nameBad' | 'admin.addPart.tooLong' | 'admin.addPart.narrower' | undefined {
  const trimmed = name.trim()
  if (trimmed === '') return undefined
  if (trimmed.toLowerCase() === 'root') return 'admin.addPart.root'
  if (trimmed.length > MAX_PART) return 'admin.addPart.tooLong'
  if (!PART.test(trimmed)) return 'admin.addPart.nameBad'
  return level !== undefined && !levelFits(trimmed, level) ? 'admin.addPart.narrower' : undefined
}
