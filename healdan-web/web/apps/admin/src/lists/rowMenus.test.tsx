// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { ApiError } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { backendOverview, clientList, clientRows, clientWorkInfo, errorRoutes, groupRoutes, matterList, matterPage, matterRows, problem, reindexRoutes, users, wasabiBackend, workspaceRoutes, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

// Each list's right-click menu (issue #341): what it offers, that its items open the page's own dialogs, and, above all,
// that nothing is deleted until its question is answered.

/** Every route the eight lists and their menus read */
const routes = (): Routes => ({
  ...workspaceRoutes(),
  ...groupRoutes(),
  ...errorRoutes(),
  'GET /v1/admin/clients': clientList(clientRows),
  ...Object.fromEntries(matterRows.map((row) => [`GET /v1/admin/matters/${row.id}`, matterPage(row)])),
})

async function openList(path: string, over: Routes = {}) {
  return renderApp(path, { ...routes(), ...over })
}

/** The row of the list that names `name`, once it has come */
async function rowOf(list: string, name: RegExp): Promise<HTMLElement> {
  return within(await screen.findByRole('grid', { name: list })).findByRole('row', { name })
}

const items = () => within(screen.getByRole('menu')).getAllByRole('menuitem')
const labels = () => items().map((item) => item.textContent)
const greyed = () => items().filter((item) => item.getAttribute('aria-disabled') === 'true').map((item) => item.textContent)

/** Right-clicks a row, whose own menu then shows in place of the browser's */
async function rightClick(list: string, name: RegExp) {
  expect(fireEvent.contextMenu(await rowOf(list, name))).toBe(false)
  return screen.findByRole('menu')
}

/** The question open, or null: a toast is an alertdialog too, with no Cancel */
const question = () => screen.queryAllByRole('alertdialog').find((one) => within(one).queryByRole('button', { name: 'Cancel' }) !== null) ?? null
const asked = () => waitFor(() => expect(question()).not.toBeNull()).then(() => question()!)
const answered = () => waitFor(() => expect(question()).toBeNull())
/** The question's own button, which isn't Cancel */
const answerOf = (dialog: HTMLElement) => within(dialog).getAllByRole('button').find((button) => button.textContent !== 'Cancel') as HTMLButtonElement

const choose = async (name: string | RegExp) => userEvent.click(await screen.findByRole('menuitem', { name }))

describe("What each list's menu offers", () => {
  it.each([
    ['/clients', 'Clients', /Saltmarsh/, ['Open', 'Rename', 'New Matter']],
    ['/matters', 'Matters', /Charter Dispute/, ['Open', 'Open in Healdan', 'Edit', 'Move to Another Store', 'Reindex', 'Delete']],
    ['/templates', 'Workspace Templates', /Litigation/, ['Open', 'Rename', 'Delete']],
    ['/stores', 'Stores', /Client Work/, ['Open', 'Rename', 'Change Backend', 'New Matter', 'Delete']],
    ['/backends', 'Backends', /Wasabi EU/, ['Open', 'Test', 'Edit', 'Remove']],
    ['/groups', 'Groups', /Partners/, ['Open', 'Rename', 'Edit Description', 'Delete']],
    ['/errors', 'Errors', /Preview conversion/, ['Open', 'Mark Resolved']],
  ] as const)('%s', async (path, list, name, offered) => {
    await openList(path)
    const menu = await rightClick(list, name)
    expect(labels()).toEqual(offered)
    expect(greyed()).toEqual([])
    await expectNoAxeViolations(menu)
  })

  it("leaves Remove off Original, and greys what the server would refuse of a fixed group's", async () => {
    const { view } = await openList('/backends')
    await rightClick('Backends', /Original/)
    expect(labels()).toEqual(['Open', 'Test', 'Edit'])
    view.unmount()
    await openList('/groups')
    await rightClick('Groups', /Everyone/)
    expect(greyed()).toEqual(['Rename', 'Delete'])
  })

  it("shows a matter's menu on its client's page and its Store's too", async () => {
    const { view } = await openList('/clients/1', { 'GET /v1/admin/clients/1': clientRows.find((one) => one.id === 1) })
    const inClient = await screen.findByRole('row', { name: /Charter Dispute/ })
    fireEvent.contextMenu(inClient)
    expect(await screen.findByRole('menuitem', { name: 'Move to Another Store' })).toBeTruthy()
    view.unmount()
    await openList('/stores/4')
    fireEvent.contextMenu(await screen.findByRole('row', { name: /Charter Dispute/ }))
    expect(await screen.findByRole('menuitem', { name: 'Move to Another Store' })).toBeTruthy()
  })

  it.each([
    ['Shift+F10', { key: 'F10', shiftKey: true }],
    ['the menu key', { key: 'ContextMenu' }],
  ])('opens by %s on the focused row, and Esc gives the row the focus back', async (_name, key) => {
    await openList('/stores')
    const row = await rowOf('Stores', /Client Work/)
    act(() => row.focus())
    fireEvent.keyDown(row, key)
    await screen.findByRole('menu')
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    await waitFor(() => expect(row.contains(document.activeElement)).toBe(true))
  })

  it("opens the row's page with Open", async () => {
    const { router } = await openList('/stores')
    await rightClick('Stores', /Client Work/)
    await choose('Open')
    await waitFor(() => expect(router.state.location.pathname).toBe('/stores/4'))
  })
})

