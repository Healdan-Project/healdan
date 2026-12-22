// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClientProvider } from '@tanstack/react-query'
import { ApiError, type components } from '@healdan/api'
import { createQueryClient, createSignedOut, MessagesProvider, ServicesProvider } from '@healdan/shell'
import { describe, expect, it, vi } from 'vitest'
import { expectNoPageAxeViolations } from '../../../../packages/ui/src/test/axe'
import type { PageMessage, PropertiesRequest } from '../bridge'
import { problemLookup } from '../strings'
import { fakeApi, fieldsPage, lease, letter, page, problem, type Routes } from '../test/fakeApi'
import { PropertiesPage } from './PropertiesPage'

type S = components['schemas']

function field(over: Partial<S['ProfileField']> & Pick<S['ProfileField'], 'name' | 'label'>): S['ProfileField'] {
  return { type: 'string', required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, classes: null, ...over }
}

/** What the server lists for the letter: Client and Matter read-only, then Author and Description to type in */
const properties: S['ProfileField'][] = [
  field({ name: 'client', label: 'Client', editable: false, value: '1 – Smoke Client', source: 'inherited' }),
  field({ name: 'matter', label: 'Matter', editable: false, value: '1.1 – Smoke Matter', source: 'inherited' }),
  field({ name: 'author', label: 'Author', value: 'Jane Smith', source: 'local' }),
  field({ name: 'description', label: 'Description', value: 'A letter', source: 'local' }),
]

const patch = 'PATCH /v1/documents/12/properties'

/** Draws the page; `request` is the helper's, which by default comes at once and names the letter */
function draw(routes: Routes = {}, request: PropertiesRequest = { docNumber: 12 }) {
  const signedOut = createSignedOut()
  const api = fakeApi({ 'GET /v1/documents/12/properties': fieldsPage(properties), ...routes }, signedOut.mark)
  const send = vi.fn<(message: PageMessage) => void>()
  render(
    <ServicesProvider api={api} signedOut={signedOut}>
      <QueryClientProvider client={createQueryClient({ retry: false })}>
        <MessagesProvider lookup={problemLookup}>
          <PropertiesPage bridge={{ request: Promise.resolve(request), send }} />
        </MessagesProvider>
      </QueryClientProvider>
    </ServicesProvider>,
  )
  return { api, send }
}

const author = () => screen.findByRole('textbox', { name: /Author/ })
const save = () => screen.getByRole('button', { name: 'Save' }) as HTMLButtonElement
const SESSION_END = ['/api/v1/session', { method: 'DELETE', credentials: 'same-origin', keepalive: true, headers: { 'X-Healdan-Client': 'web' } }]

