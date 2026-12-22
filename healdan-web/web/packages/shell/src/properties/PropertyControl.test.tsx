// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useState } from 'react'
import { describe, expect, it } from 'vitest'
import type { components } from '@healdan/api'
import { fakeApiOf } from '../../../api/src/test/fakeApi'
import { createSignedOut } from '../signedOut'
import { ServicesProvider } from '../services'
import { PropertyControl } from './PropertyControl'

type Field = components['schemas']['ProfileField']

const author: Field = {
  name: 'author',
  label: 'Author',
  type: 'user',
  required: false,
  editable: true,
  value: { id: 3, name: 'Jamie Clarke' },
  source: null,
  inheritedFrom: null,
  overrides: null,
  options: null,
  classes: null,
}

// A caller of its own, with no personName: the control names the person picked itself
function Standalone() {
  const [draft, setDraft] = useState('3')
  return <PropertyControl field={author} draft={draft} onChange={setDraft} />
}

describe('PropertyControl', () => {
  it('names the person picked, not the one the field opened with, when the caller gives no name', async () => {
    const api = fakeApiOf({ 'GET /v1/users': { items: [{ id: 7, username: 'pat', name: 'Pat Example' }], offset: 0, limit: 20, total: 1 } })
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <ServicesProvider api={api} signedOut={createSignedOut()}>
          <Standalone />
        </ServicesProvider>
      </QueryClientProvider>,
    )
    const field = screen.getByRole('combobox', { name: 'Author' }) as HTMLInputElement
    expect(field.value).toBe('Jamie Clarke')
    await userEvent.clear(field)
    await userEvent.type(field, 'pa')
    await within(await screen.findByRole('listbox')).findByRole('option', { name: 'Pat Example' })
    await userEvent.click(screen.getByRole('option', { name: 'Pat Example' }))
    expect(field.value).toBe('Pat Example')
  })
})
