// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import type { components } from '@healdan/api'
import { fakeApiOf } from '../../../api/src/test/fakeApi'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createSignedOut } from '../signedOut'
import { ServicesProvider } from '../services'
import { FieldsForm } from './FieldsForm'

type Field = components['schemas']['ProfileField']

function field(over: Partial<Field> & Pick<Field, 'name' | 'label' | 'type'>): Field {
  return { required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, ...over }
}

const fields: Field[] = [
  field({ name: 'client', label: 'Client', type: 'string', editable: false, value: 'Smoke Client' }),
  field({ name: 'documentType', label: 'Document Type', type: 'string', required: true }),
  field({ name: 'privileged', label: 'Privileged', type: 'boolean' }),
]

function draw(onSubmit: (values: Record<string, unknown>) => Promise<Map<string, string> | void>, submitWhenChanged = false) {
  const api = fakeApiOf({})
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ServicesProvider api={api} signedOut={createSignedOut()}>
        <FieldsForm fields={fields} submitLabel="Save" onSubmit={onSubmit} onCancel={() => {}} submitWhenChanged={submitWhenChanged} />
      </ServicesProvider>
    </QueryClientProvider>,
  )
}

describe('FieldsForm', () => {
  it('Save is off until a value changes, with submitWhenChanged', async () => {
    draw(vi.fn().mockResolvedValue(undefined), true)
    const save = screen.getByRole('button', { name: 'Save' }) as HTMLButtonElement
    expect(save.disabled).toBe(true)
    await userEvent.type(screen.getByRole('textbox', { name: /Document Type/ }), 'Memo')
    expect(save.disabled).toBe(false)
  })

  it('shows the error the submit gives back under its field', async () => {
    const onSubmit = vi.fn().mockResolvedValue(new Map([['documentType', 'Give the type of the document.']]))
    draw(onSubmit)
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(screen.getByText('Give the type of the document.')).toBeTruthy())
    expect(onSubmit).toHaveBeenCalledWith({})
  })

  it('hands over only what was typed', async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined)
    draw(onSubmit)
    await userEvent.type(screen.getByRole('textbox', { name: /Document Type/ }), 'Correspondence')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(onSubmit).toHaveBeenCalledWith({ documentType: 'Correspondence' }))
  })

  it('draws a read-only field as text, with no control and no value', async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined)
    draw(onSubmit)
    expect(screen.getByText('Smoke Client')).toBeTruthy()
    expect(screen.queryByRole('textbox', { name: /Client/ })).toBeNull()
    await userEvent.type(screen.getByRole('textbox', { name: /Document Type/ }), 'Memo')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(onSubmit).toHaveBeenCalledWith({ documentType: 'Memo' }))
  })
})
