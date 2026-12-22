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
  return { required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, classes: null, ...over }
}

const fields: Field[] = [
  field({ name: 'client', label: 'Client', type: 'string', editable: false, value: 'Smoke Client' }),
  field({ name: 'documentType', label: 'Document Type', type: 'string', required: true }),
  field({ name: 'privileged', label: 'Privileged', type: 'boolean' }),
]

function draw(onSubmit: (values: Record<string, unknown>) => Promise<Map<string, string> | void>, submitWhenChanged = false, listed = fields, classWhenBlank = 'Letters') {
  const api = fakeApiOf({})
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ServicesProvider api={api} signedOut={createSignedOut()}>
        <FieldsForm fields={listed} classWhenBlank={classWhenBlank} submitLabel="Save" onSubmit={onSubmit} onCancel={() => {}} submitWhenChanged={submitWhenChanged} />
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

describe('FieldsForm by Class', () => {
  const options = ['Invoice', 'Letters'].map((value) => ({ value, label: value, class: null }))
  const byClass = (docClass: string | null): Field[] => [
    field({ name: 'docclass', label: 'Class', type: 'string', value: docClass, options }),
    field({ name: 'invoiceno', label: 'Invoice No', type: 'string', classes: ['Invoice'] }),
  ]
  const invoiceNo = () => screen.queryByRole('textbox', { name: 'Invoice No' })
  const choose = (value: string) => userEvent.selectOptions(screen.getByRole('combobox', { name: 'Class' }), value)
  const save = () => userEvent.click(screen.getByRole('button', { name: 'Save' }))

  it('shows a property only for its Class', () => {
    draw(vi.fn(), false, byClass('Letters'))
    expect(invoiceNo()).toBeNull()
  })

  it('a field follows the Class as it is changed', async () => {
    draw(vi.fn(), false, byClass('Letters'))
    await choose('Invoice')
    expect((invoiceNo() as HTMLInputElement).value).toBe('')
    await choose('Letters')
    expect(invoiceNo()).toBeNull()
  })

  it('a field that left the form is not sent', async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined)
    draw(onSubmit, false, byClass('Letters'))
    await choose('Invoice')
    await userEvent.type(invoiceNo()!, 'INV-7')
    await choose('Letters')
    await save()
    await waitFor(() => expect(onSubmit).toHaveBeenCalledWith({}))
    // It comes back empty: what was typed went with it
    await choose('Invoice')
    expect((invoiceNo() as HTMLInputElement).value).toBe('')
  })

  it('a field that came in and stayed empty is not sent', async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined)
    draw(onSubmit, false, byClass('Letters'))
    await choose('Invoice')
    await save()
    await waitFor(() => expect(onSubmit).toHaveBeenCalledWith({ docclass: 'Invoice' }))
  })

  it("a blank Class uses the folder's", () => {
    draw(vi.fn(), false, byClass(null), 'Invoice')
    expect(invoiceNo()).toBeTruthy()
  })

  it('Follow Folder on the Class shows the fields of the Class the folder gives', async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined)
    const own = { source: 'local' as const, overrides: { id: 7, name: 'Bills', kind: 'folder' as const } }
    draw(onSubmit, false, [{ ...byClass('Letters')[0]!, ...own }, byClass('Letters')[1]!, field({ name: 'reply', label: 'Reply By', type: 'string', classes: ['Letters'] })], 'Invoice')
    expect(invoiceNo()).toBeNull()
    await userEvent.type(screen.getByRole('textbox', { name: 'Reply By' }), 'Friday')
    await userEvent.click(screen.getByRole('button', { name: 'Follow Folder: Class' }))
    expect(screen.queryByRole('textbox', { name: 'Reply By' })).toBeNull()
    await userEvent.type(invoiceNo()!, 'INV-7')
    await save()
    await waitFor(() => expect(onSubmit).toHaveBeenCalledWith({ docclass: null, invoiceno: 'INV-7' }))
  })

  it('picks No for a yes-or-no a new Class brings in, which may keep a hidden Yes', async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined)
    draw(onSubmit, false, [byClass('Letters')[0]!, field({ name: 'privileged', label: 'Privileged', type: 'boolean', classes: ['Invoice'] })])
    await choose('Invoice')
    const privileged = screen.getByRole('combobox', { name: 'Privileged' }) as HTMLSelectElement
    expect(privileged.value).toBe('')
    await userEvent.selectOptions(privileged, 'No')
    await save()
    await waitFor(() => expect(onSubmit).toHaveBeenCalledWith({ docclass: 'Invoice', privileged: false }))
  })

  it("doesn't wait for a required field a new Class brings in, which may keep a hidden value", async () => {
    draw(vi.fn(), true, [byClass('Letters')[0]!, field({ name: 'invoiceno', label: 'Invoice No', type: 'string', required: true, classes: ['Invoice'] })])
    await choose('Invoice')
    expect(screen.getByRole('textbox', { name: /Invoice No/ })).toBeTruthy()
    expect((screen.getByRole('button', { name: 'Save' }) as HTMLButtonElement).disabled).toBe(false)
  })

  it("leaves a required field of another Class out of what Save waits for", async () => {
    const listed = [...byClass('Letters').slice(0, 1), field({ name: 'invoiceno', label: 'Invoice No', type: 'string', required: true, classes: ['Invoice'] }), field({ name: 'memo', label: 'Memo', type: 'string' })]
    draw(vi.fn(), true, listed)
    await userEvent.type(screen.getByRole('textbox', { name: 'Memo' }), 'x')
    expect((screen.getByRole('button', { name: 'Save' }) as HTMLButtonElement).disabled).toBe(false)
  })
})
