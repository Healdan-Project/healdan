// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQuery } from '@tanstack/react-query'
import type { components } from '@healdan/api'
import { keys } from '../queries'
import { useApi } from '../services'
import type { PropertyColumn } from './propertyColumns'

type S = components['schemas']

/**
 * Every custom property a list whose documents come from anywhere offers as a column (property columns in mixed lists spec
 * §4): Search, Recent, Checked Out, a search folder and the page of one document. Undefined while they're asked for, and
 * when they couldn't be had: the list then draws its built-in columns, and nothing waits. Not `enabled`, it asks nothing.
 */
export function useAllPropertyColumns(enabled = true): PropertyColumn[] | undefined {
  const api = useApi()
  const { data } = useQuery({
    queryKey: keys.allPropertyColumns,
    queryFn: () => api.get<S['OfferedPropertyColumns']>('/v1/properties/columns', { all: true }),
    enabled,
  })
  return data?.columns
}
