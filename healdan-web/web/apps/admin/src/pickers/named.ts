// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { useUser } from '../people/queries'
import { t } from '../strings'
import { useMatter } from '../workspace/queries'

type A = adminComponents['schemas']

// What a filter's address names by id, by name, for its search box after a reload: the Audit Trail's Person and Matter,
// and Checked Out's and Signed In's

/**
 * The person the address names by id, by name, for the Person box after a reload: asked under their page's key while
 * nothing was picked here (`ask`), and "Person 7" when the server can't name them, as for an account that has gone, so the
 * box never looks empty while the filter holds
 */
export function usePersonNamed(id: number | undefined, ask: boolean): A['PersonBrief'] | null {
  const asked = useUser(id ?? -1, ask && id !== undefined)
  if (id === undefined) return null
  if (asked.data?.id === id) return { id, username: asked.data.username, name: asked.data.name }
  return asked.isError ? { id, username: '', name: t('admin.audit.personById', { id }) } : null
}

/** The matter the address names by id, by number and name, for the Matter box, as usePersonNamed names a person */
export function useMatterNamed(id: number | undefined, ask: boolean): A['MatterBrief'] | null {
  const asked = useMatter(id ?? -1, ask && id !== undefined)
  if (id === undefined) return null
  if (asked.data?.id === id) return { id, number: asked.data.number, name: asked.data.name }
  // Known by its id alone: no number, so the box shows the name alone
  return asked.isError ? { id, number: '', name: t('admin.audit.matterById', { id }) } : null
}
