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
import { MessagesProvider } from '../frame/messages'
import { PropertiesForm, type PropertiesFormProps } from './PropertiesForm'

type S = components['schemas']
type Field = S['ProfileField']

function field(over: Partial<Field> & Pick<Field, 'name' | 'label' | 'type'>): Field {
  return { required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, classes: null, ...over }
}

const fields: Field[] = [
  field({ name: 'author', label: 'Author', type: 'string', value: 'Ann' }),
  field({ name: 'title', label: 'Title', type: 'string', value: 'Plan' }),
]
const document = { docNumber: 10377 } as S['DocumentView']

function draw(routes: Routes, props: Partial<PropertiesFormProps> = {}, shown: Field[] = fields) {
  const api = fakeApiOf(routes)
  const onClose = vi.fn()
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ServicesProvider api={api} signedOut={createSignedOut()}>
        <PropertiesForm document={document} classWhenBlank="Letters" fields={shown} onClose={onClose} {...props} />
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

  // The helper's Properties page answers Cancel from onClose unless a save is on its way: the form's own close after a save
  // that went through comes while it still is, onSaved failing or not
  it('a save that went through is still on its way as onSaved runs and the form closes', async () => {
    const order: string[] = []
    const onSaved = vi.fn(() => {
      order.push('saved')
      return Promise.reject(new Error('refresh failed'))
    })
    const { onClose } = draw({ [patch]: { items: fields } }, { onSaved, onSaving: (now) => order.push(`saving ${now}`) })
    onClose.mockImplementation(() => order.push('close'))
    await userEvent.type(screen.getByRole('textbox', { name: /Author/ }), 'ie')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(order).toEqual(['saving true', 'saved', 'close', 'saving false']))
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

  // The properties are read again whenever the person returns to the window, under the open form
  it.each([
    ['limited to another Class', (list: Field[]) => list.map((one) => (one.name === 'title' ? { ...one, classes: ['Invoice'] } : one)), 'not-for-class', "This property doesn't apply to the Class."],
    ['removed', (list: Field[]) => list.filter((one) => one.name !== 'title'), 'unknown', "That isn't a property, or there's no such user, folder or document."],
  ])('keeps the row of a property %s while the form was open, to say why Save was refused', async (_, change, code, said) => {
    const refused = new ApiError(422, 'validation', 'No.', { status: 422, code: 'validation', detail: 'No.', fields: [{ field: 'title', code }] })
    const api = fakeApiOf({ [patch]: refused })
    const client = new QueryClient()
    const signedOut = createSignedOut()
    const form = (shown: Field[]) => (
      <QueryClientProvider client={client}>
        <ServicesProvider api={api} signedOut={signedOut}>
          <PropertiesForm document={document} classWhenBlank="Letters" fields={shown} onClose={vi.fn()} />
        </ServicesProvider>
      </QueryClientProvider>
    )
    const { rerender } = render(form(fields))
    await userEvent.type(screen.getByRole('textbox', { name: /Title/ }), ' B')
    rerender(form(change(fields)))
    expect((screen.getByRole('textbox', { name: /Title/ }) as HTMLInputElement).value).toBe('Plan B')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(screen.getByText(said)).toBeTruthy())
    expect(screen.getByRole('textbox', { name: /Title/ }).getAttribute('aria-invalid')).toBe('true')
    expect(api.callsTo(patch).map((call) => call.body)).toEqual([{ values: { title: 'Plan B' } }])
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
  it('Esc while its PATCH is on its way closes nothing, and the save closes the form when it is done', async () => {
    let release: (value: unknown) => void = () => {}
    const held = new Promise((resolve) => (release = resolve))
    const onSaving = vi.fn()
    const { onClose } = draw({ [patch]: () => held }, { onSaving })
    const author = screen.getByRole('textbox', { name: /Author/ })
    await userEvent.type(author, 'x')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    expect(onSaving.mock.calls).toEqual([[true]])
    author.focus()
    await userEvent.keyboard('{Escape}')
    expect(onClose).not.toHaveBeenCalled()
    release({ items: fields })
    await waitFor(() => expect(onClose).toHaveBeenCalledOnce())
    expect(onSaving.mock.calls).toEqual([[true], [false]])
  })

  it('with submitWhenChanged, Save stays off while a required field has no value, though another changed, and the field says so', async () => {
    const required = [field({ name: 'author', label: 'Author', type: 'string', value: 'Ann' }), field({ name: 'title', label: 'Title', type: 'string', required: true })]
    draw({ [patch]: { items: required } }, { submitWhenChanged: true }, required)
    const save = screen.getByRole('button', { name: 'Save' }) as HTMLButtonElement
    const title = () => screen.getByRole('textbox', { name: /Title/ })
    expect(save.disabled).toBe(true)
    // Nothing is marked before anything changed
    expect(screen.queryByText('This needs a value.')).toBeNull()
    await userEvent.type(screen.getByRole('textbox', { name: /Author/ }), 'x')
    expect(save.disabled).toBe(true)
    // Marked as a refused field is: why Save is off
    expect(screen.getByText('This needs a value.')).toBeTruthy()
    expect(title().getAttribute('aria-invalid')).toBe('true')
    await userEvent.type(title(), 'Plan')
    expect(save.disabled).toBe(false)
    expect(screen.queryByText('This needs a value.')).toBeNull()
    await userEvent.clear(title())
    expect(save.disabled).toBe(true)
    expect(screen.getByText('This needs a value.')).toBeTruthy()
  })

  it('with submitWhenChanged, a required field set to follow its folder has its value, so Save goes on', async () => {
    const folder = { id: 7, name: 'Correspondence', kind: 'folder' as const }
    const required = [field({ name: 'title', label: 'Title', type: 'string', required: true, value: 'Own', source: 'local', overrides: folder })]
    const { api } = draw({ [patch]: { items: required } }, { submitWhenChanged: true }, required)
    const save = screen.getByRole('button', { name: 'Save' }) as HTMLButtonElement
    expect(save.disabled).toBe(true)
    await userEvent.click(screen.getByRole('button', { name: 'Follow Folder: Title' }))
    expect(save.disabled).toBe(false)
    expect(screen.queryByText('This needs a value.')).toBeNull()
    await userEvent.click(save)
    await waitFor(() => expect(api.callsTo(patch).map((call) => call.body)).toEqual([{ values: { title: null } }]))
  })

  it('with onProblem, a refusal goes to it and not to a toast; a field it marks is said so', async () => {
    const refused = new ApiError(422, 'validation', 'No.', { status: 422, code: 'validation', detail: 'No.', fields: [{ field: 'author', code: 'too-long' }] })
    const onProblem = vi.fn()
    draw({ [patch]: refused }, { onProblem })
    await userEvent.type(screen.getByRole('textbox', { name: /Author/ }), 'x')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(onProblem).toHaveBeenLastCalledWith({ message: 'That is too long.', marksFields: true }))
    expect(onProblem.mock.calls[0]).toEqual([null])
    expect(screen.queryByRole('status')).toBeNull()
  })

  it('with onProblem, a refusal that marks no field gives the catalogue message', async () => {
    const held = new ApiError(409, 'conflict', 'Held.', null)
    const onProblem = vi.fn()
    draw({ [patch]: held }, { onProblem })
    await userEvent.type(screen.getByRole('textbox', { name: /Author/ }), 'x')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(onProblem).toHaveBeenCalledTimes(2))
    expect(onProblem.mock.calls[1]![0]).toMatchObject({ marksFields: false })
  })

  it("says a refusal in the app's own words, from its catalogue", async () => {
    const held = new ApiError(409, 'conflict', 'Held.', null)
    const onProblem = vi.fn()
    const api = fakeApiOf({ [patch]: held })
    render(
      <QueryClientProvider client={new QueryClient()}>
        <ServicesProvider api={api} signedOut={createSignedOut()}>
          <MessagesProvider lookup={(key) => (key === 'problems.conflict' ? 'Someone has it checked out.' : undefined)}>
            <PropertiesForm document={document} classWhenBlank="Letters" fields={fields} onClose={vi.fn()} onProblem={onProblem} />
          </MessagesProvider>
        </ServicesProvider>
      </QueryClientProvider>,
    )
    await userEvent.type(screen.getByRole('textbox', { name: /Author/ }), 'x')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(onProblem).toHaveBeenLastCalledWith({ message: 'Someone has it checked out.', marksFields: false }))
  })

  it('a foot is drawn beside the buttons of a dialog', () => {
    draw({}, { inDialog: true, foot: <p>Nothing doing</p> })
    expect(screen.getByText('Nothing doing')).toBeTruthy()
  })

  it('draws the buttons in no wrapper of their own without a foot', () => {
    draw({}, { inDialog: true })
    expect(screen.getByRole('button', { name: 'Save' }).closest('[class*="propertyFormFoot"]')).toBeNull()
    expect(screen.getByRole('button', { name: 'Save' }).parentElement?.parentElement?.tagName).toBe('FORM')
  })

  it('a null foot still makes the buttons the sticky row', () => {
    draw({}, { inDialog: true, foot: null })
    expect(screen.getByRole('button', { name: 'Save' }).closest('[class*="propertyFormFoot"]')).toBeTruthy()
  })
})
