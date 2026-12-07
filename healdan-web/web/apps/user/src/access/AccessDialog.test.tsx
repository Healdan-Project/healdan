// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { ApiError, type components } from '@healdan/api'
import { routes as organising, row } from '../organising/testing'
import { expectNoAxeViolations } from '../test/axe'
import { page, problem, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { accessKeys } from './queries'
import { accessRow, chris, documentAccess, folderAccess, foundGroups, foundPeople, owners, property, records } from './testing'

type S = components['schemas']

const EXCEPTIONS_LINE =
  "An exception changes one group's or person's access to this document. It can't keep out anyone the folder lets in: to do that, move the document to a folder they can't use."
const NARROWS = 'A folder inside can narrow this list, never widen it.'
const LOCKED_OUT = 'This would take away your own right to change these permissions.'

/**
 * Folder 7's routes, with who can use Lease.docx (10432) and Drafts (8) answered from `documentView` and `folderView`;
 * each save's body is kept in `sent`, and the answer is `answer`'s, by default the view sent back
 */
function setup({
  documentView = documentAccess(),
  folderView = folderAccess(),
  answer,
  over = {},
}: { documentView?: S['DocumentAccessView']; folderView?: S['FolderAccessView']; answer?: (body: unknown) => unknown; over?: Routes } = {}) {
  const sent: unknown[] = []
  const routes: Routes = {
    ...organising().all,
    'GET /v1/documents/10432/access': () => documentView,
    'PUT /v1/documents/10432/access': ({ body }: { body?: unknown }) => {
      sent.push(body)
      return answer ? answer(body) : documentView
    },
    'GET /v1/folders/8/access': () => folderView,
    'PUT /v1/folders/8/access': ({ body }: { body?: unknown }) => {
      sent.push(body)
      return answer ? answer(body) : folderView
    },
    'GET /v1/groups': ({ query }: { query?: Record<string, unknown> }) => foundGroups.filter((one) => one.name.toLowerCase().startsWith(String(query?.q))),
    'GET /v1/users': ({ query }: { query?: Record<string, unknown> }) => page(foundPeople.filter((one) => one.name.toLowerCase().startsWith(String(query?.q)))),
    ...over,
  }
  return { routes, sent }
}

/** Permissions… from a row's right-click menu, and the dialog it opens, once its rows have come */
async function openFor(name: RegExp, title: string) {
  fireEvent.contextMenu(await row(name))
  await userEvent.click(await screen.findByRole('menuitem', { name: 'Permissions…' }))
  const dialog = await screen.findByRole('dialog', { name: title })
  await within(dialog).findAllByRole('table')
  return dialog
}

const listed = (table: HTMLElement) =>
  within(table)
    .getAllByRole('row')
    .slice(1)
    .map((one) => [within(one).getByRole('rowheader').textContent, one.querySelector('td')!.textContent])

const options = (select: HTMLElement) => within(select).getAllByRole<HTMLOptionElement>('option')

describe("a document's permissions", () => {
  it("lists the folder's rows as they are and the exceptions to change, with the line that says what an exception can't do", async () => {
    const { routes } = setup()
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    // The keyboard is in the dialog, whose title a screen reader reads as it opens
    await waitFor(() => expect(dialog.contains(document.activeElement)).toBe(true))
    const fromFolder = within(dialog).getByRole('table', { name: 'From the Folder Correspondence' })
    expect(listed(fromFolder)).toEqual([
      ['Lease Team – Owners Owner', 'Full Access'],
      ['Property Group', 'Read/Write'],
    ])
    expect(within(fromFolder).queryAllByRole('combobox')).toEqual([])
    const exceptions = within(dialog).getByRole('table', { name: 'Exceptions for This Document' })
    expect((within(exceptions).getByRole('combobox', { name: 'Access for Property Group' }) as HTMLSelectElement).value).toBe('read-only')
    expect(within(exceptions).getByRole('button', { name: 'Remove Chris Doyle' })).toBeTruthy()
    expect(within(dialog).getByText(EXCEPTIONS_LINE)).toBeTruthy()
    expect(within(dialog).getByRole('button', { name: 'Add Person or Group' })).toBeTruthy()
    // Nothing changed yet
    expect(within(dialog).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(true)
    await expectNoAxeViolations(dialog)
  })

  it("asks the server again as it opens, whatever the Access tab read before", async () => {
    const { routes } = setup()
    const { api } = await renderApp('/folders/7', routes)
    await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await openFor(/Lease/, 'Who Can Use Lease.docx')
    await waitFor(() => expect(api.callsTo('GET /v1/documents/10432/access')).toHaveLength(2))
  })

  it('sends the exceptions by level, a person added here by their id, then closes and says so', async () => {
    const { routes, sent } = setup()
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Access for Property Group' }), 'full-access')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Chris Doyle' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add Person or Group' }))
    const finder = await screen.findByRole('dialog', { name: 'Add Person or Group' })
    await userEvent.type(within(finder).getByRole('combobox', { name: 'Find a Person or Group' }), 'pa')
    await userEvent.click(await screen.findByRole('option', { name: /Pat Doyle/ }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Add Person or Group' })).toBeNull())
    expect(listed(within(dialog).getByRole('table', { name: 'Exceptions for This Document' })).map((one) => one[0])).toEqual(['Property Group', 'Pat Doyle'])
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(sent).toEqual([{ exceptions: [{ groupId: 2, level: 'full-access' }, { userId: 8, level: 'read-only' }] }])
    expect(await screen.findByText('Saved who can use Lease.docx')).toBeTruthy()
  })

  it('keeps a Custom exception as it is stored, by sending custom', async () => {
    const { routes, sent } = setup({ documentView: documentAccess({ exceptions: [records] }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    const select = within(dialog).getByRole('combobox', { name: 'Access for Records' })
    expect(options(select).at(-1)!.textContent).toBe('Custom (7 permissions)')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add Person or Group' }))
    await userEvent.type(within(await screen.findByRole('dialog', { name: 'Add Person or Group' })).getByRole('combobox'), 'part')
    await userEvent.click(await screen.findByRole('option', { name: 'Partners' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(sent).toEqual([{ exceptions: [{ groupId: 20, level: 'read-only' }, { groupId: 3, level: 'custom' }] }]))
  })

  it('has no controls for someone who may only look, only Close', async () => {
    const { routes } = setup({ documentView: documentAccess({ canChange: false }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    expect(within(dialog).queryAllByRole('combobox')).toEqual([])
    expect(within(dialog).getAllByRole('button').map((one) => one.textContent)).toEqual(['Close'])
    expect(within(dialog).getByText(EXCEPTIONS_LINE)).toBeTruthy()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Close' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it("sends one request for Save pressed twice, and on a refusal says the rule's words and keeps the dialog and its changes", async () => {
    let release: () => void = () => {}
    const { routes, sent } = setup({
      answer: () =>
        new Promise((_, reject) => {
          release = () => reject(problem(409, 'refused', LOCKED_OUT))
        }),
    })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Property Group' }))
    const save = within(dialog).getByRole('button', { name: 'Save' })
    await userEvent.click(save)
    await userEvent.click(save)
    expect(sent).toHaveLength(1)
    release()
    const alert = await within(dialog).findByRole('alert')
    expect(alert.textContent).toBe(LOCKED_OUT)
    expect(screen.getByRole('dialog', { name: 'Who Can Use Lease.docx' })).toBe(dialog)
    expect(listed(within(dialog).getByRole('table', { name: 'Exceptions for This Document' })).map((one) => one[0])).toEqual(['Chris Doyle'])
    // The focus stays on Save, which can be pressed again
    expect(document.activeElement).toBe(save)
  })
})

describe("a document's permissions, when something fails", () => {
  it.each([
    ['a 403 with no words of its own', problem(403, 'forbidden', ''), "You don't have permission to do that."],
    ['a 403 the web session refused', problem(403, 'web-session-refused'), "Healdan refused that from this page. Ask your administrator to check the server's address."],
    ['a 422 with no words of its own', new ApiError(422, 'validation', '', { status: 422, code: 'validation' }), 'Some details need fixing.'],
    ['a network error', new TypeError('Failed to fetch'), 'Something went wrong.'],
  ])("says the catalogue's message for %s, and keeps the dialog and the changes", async (_, failure, message) => {
    const { routes, sent } = setup({ answer: () => Promise.reject(failure) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Access for Property Group' }), 'read-write')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    expect((await within(dialog).findByRole('alert')).textContent).toBe(message)
    expect(sent).toHaveLength(1)
    expect((within(dialog).getByRole('combobox', { name: 'Access for Property Group' }) as HTMLSelectElement).value).toBe('read-write')
    // It can be tried again, or cancelled
    expect(within(dialog).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(false)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it("says a 403 forbidden's own sentence, written for the person, as when their Security went while the dialog was open", async () => {
    const words = 'You need the security permission on this document to change who can use it.'
    const { routes } = setup({ answer: () => Promise.reject(problem(403, 'forbidden', words)) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Access for Property Group' }), 'read-write')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    expect((await within(dialog).findByRole('alert')).textContent).toBe(words)
  })

  it("says a 422's own words: its fields' when it names them, else its own sentence", async () => {
    let refusal: ApiError = new ApiError(422, 'validation', 'Some fields are wrong.', {
      status: 422,
      code: 'validation',
      detail: 'Some fields are wrong.',
      fields: [
        { field: 'exceptions[0].level', code: 'invalid', detail: 'Custom keeps a row as it is: give a new row Read Only, Read/Write or Full Access.' },
        { field: 'exceptions[1].level', code: 'invalid', detail: 'Custom keeps a row as it is: give a new row Read Only, Read/Write or Full Access.' },
      ],
    })
    const { routes } = setup({ answer: () => Promise.reject(refusal) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Chris Doyle' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    // The same words once
    expect((await within(dialog).findByRole('alert')).textContent).toBe('Custom keeps a row as it is: give a new row Read Only, Read/Write or Full Access.')
    refusal = new ApiError(422, 'validation', 'Give at most 200 rows.', { status: 422, code: 'validation', detail: 'Give at most 200 rows.', fields: [{ field: 'exceptions', code: 'invalid' }] })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(within(dialog).getByRole('alert').textContent).toBe('Give at most 200 rows.'))
  })

  it('says why its first read failed, with Try Again, and shows the rows once it answers', async () => {
    let failing = true
    const { routes } = setup({ over: { 'GET /v1/documents/10432/access': () => (failing ? problem(500, 'server-error') : documentAccess()) } })
    await renderApp('/folders/7', routes)
    fireEvent.contextMenu(await row(/Lease/))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Permissions…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Who Can Use Lease.docx' })
    const retry = await within(dialog).findByRole('button', { name: 'Try Again' })
    expect(within(dialog).queryByRole('table')).toBeNull()
    expect(within(dialog).getByRole('button', { name: 'Close' })).toBeTruthy()
    failing = false
    await userEvent.click(retry)
    expect(await within(dialog).findByRole('table', { name: 'Exceptions for This Document' })).toBeTruthy()
  })

  it('keeps what was changed when a later read fails, as one on a return to the window can', async () => {
    let failing = false
    const { routes, sent } = setup({ over: { 'GET /v1/documents/10432/access': () => (failing ? problem(500, 'server-error') : documentAccess()) } })
    const { queryClient } = await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Chris Doyle' }))
    failing = true
    await act(() => queryClient.refetchQueries({ queryKey: accessKeys.document(10432) }))
    expect(within(dialog).queryByRole('button', { name: 'Try Again' })).toBeNull()
    expect(listed(within(dialog).getByRole('table', { name: 'Exceptions for This Document' })).map((one) => one[0])).toEqual(['Property Group'])
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(sent).toEqual([{ exceptions: [{ groupId: 2, level: 'read-only' }] }]))
  })

  it('can be closed once a save settles that was on its way while a read failed', async () => {
    let failing = false
    let refuse: () => void = () => {}
    const { routes } = setup({
      over: { 'GET /v1/documents/10432/access': () => (failing ? problem(500, 'server-error') : documentAccess()) },
      answer: () =>
        new Promise((_, reject) => {
          refuse = () => reject(problem(409, 'refused', LOCKED_OUT))
        }),
    })
    const { queryClient } = await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Chris Doyle' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    failing = true
    await act(() => queryClient.refetchQueries({ queryKey: accessKeys.document(10432) }))
    // Held while the save is on its way
    await userEvent.keyboard('{Escape}')
    expect(screen.getByRole('dialog', { name: 'Who Can Use Lease.docx' })).toBe(dialog)
    refuse()
    expect((await within(dialog).findByRole('alert')).textContent).toBe(LOCKED_OUT)
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it('gives the focus to Add Person or Group once the bottom exception of two is removed, as none follows it', async () => {
    const { routes } = setup()
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Chris Doyle' }))
    await waitFor(() => expect(document.activeElement).toBe(within(dialog).getByRole('button', { name: 'Add Person or Group' })))
    expect(listed(within(dialog).getByRole('table', { name: 'Exceptions for This Document' })).map((one) => one[0])).toEqual(['Property Group'])
  })

  it('gives the focus to Add Person or Group once the last exception is removed', async () => {
    const { routes } = setup({ documentView: documentAccess({ exceptions: [chris] }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Lease/, 'Who Can Use Lease.docx')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Chris Doyle' }))
    await waitFor(() => expect(document.activeElement).toBe(within(dialog).getByRole('button', { name: 'Add Person or Group' })))
    expect(within(dialog).getAllByText('None')).toHaveLength(1)
  })
})

describe("a folder's permissions", () => {
  it("shows the rows of the folder it follows, and Set Own Permissions starts the folder's own list from them", async () => {
    const { routes, sent } = setup({ folderView: folderAccess({ follows: { id: 7, name: 'Correspondence' } }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    expect(within(dialog).getByText('This folder follows the permissions of Correspondence.')).toBeTruthy()
    const table = within(dialog).getByRole('table', { name: 'Who Can Use Drafts' })
    expect(listed(table)).toEqual([
      ['Lease Team – Owners Owner', 'Full Access'],
      ['Property Group', 'Read/Write'],
    ])
    expect(within(table).queryAllByRole('combobox')).toEqual([])
    expect(within(dialog).queryByRole('button', { name: 'Add Person or Group' })).toBeNull()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Set Own Permissions' }))
    expect(within(dialog).getByText('This folder has its own permissions.')).toBeTruthy()
    expect(within(dialog).getByText(NARROWS)).toBeTruthy()
    await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Access for Property Group' }), 'read-only')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() =>
      expect(sent).toEqual([
        {
          rows: [
            { groupId: 1, level: 'full-access' },
            { groupId: 2, level: 'read-only' },
          ],
        },
      ]),
    )
  })

  it("with its own rows, greys out a level its parent doesn't grant, saying so, and offers Follow {parent}", async () => {
    const { routes, sent } = setup({ folderView: folderAccess({ rows: [owners, accessRow(2, 'Property Group', 'read-only')] }) })
    const { api } = await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    expect(within(dialog).getByText('This folder has its own permissions.')).toBeTruthy()
    expect(within(dialog).getByText(NARROWS)).toBeTruthy()
    const greyed = options(within(dialog).getByRole('combobox', { name: 'Access for Property Group' })).filter((one) => one.disabled)
    expect(greyed.map((one) => one.textContent)).toEqual(['Full Access (More than Correspondence allows)'])
    expect(options(within(dialog).getByRole('combobox', { name: 'Access for Lease Team – Owners' })).some((one) => one.disabled)).toBe(false)

    await userEvent.click(within(dialog).getByRole('button', { name: 'Follow Correspondence' }))
    expect(within(dialog).getByText('Once saved, this folder follows the permissions of Correspondence.')).toBeTruthy()
    expect(within(dialog).queryAllByRole('combobox')).toEqual([])
    const listings = api.callsTo('GET /v1/folders/7/children').length
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(sent).toEqual([{ followParent: true }]))
    expect(await screen.findByText('Saved who can use Drafts')).toBeTruthy()
    // What the person may do there may have changed, so the list it's in is asked again
    await waitFor(() => expect(api.callsTo('GET /v1/folders/7/children').length).toBeGreaterThan(listings))
  })

  it("refuses in the finder a group or person its parent doesn't have, saying where to add them first", async () => {
    const { routes } = setup({ folderView: folderAccess({ parentRows: [owners, property, accessRow(20, 'Partners', 'read-only')] }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add Person or Group' }))
    const finder = await screen.findByRole('dialog', { name: 'Add Person or Group' })
    await userEvent.type(within(finder).getByRole('combobox', { name: 'Find a Person or Group' }), 'pa')
    const paralegals = await screen.findByRole('option', { name: /Paralegals/ })
    expect(paralegals.textContent).toBe('ParalegalsNot on Correspondence. Add them there first.')
    expect(screen.getByRole('option', { name: /Pat Doyle/ }).textContent).toBe('Pat DoyleNot on Correspondence. Add them there first.')
    // Partners is on Correspondence, so can be added
    await userEvent.click(paralegals)
    expect(screen.getByRole('dialog', { name: 'Add Person or Group' })).toBe(finder)
    await userEvent.click(screen.getByRole('option', { name: 'Partners' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Add Person or Group' })).toBeNull())
    expect(listed(within(dialog).getByRole('table', { name: 'Who Can Use Drafts' })).map((one) => one[0])).toEqual(['Lease Team – Owners Owner', 'Partners', 'Property Group'])
  })

  it('takes a Follow not yet saved back with Set Own Permissions, to the rows as they were, never a copy of the parent\'s', async () => {
    // The parent has a Custom row the folder hasn't: copied, it would go out as `custom`, which the server keeps as the folder's own
    const { routes, sent } = setup({ folderView: folderAccess({ rows: [owners, accessRow(2, 'Property Group', 'read-only')], parentRows: [owners, property, records] }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Access for Lease Team – Owners' }), 'read-write')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Follow Correspondence' }))
    expect(listed(within(dialog).getByRole('table', { name: 'Who Can Use Drafts' })).map((one) => one[0])).toEqual(['Lease Team – Owners Owner', 'Property Group', 'Records'])
    await userEvent.click(within(dialog).getByRole('button', { name: 'Set Own Permissions' }))
    expect(within(dialog).getByText('This folder has its own permissions.')).toBeTruthy()
    const table = within(dialog).getByRole('table', { name: 'Who Can Use Drafts' })
    expect(listed(table).map((one) => one[0])).toEqual(['Lease Team – Owners Owner', 'Property Group'])
    // The change made before Follow is still there
    expect((within(table).getByRole('combobox', { name: 'Access for Lease Team – Owners' }) as HTMLSelectElement).value).toBe('read-write')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() =>
      expect(sent).toEqual([
        {
          rows: [
            { groupId: 1, level: 'read-write' },
            { groupId: 2, level: 'read-only' },
          ],
        },
      ]),
    )
  })

  it('takes a Follow not yet saved back to nothing to save, when nothing was changed before it', async () => {
    const { routes } = setup()
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Follow Correspondence' }))
    expect(within(dialog).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(false)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Set Own Permissions' }))
    expect(within(dialog).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(true)
  })

  it('sends a Custom row of the folder it follows as custom, which the server keeps as the rows it follows give it', async () => {
    const { routes, sent } = setup({ folderView: folderAccess({ follows: { id: 7, name: 'Correspondence' }, rows: [owners, records], parentRows: [owners, records] }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Set Own Permissions' }))
    expect(options(within(dialog).getByRole('combobox', { name: 'Access for Records' })).at(-1)!.textContent).toBe('Custom (7 permissions)')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() =>
      expect(sent).toEqual([
        {
          rows: [
            { groupId: 1, level: 'full-access' },
            { groupId: 3, level: 'custom' },
          ],
        },
      ]),
    )
  })

  it("doesn't grey out the level a row is at when the parent no longer has that row, so it can be kept", async () => {
    const { routes } = setup({ folderView: folderAccess({ rows: [owners, property], parentRows: [owners] }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    const select = within(dialog).getByRole('combobox', { name: 'Access for Property Group' })
    expect(options(select).map((one) => [one.value, one.disabled])).toEqual([
      ['read-only', true],
      ['read-write', false],
      ['full-access', true],
    ])
  })

  it("refuses in the finder a group whose row on the parent holds less than Read Only, which a new row starts at", async () => {
    // Partners can only read Correspondence: Read Only, a new row's level, would grant more
    const { routes } = setup({ folderView: folderAccess({ parentRows: [owners, property, accessRow(20, 'Partners', ['read'])] }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add Person or Group' }))
    const finder = await screen.findByRole('dialog', { name: 'Add Person or Group' })
    await userEvent.type(within(finder).getByRole('combobox', { name: 'Find a Person or Group' }), 'part')
    const partners = await screen.findByRole('option', { name: /Partners/ })
    expect(partners.textContent).toBe('PartnersMore than Correspondence allows')
    expect(partners.getAttribute('aria-disabled')).toBe('true')
    await userEvent.click(partners)
    expect(screen.getByRole('dialog', { name: 'Add Person or Group' })).toBe(finder)
    await userEvent.click(within(finder).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Add Person or Group' })).toBeNull())
    expect(listed(within(dialog).getByRole('table', { name: 'Who Can Use Drafts' })).map((one) => one[0])).toEqual(['Lease Team – Owners Owner', 'Property Group'])
  })

  it('has no controls for someone who may only look', async () => {
    const { routes } = setup({ folderView: folderAccess({ canChange: false }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    expect(within(dialog).queryAllByRole('combobox')).toEqual([])
    expect(within(dialog).getAllByRole('button').map((one) => one.textContent)).toEqual(['Close'])
  })

  it("keeps a matter's own folder's owner at Full Access, and offers no Follow, as it has no parent to follow", async () => {
    const { routes } = setup({ over: { 'GET /v1/folders/110/access': folderAccess({ folderId: 110, rows: [owners, property], parentRows: [] }) } })
    await renderApp('/folders/110', routes)
    fireEvent.click(await within(screen.getByRole('main')).findByRole('button', { name: 'More for 1001.1 – Charter Dispute' }))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Permissions…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Who Can Use 1001.1 – Charter Dispute' })
    await within(dialog).findByRole('table')
    expect(within(dialog).queryByRole('combobox', { name: 'Access for Lease Team – Owners' })).toBeNull()
    expect(within(dialog).queryByRole('button', { name: 'Remove Lease Team – Owners' })).toBeNull()
    expect(options(within(dialog).getByRole('combobox', { name: 'Access for Property Group' })).some((one) => one.disabled)).toBe(false)
    expect(within(dialog).queryByRole('button', { name: /^Follow/ })).toBeNull()
  })

  it("sends a matter's own folder's owner at Full Access, a read-only owner's too, whose row the server keeps as Custom", async () => {
    // What a read-only owner's row holds once stored: sent back as `custom`, the server would refuse it below Full Access
    const readOnlyOwner = accessRow(1, 'Lease Team – Owners', ['read', 'download', 'subscription', 'print', 'email', 'store', 'preview'], { owner: true })
    const view = folderAccess({ folderId: 110, rows: [readOnlyOwner, property], parentRows: [] })
    const sent: unknown[] = []
    const { routes } = setup({
      over: {
        'GET /v1/folders/110/access': () => view,
        'PUT /v1/folders/110/access': ({ body }: { body?: unknown }) => {
          sent.push(body)
          return view
        },
      },
    })
    await renderApp('/folders/110', routes)
    fireEvent.click(await within(screen.getByRole('main')).findByRole('button', { name: 'More for 1001.1 – Charter Dispute' }))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Permissions…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Who Can Use 1001.1 – Charter Dispute' })
    const table = await within(dialog).findByRole('table')
    expect(listed(table)[0]).toEqual(['Lease Team – Owners Owner', 'Full Access'])
    expect(within(dialog).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(true)
    await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Access for Property Group' }), 'read-only')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() =>
      expect(sent).toEqual([
        {
          rows: [
            { groupId: 1, level: 'full-access' },
            { groupId: 2, level: 'read-only' },
          ],
        },
      ]),
    )
  })

  it('takes Set Own Permissions back with Follow {parent} to nothing to save, when the folder follows one above its parent', async () => {
    // Drafts follows the matter's own folder, as Correspondence, its parent, does: following Correspondence changes nothing
    const { routes, sent } = setup({ folderView: folderAccess({ follows: { id: 110, name: '1001.1 – Charter Dispute' }, rows: [owners, property], parentRows: [owners, property] }) })
    await renderApp('/folders/7', routes)
    const dialog = await openFor(/Drafts/, 'Who Can Use Drafts')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Set Own Permissions' }))
    expect(within(dialog).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(false)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Follow Correspondence' }))
    expect(within(dialog).getByText('This folder follows the permissions of 1001.1 – Charter Dispute.')).toBeTruthy()
    expect(within(dialog).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(true)
    expect(sent).toEqual([])
  })
})
