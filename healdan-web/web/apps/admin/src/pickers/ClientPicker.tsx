// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { PickField, type PickFieldOption } from '@healdan/ui'
import { t } from '../strings'
import { useClientSearch } from './useClientSearch'

type A = adminComponents['schemas']

/** A client a box holds: with no number when it's known only by its id, as one that has gone */
export type HeldClient = Omit<A['ClientBrief'], 'number'> & { number?: number }

export interface ClientPickerProps {
  /** Client, unless said otherwise */
  label?: string
  required?: boolean
  error?: string
  /** The client the field holds, or null */
  value: HeldClient | null
  onChange: (client: A['ClientBrief'] | null) => void
  /** What is typed as a search, as it changes ('' while the box shows the client it holds), as New Client… starts from it */
  onTextChange?: (text: string) => void
}

/** A client as a picker names it: its number, then its name, or its name alone when it has no number here */
export function clientLabel(client: HeldClient): string {
  if (client.number === undefined) return client.name
  return t('admin.client.label', { number: client.number, name: client.name })
}

function optionOf(client: HeldClient): PickFieldOption {
  return { id: String(client.id), label: clientLabel(client), icon: 'building' }
}

/**
 * A client, found as it is typed (spec 7.2: anything that can grow long is a search): by its number or its name, each
 * offered as `1001 – Saltmarsh Shipping Ltd`, through useClientSearch.
 */
export function ClientPicker({ label = t('admin.client.field'), required, error, value, onChange, onTextChange }: ClientPickerProps) {
  const [text, setText] = useState('')
  const picked = value && optionOf(value)
  const { clients } = useClientSearch(text)
  const byId = new Map(clients.map((client) => [String(client.id), client]))
  return (
    <PickField
      label={label}
      required={required}
      error={error}
      value={picked}
      options={clients.map(optionOf)}
      // The box shows the label of what is picked, which is no search
      onTextChange={(next) => {
        const searched = next === picked?.label ? '' : next
        setText(searched)
        onTextChange?.(searched)
      }}
      // PickField hands on only an option it offered, other than the one it holds
      onChange={(next) => {
        if (next === null) return onChange(null)
        const client = byId.get(next.id)
        if (client) onChange({ id: client.id, number: client.number, name: client.name })
      }}
    />
  )
}