describe('The Properties page', () => {
  it('shows the kind icon, the name and #12 · v1.0 · 21 KB, and focuses the first editable field', async () => {
    draw()
    const input = await author()
    expect(screen.getByRole('heading', { level: 1, name: letter.name })).toBeTruthy()
    expect(screen.getByText('#12 · v1.0 · 21 KB')).toBeTruthy()
    expect(document.querySelector('header svg')).toBeTruthy()
    // Client and Matter are read-only text, not fields
    expect(screen.getByText('1 – Smoke Client')).toBeTruthy()
    expect(screen.queryByRole('textbox', { name: /Client/ })).toBeNull()
    await waitFor(() => expect(document.activeElement).toBe(input))
  })

  it("writes the file's version, as the native window, the Open page and the User app do, not the newest row's", async () => {
    // A Properties save made 1.1, which kept 1.0's file
    draw({ 'GET /v1/documents/12': { ...letter, version: '1.1', fileVersion: '1.0' } })
    await author()
    expect(screen.getByText('#12 · v1.0 · 21 KB')).toBeTruthy()
  })

  it('has Save off until a value changes; Save sends the PATCH, then saved', async () => {
    const fetch = vi.mocked(globalThis.fetch)
    const { api, send } = draw({ [patch]: page(properties) })
    await userEvent.type(await author(), ' Jr')
    expect(save().disabled).toBe(false)
    await userEvent.clear(await author())
    await userEvent.type(await author(), 'Jane Smith')
    expect(save().disabled).toBe(true)

    await userEvent.type(await author(), ' Jr')
    await userEvent.click(save())
    await waitFor(() => expect(send.mock.calls).toEqual([[{ type: 'saved' }]]))
    expect(api.callsTo(patch).map((call) => call.body)).toEqual([{ values: { author: 'Jane Smith Jr' } }])
    expect(fetch.mock.calls).toEqual([SESSION_END])
    // The form is gone, so nothing can be saved twice while the helper closes the window
    expect(await screen.findByText('Saved.')).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
  })

  it('keeps its buttons on the sticky foot with no problem showing', async () => {
    draw()
    await author()
    expect(save().closest('[class*="propertyFormFoot"]')).toBeTruthy()
  })

  it('keeps Save off while a required field has no value, and marks it', async () => {
    draw({ 'GET /v1/documents/12/properties': page([...properties, field({ name: 'title', label: 'Title', required: true })]) })
    await userEvent.type(await author(), 'x')
    expect(save().disabled).toBe(true)
    expect(screen.getByRole('textbox', { name: /Title/ }).getAttribute('aria-invalid')).toBe('true')
    expect(screen.getByText('This needs a value.')).toBeTruthy()
    await userEvent.type(screen.getByRole('textbox', { name: /Title/ }), 'Plan')
    expect(save().disabled).toBe(false)
  })

  it('presses Save on Enter in a single-line field when Save is on, and not when it is off', async () => {
    const { api, send } = draw({ [patch]: page(properties) })
    await userEvent.type(await author(), '{Enter}')
    expect(api.callsTo(patch)).toHaveLength(0)
    expect(send).not.toHaveBeenCalled()

    await userEvent.type(await author(), ' Jr{Enter}')
    await waitFor(() => expect(send.mock.calls).toEqual([[{ type: 'saved' }]]))
    expect(api.callsTo(patch)).toHaveLength(1)
  })

  it("doesn't save on Enter in another of the form's inputs, a yes/no box here, though Save is on", async () => {
    const { api, send } = draw({ 'GET /v1/documents/12/properties': page([...properties, field({ name: 'urgent', label: 'Urgent', type: 'boolean' })]), [patch]: page(properties) })
    await userEvent.type(await author(), ' Jr')
    expect(save().disabled).toBe(false)
    const box = screen.getByRole('checkbox', { name: /Urgent/ })
    box.focus()
    await userEvent.keyboard('{Enter}')
    expect(api.callsTo(patch)).toHaveLength(0)
    expect(send).not.toHaveBeenCalled()
  })

  it("marks a refused value, says so in the foot, and sends nothing", async () => {
    const refused = new ApiError(422, 'validation', 'No.', { status: 422, code: 'validation', detail: 'No.', fields: [{ field: 'author', code: 'too-long' }] })
    const { send } = draw({ [patch]: refused })
    await userEvent.type(await author(), 'x')
    await userEvent.click(save())
    expect(await screen.findByText("Healdan didn't take some of the values: see the fields marked.")).toBeTruthy()
    expect(screen.getByText('That is too long.')).toBeTruthy()
    expect(send).not.toHaveBeenCalled()
    // The next try clears the line
    await userEvent.type(await author(), 'x')
    await userEvent.click(save())
    await waitFor(() => expect(screen.getAllByText("Healdan didn't take some of the values: see the fields marked.")).toHaveLength(1))
  })

  it("shows another refusal's message in the foot, and stays", async () => {
    const { send } = draw({ [patch]: problem(409, 'conflict') })
    await userEvent.type(await author(), 'x')
    await userEvent.click(save())
    expect((await screen.findByRole('alert')).textContent).toBe('Something went wrong.')
    expect(send).not.toHaveBeenCalled()
  })

  it('says a document nobody may change can\'t be changed, with only Close, which sends cancel', async () => {
    const readOnly = properties.map((one) => ({ ...one, editable: false }))
    const { send } = draw({ 'GET /v1/documents/10412/properties': page(readOnly), [`GET /v1/documents/10412`]: lease }, { docNumber: 10412 })
    expect(await screen.findByText("These properties can't be changed now: you may not edit this document, or it's checked out to someone else.")).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Cancel' })).toBeNull()
    expect(screen.queryByRole('textbox')).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    expect(send.mock.calls).toEqual([[{ type: 'cancel' }]])
  })

  it("shows the server's message and Close for a document that can't be read", async () => {
    const { send } = draw({ 'GET /v1/documents/12': problem(404, 'not-found') })
    expect(await screen.findByText("Not found, or you can't see it.")).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    expect(send.mock.calls).toEqual([[{ type: 'cancel' }]])
  })

  it('treats doc # 0 as no document and never asks for it', async () => {
    const { api } = draw({}, { docNumber: 0 })
    expect(await screen.findByText("Not found, or you can't see it.")).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Close' })).toBeTruthy()
    expect(api.calls.filter((call) => call.path.startsWith('/v1/documents'))).toEqual([])
  })

  it('Cancel and Esc send cancel, and Esc answers once', async () => {
    const { send } = draw()
    await userEvent.type(await author(), 'x')
    await userEvent.keyboard('{Escape}')
    expect(send.mock.calls).toEqual([[{ type: 'cancel' }]])
  })

  it('Esc while the save is on its way answers nothing, and the save then answers saved', async () => {
    let release: (value: unknown) => void = () => {}
    const { send } = draw({ [patch]: () => new Promise((resolve) => (release = resolve)) })
    await userEvent.type(await author(), ' Jr')
    await userEvent.click(save())
    await waitFor(() => expect(save().disabled).toBe(true))
    // From a field, where the form sees it first, and from the page, as when the pressed Save took the focus with it
    ;(await author()).focus()
    await userEvent.keyboard('{Escape}')
    fireEvent.keyDown(document.body, { key: 'Escape' })
    expect(send).not.toHaveBeenCalled()
    release(page(properties))
    await waitFor(() => expect(send.mock.calls).toEqual([[{ type: 'saved' }]]))
  })

  it("Cancel and Esc still answer when the saved message couldn't be sent", async () => {
    for (const press of [() => userEvent.click(screen.getByRole('button', { name: 'Cancel' })), () => userEvent.keyboard('{Escape}')]) {
      const { send } = draw({ [patch]: page(properties) })
      send.mockImplementationOnce(() => {
        throw new Error('The web view went away')
      })
      await userEvent.type(await author(), ' Jr')
      await userEvent.click(save())
      // The save worked, but the helper didn't hear of it: the window stays, and says something went wrong
      expect(await screen.findByRole('alert')).toBeTruthy()
      ;(await author()).focus()
      await press()
      expect(send.mock.calls).toEqual([[{ type: 'saved' }], [{ type: 'cancel' }]])
      cleanup()
    }
  })

  it('Cancel sends cancel', async () => {
    const { send } = draw()
    await author()
    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(send.mock.calls).toEqual([[{ type: 'cancel' }]])
  })

  it('has no accessibility violations', async () => {
    draw()
    await author()
    await expectNoPageAxeViolations(document, 'Healdan Helper')
    expect(within(document.body).getByRole('heading', { level: 1 })).toBeTruthy()
  })
})

describe('The Properties page by Class', () => {
  it("shows a property only for the document's Class, the one it has while blank", async () => {
    const limited = [
      ...properties,
      field({ name: 'invoiceno', label: 'Invoice No', classes: ['Invoice'] }),
      field({ name: 'salutation', label: 'Salutation', classes: ['Letters'] }),
    ]
    draw({ 'GET /v1/documents/12/properties': fieldsPage(limited, 'Letters') })
    await author()
    expect(screen.getByRole('textbox', { name: 'Salutation' })).toBeTruthy()
    expect(screen.queryByRole('textbox', { name: 'Invoice No' })).toBeNull()
  })
})
