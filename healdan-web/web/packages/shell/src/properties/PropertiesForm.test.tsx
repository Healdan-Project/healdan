// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { ApiError, type components } from '@healdan/api'
import { fakeApiOf, type Routes } from '../../../api/src/test/fakeApi'
import { createSignedOut } from '../signedOut'
import { ServicesProvider } from '../services'
import { PropertiesForm } from './PropertiesForm'

type S = components['schemas']
type Field = S['ProfileField']

function field(over: Partial<Field> & Pick<Field, 'name' | 'label' | 'type'>): Field {
  return { required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, ...over }
}

const fields: Field[] = [
  field({ name: 'author', label: 'Author', type: 'string', value: 'Ann' }),
  field({ name: 'title', label: 'Title', type: 'string', value: 'Plan' }),
]
const document = { docNumber: 10377 } as S['DocumentView']

function draw(routes: Routes, props: { onSaved?: () => void | Promise<void>; submitWhenChanged?: boolean } = {}) {
  const api = fakeApiOf(routes)
  const onClose = vi.fn()
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ServicesProvider api={api} signedOut={createSignedOut()}>
        <PropertiesForm document={document} fields={fields} onClose={onClose} {...props} />
      </ServicesProvider>
    </QueryClientProvider>,
  )
  return { api, onClose }
}

const patch = 'PATCH /v1/documents/10377/properties'

describe('PropertiesForm', () => {
  it('sends only what changed, then calls onSaved', async () => {
    const onSaved = vi.fn()
    const { api, onClose } = draw({ [patch]: { items: fields } }, { onSaved })
    await userEvent.type(screen.getByRole('textbox', { name: /Author/ }), 'ie')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(onClose).toHaveBeenCalledOnce())
    expect(api.callsTo(patch).map((call) => call.body)).toEqual([{ values: { author: 'Annie' } }])
    expect(onSaved).toHaveBeenCalledOnce()
  })

  it('closes once the save went through, even when onSaved fails', async () => {
    const onSaved = vi.fn().mockRejectedValue(new Error('refresh failed'))
    const { api, onClose } = draw({ [patch]: { items: fields } }, { onSaved })
    await userEvent.type(screen.getByRole('textbox', { name: /Author/ }), 'ie')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(onClose).toHaveBeenCalledOnce())
    expect(api.callsTo(patch)).toHaveLength(1)
  })

  it('a 422 marks each refused field and calls no onSaved', async () => {
    const onSaved = vi.fn()
    const refused = new ApiError(422, 'validation', 'No.', { status: 422, code: 'validation', detail: 'No.', fields: [{ field: 'author', code: 'too-long' }] })
    const { onClose } = draw({ [patch]: refused }, { onSaved })
    await userEvent.type(screen.getByRole('textbox', { name: /Author/ }), 'x')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(screen.getByText('That is too long.')).toBeTruthy())
    expect(onSaved).not.toHaveBeenCalled()
    expect(onClose).not.toHaveBeenCalled()
  })

  it('Save is off while its PATCH is on its way', async () => {
    let release: (value: unknown) => void = () => {}
    const held = new Promise((resolve) => (release = resolve))
    const { api } = draw({ [patch]: () => held })
    await userEvent.type(screen.getByRole('textbox', { name: /Author/ }), 'x')
    const save = screen.getByRole('button', { name: 'Save' })
    await userEvent.click(save)
    await waitFor(() => expect((save as HTMLButtonElement).disabled).toBe(true))
    await userEvent.click(save)
    expect(api.callsTo(patch)).toHaveLength(1)
    release({ items: fields })
  })
})