describe('Deleting from a menu', () => {
  // The list, the row, the item, its question, the button that answers it, and what is sent then
  const deletes = [
    ['a matter', '/matters', 'Matters', /Charter Dispute/, 'Delete', 'DELETE /v1/admin/matters/11'],
    ['a template', '/templates', 'Workspace Templates', /Litigation/, 'Delete', 'DELETE /v1/admin/templates/202'],
    ['a Store', '/stores', 'Stores', /Client Work/, 'Delete', 'DELETE /v1/admin/stores/4'],
    ['a group', '/groups', 'Groups', /Partners/, 'Delete', 'DELETE /v1/admin/groups/*'],
    ['a backend', '/backends', 'Backends', /Wasabi EU/, 'Remove', 'DELETE /v1/admin/backends/2'],
  ] as const
  /** A backend nothing keeps, so Remove is offered */
  const free: Routes = {
    'GET /v1/admin/backends/2': { ...wasabiBackend, stores: [], storesInTrash: [], inUse: false },
  }

  it.each(deletes)('asks before it deletes %s: Cancel and Esc send nothing, and only the answer deletes, once', async (_what, path, list, name, item, sent) => {
    const { api } = await openList(path, { ...free, [sent]: undefined })
    for (const leave of ['Cancel', 'Esc']) {
      await rightClick(list, name)
      await choose(item)
      const dialog = await asked()
      expect(api.callsTo(sent)).toHaveLength(0)
      if (leave === 'Esc') await userEvent.keyboard('{Escape}')
      else await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
      await answered()
      expect(api.callsTo(sent)).toHaveLength(0)
      // Back in the row, though the question came after a read, while the menu was giving the focus back
      const row = await rowOf(list, name)
      await waitFor(() => expect(row.contains(document.activeElement)).toBe(true))
    }
    await rightClick(list, name)
    await choose(item)
    const dialog = await asked()
    await userEvent.click(answerOf(dialog))
    await answered()
    expect(api.callsTo(sent)).toHaveLength(1)
  })

  it("names what goes, counted as it is now, not as the list last read it", async () => {
    await openList('/stores', { 'GET /v1/admin/stores/4': { ...clientWorkInfo, matters: 9 } })
    await rightClick('Stores', /Client Work/)
    await choose('Delete')
    expect((await screen.findByRole('alertdialog', { name: 'Move Client Work to the Trash?' })).textContent).toContain('9 matters')
  })

  it('offers no Remove for a backend something keeps, and says what does', async () => {
    const { api } = await openList('/backends')
    await rightClick('Backends', /Wasabi EU/)
    await choose('Remove')
    const dialog = await screen.findByRole('dialog', { name: /Can't Be Removed Yet/ })
    expect(within(dialog).getAllByRole('button').map((button) => button.textContent)).toEqual(['Close'])
    expect(api.callsTo('DELETE /v1/admin/backends/*')).toHaveLength(0)
  })

  it("opens no question when the thing can't be read, and says why", async () => {
    const { api } = await openList('/stores', { 'GET /v1/admin/stores/4': problem(500, 'internal') })
    await rightClick('Stores', /Client Work/)
    await choose('Delete')
    // The failure is a toast
    expect(await screen.findByRole('alertdialog')).toBeTruthy()
    expect(question()).toBeNull()
    expect(api.callsTo('DELETE /v1/admin/stores/4')).toHaveLength(0)
  })

  it('takes the row off the list, and leaves the focus in the list', async () => {
    let gone = false
    await openList('/matters', {
      'GET /v1/admin/matters': () => matterList(matterRows.filter((row) => !gone || row.id !== 11)),
      'DELETE /v1/admin/matters/11': () => {
        gone = true
      },
    })
    await rightClick('Matters', /Charter Dispute/)
    await choose('Delete')
    await userEvent.click(answerOf(await asked()))
    await waitFor(() => expect(screen.queryByRole('row', { name: /Charter Dispute/ })).toBeNull())
    await answered()
    await waitFor(() => expect(screen.getByRole('grid', { name: 'Matters' }).contains(document.activeElement)).toBe(true))
  })

  it("keeps the rule's refusal in the question", async () => {
    await openList('/matters', { 'DELETE /v1/admin/matters/11': problem(409, 'refused', 'Witness Statement.docx is checked out.') })
    await rightClick('Matters', /Charter Dispute/)
    await choose('Delete')
    const dialog = await asked()
    await userEvent.click(answerOf(dialog))
    expect(await within(dialog).findByText('Witness Statement.docx is checked out.')).toBeTruthy()
  })
})

describe("The Users list's menu", () => {
  const sally = 8
  const ready = async () => waitFor(() => expect(greyed()).toEqual([]))

  it("offers what the person's page does, once they've been read", async () => {
    await openList('/users')
    await rightClick('Users', /Priya Nair/)
    expect(labels()).toEqual(['Open', 'Edit', 'Reset Password', 'Sign Out Everywhere', 'Disable'])
    await ready()
  })

  it('offers Unlink for a provider account, Clear Sign-In Block for a blocked one, and Enable and Delete… for a disabled one', async () => {
    await openList('/users')
    for (const [name, offered] of [
      [/Helen Ashcombe/, 'Unlink from Authentik…'],
      [/Jamie Clarke/, 'Clear Sign-In Block'],
      [/Sally Oldham/, 'Enable'],
      [/Sally Oldham/, 'Delete…'],
    ] as const) {
      await rightClick('Users', name)
      expect(labels()).toContain(offered)
      await userEvent.keyboard('{Escape}')
      await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    }
  })

  it('greys everything but Open when the person can’t be read, and what the server would refuse when they can', async () => {
    const { view, api } = await openList('/users', { 'GET /v1/admin/users/*': problem(500, 'internal') })
    await rightClick('Users', /Priya Nair/)
    await waitFor(() => expect(api.callsTo('GET /v1/admin/users/*').length).toBeGreaterThan(0))
    expect(greyed()).toEqual(['Edit', 'Reset Password', 'Sign Out Everywhere', 'Disable'])
    view.unmount()
    // The caller's own account
    await openList('/users')
    await rightClick('Users', /Alex Morgan/)
    await waitFor(() => expect(greyed()).not.toContain('Edit'))
    expect(greyed()).toContain('Disable')
  })

  it("asks before Disable and Sign Out Everywhere", async () => {
    const { api } = await openList('/users')
    for (const [item, sent] of [
      ['Disable', 'POST /v1/admin/users/*/disable'],
      ['Sign Out Everywhere', 'POST /v1/admin/users/*/sign-out'],
    ] as const) {
      await rightClick('Users', /Priya Nair/)
      await ready()
      await choose(item)
      const dialog = await asked()
      await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
      await answered()
      expect(api.callsTo(sent)).toHaveLength(0)
    }
  })

  it('deletes a disabled person only once their username is typed', async () => {
    const deletable = { ...users[sally]!, mattersOwned: 0 }
    const { api } = await openList('/users', { [`GET /v1/admin/users/${sally}`]: deletable, 'POST /v1/admin/users/*/delete': undefined })
    await rightClick('Users', /Sally Oldham/)
    await ready()
    await choose('Delete…')
    const dialog = await asked()
    const button = answerOf(dialog)
    expect(button.disabled).toBe(true)
    expect(api.callsTo('POST /v1/admin/users/*/delete')).toHaveLength(0)
    await userEvent.type(within(dialog).getByRole('textbox'), deletable.username)
    await userEvent.click(button)
    await answered()
    expect(api.callsTo('POST /v1/admin/users/*/delete').map((call) => call.body)).toEqual([{ username: deletable.username }])
  })
})

describe("The menus' other actions", () => {
  it("opens Edit with the matter's description, which its row doesn't have", async () => {
    await openList('/matters', { 'GET /v1/admin/matters/11': { ...matterPage(), description: 'The 2024 charterparty' } })
    await rightClick('Matters', /Charter Dispute/)
    await choose('Edit')
    const dialog = await screen.findByRole('dialog')
    expect((within(dialog).getByRole('textbox', { name: /Description/ }) as HTMLTextAreaElement).value).toBe('The 2024 charterparty')
  })

  it("opens the Reindex dialog on the matter", async () => {
    const { router } = await openList('/matters', reindexRoutes())
    await rightClick('Matters', /Charter Dispute/)
    await choose('Reindex')
    await waitFor(() => expect(router.state.location.pathname).toBe('/search-index'))
    expect(router.state.location.search).toMatchObject({ reindex: 'matter', id: '11' })
  })

  it("says what a backend's Test found, passed or not", async () => {
    const found: { problems: string[] } = { problems: ['The bucket refused the key.'] }
    await openList('/backends', { 'POST /v1/admin/backends/2/test': () => found })
    await rightClick('Backends', /Wasabi EU/)
    await choose('Test')
    const dialog = await screen.findByRole('dialog', { name: 'Test Wasabi EU' })
    expect(await within(dialog).findByText('The bucket refused the key.')).toBeTruthy()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Close' }))
    found.problems = []
    await rightClick('Backends', /Wasabi EU/)
    await choose('Test')
    expect(await screen.findByText('Test passed.')).toBeTruthy()
  })

  it("marks a fault resolved without opening it, and opens its details with the focus in them", async () => {
    const { api, router } = await openList('/errors')
    await rightClick('Errors', /Preview conversion/)
    await choose('Mark Resolved')
    await waitFor(() => expect(api.callsTo('POST /v1/admin/errors/12/resolve')).toHaveLength(1))
    expect(router.state.location.search).toEqual({})
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    await rightClick('Errors', /Preview conversion/)
    await screen.findByRole('menuitem', { name: 'Reopen' })
    await choose('Open')
    const details = await screen.findByRole('region', { name: 'Error Details' })
    await waitFor(() => expect(document.activeElement).toBe(details))
    await rightClick('Errors', /Preview conversion/)
    expect(greyed()).toEqual(['Open'])
  })
})

describe('What was opened from a menu, while something else happens', () => {
  /** Comes back to the window, which asks for the page's lists again */
  const comeBack = () => act(async () => void window.dispatchEvent(new Event('focus')))
  const STALE = "Couldn't refresh this, so it shows what was read last."

  it.each([
    ["a Store's matters", '/stores/4', 'GET /v1/admin/matters', () => matterList(matterRows)],
    ["a Store's page", '/stores/4', 'GET /v1/admin/stores/4', () => clientWorkInfo],
    ["a client's page", '/clients/1', 'GET /v1/admin/clients/1', () => clientRows.find((one) => one.id === 1)],
  ] as const)('keeps Edit and what was typed in it while %s can’t be read again', async (_what, path, route, answer) => {
    let failing = false
    const { api } = await openList(path, { 'GET /v1/admin/clients/1': clientRows.find((one) => one.id === 1), [route]: () => (failing ? problem(503, 'server-error') : answer()) })
    fireEvent.contextMenu(await screen.findByRole('row', { name: /Charter Dispute/ }))
    await choose('Edit')
    const dialog = await screen.findByRole('dialog')
    const field = within(dialog).getByRole('textbox', { name: /Description/ }) as HTMLTextAreaElement
    fireEvent.change(field, { target: { value: 'Typed meanwhile' } })
    const before = api.callsTo(route).length
    failing = true
    await comeBack()
    await waitFor(() => expect(api.callsTo(route).length).toBeGreaterThan(before))
    // The list's own error, or the page's note
    await waitFor(() => expect(screen.queryByText(STALE) ?? screen.queryByText('Something went wrong.')).not.toBeNull())
    expect(screen.getByRole('dialog')).toBe(dialog)
    expect(field.isConnected && field.value).toBe('Typed meanwhile')
  })

  it("keeps a backend's Edit and what was typed in it while the backends can't be read again", async () => {
    let failing = false
    await openList('/backends', { 'GET /v1/admin/backends': () => (failing ? problem(500, 'server-error') : backendOverview()) })
    await rightClick('Backends', /Wasabi EU/)
    await choose('Edit')
    const dialog = await screen.findByRole('dialog')
    const field = within(dialog).getByRole('textbox', { name: 'Name' }) as HTMLInputElement
    fireEvent.change(field, { target: { value: 'Wasabi Archive' } })
    failing = true
    await comeBack()
    expect(await screen.findByText(STALE)).toBeTruthy()
    expect(screen.getByRole('dialog')).toBe(dialog)
    expect(field.isConnected && field.value).toBe('Wasabi Archive')
  })

  it.each([
    ["the page's own dialog", async () => {
      await userEvent.click(screen.getByRole('button', { name: 'New Store' }))
      await screen.findByRole('dialog', { name: 'New Store' })
    }],
    ["another row's menu", async () => void (await rightClick('Stores', /Firm/))],
  ])('drops a slow answer that comes once %s has opened', async (_what, moveOn) => {
    let answer: (store: typeof clientWorkInfo) => void = () => {}
    const { api } = await openList('/stores', { 'GET /v1/admin/stores/4': () => new Promise((resolve) => (answer = resolve)) })
    await rightClick('Stores', /Client Work/)
    await choose('Delete')
    await waitFor(() => expect(api.callsTo('GET /v1/admin/stores/4')).toHaveLength(1))
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    await moveOn()
    await act(async () => {
      answer(clientWorkInfo)
      // Longer than the wait for the menu to give the focus back
      await new Promise((resolve) => setTimeout(resolve, 700))
    })
    expect(question()).toBeNull()
  })

  it('counts the matters that need a new owner afresh when the server asks for one', async () => {
    let restored = false
    await openList('/users', {
      'GET /v1/admin/users/8': () => ({ ...users[8]!, mattersOwned: restored ? 3 : 0 }),
      'POST /v1/admin/users/*/delete': () => {
        restored = true
        return new ApiError(422, 'validation', 'x', { status: 422, code: 'validation', fields: [{ field: 'newOwnerId', code: 'required' }] })
      },
    })
    await rightClick('Users', /Sally Oldham/)
    await waitFor(() => expect(greyed()).toEqual([]))
    await choose('Delete…')
    const dialog = await asked()
    await userEvent.type(within(dialog).getByRole('textbox'), users[8]!.username)
    await userEvent.click(answerOf(dialog))
    await waitFor(() => expect(dialog.textContent).toContain('3 matters'))
  })
})
