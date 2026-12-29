// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { CheckGroup, FiltersGroup } from '@healdan/ui'
import { ClientPicker, type HeldClient } from '../pickers/ClientPicker'
import { PersonPicker } from '../pickers/PersonPicker'
import { t } from '../strings'

type A = adminComponents['schemas']

export interface MatterFiltersProps {
  client: HeldClient | null
  onClientChange: (client: A['ClientBrief'] | null) => void
  /** Every Store */
  stores: readonly { id: number; name: string }[]
  /** What a ticked Store that `stores` lacks is called: still being read, or gone */
  storeName: (id: number) => string
  /** The Stores ticked, by id; none is every Store */
  storeIds: readonly number[]
  onStoresChange: (storeIds: number[]) => void
  owner: A['PersonBrief'] | null
  onOwnerChange: (owner: A['PersonBrief'] | null) => void
}

/**
 * The Matters list's filters, in its Filters pane (spec 8.3, 7.2): Store, a tick box for each, as there are few; Client and
 * Owner, searches, as either can grow long, Owner finding people who have left too.
 */
export function MatterFilters({ client, onClientChange, stores, storeName, storeIds, onStoresChange, owner, onOwnerChange }: MatterFiltersProps) {
  // A ticked Store that isn't one any more, or isn't read yet, stays offered, so it can be unticked
  const gone = storeIds.filter((id) => !stores.some((store) => store.id === id)).map((id) => ({ id, name: storeName(id) }))
  return (
    <>
      <FiltersGroup>
        <CheckGroup
          label={t('admin.matters.store')}
          choices={[...stores, ...gone].map((store) => ({ value: String(store.id), label: store.name }))}
          value={storeIds.map(String)}
          onChange={(next) => onStoresChange(next.map(Number))}
        />
      </FiltersGroup>
      <FiltersGroup>
        <ClientPicker value={client} onChange={onClientChange} />
      </FiltersGroup>
      <FiltersGroup>
        {/* People who have left too: their matters stay theirs, and finding those is what the filter is often for */}
        <PersonPicker label={t('admin.matters.owner')} accounts="all" value={owner} onChange={onOwnerChange} />
      </FiltersGroup>
    </>
  )
}
