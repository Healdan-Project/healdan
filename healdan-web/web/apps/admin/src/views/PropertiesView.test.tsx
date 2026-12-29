// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { settingsKeys } from '../settings/queries'
import { expectNoAxeViolations } from '../test/axe'
import type { adminComponents } from '@healdan/api'
import { firmSettings, problem, propertiesChoice, propertiesPage, propertiesRoutes, type Routes } from '../test/fakeApi'
import { slowAnswer } from '../test/slowAnswer'
import { renderApp } from '../test/renderApp'
import { propertiesKeys } from '../properties/queries'
import { workspaceKeys } from '../workspace/queries'

type A = adminComponents['schemas']
type Sent = { query?: Record<string, unknown>; body?: unknown }

// axe runs once for each state drawn. jsdom draws no colours: every colour is a token, which test/colours.test.ts checks.

const main = () => screen.getByRole('main')
const table = (name: string) => within(main()).getByRole('table', { name })
const rowsOf = (name: string) => within(table(name)).getAllByRole('row').slice(1)
const cellsOf = (row: HTMLElement) => within(row).getAllByRole('cell').map((cell) => cell.textContent)
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null

async function openProperties(path = '/settings/properties', routes: Routes = {}) {
  const server = propertiesRoutes()
  const rendered = await renderApp(path, { ...server, ...routes })
  await within(main()).findByRole('tablist', { name: 'Property Lists' })
  expect(within(main()).getByRole('heading', { level: 1, name: 'Properties' })).toBeTruthy()
  return { ...rendered, server }
}

/** A route that records what it was sent and answers as the fake server would */
function recording(route: (request: Sent) => unknown) {
  const sent: Sent[] = []
  return {
    sent,
    route: (request: Sent) => {
      sent.push({ query: request.query, body: request.body })
      return route(request)
    },
  }
}

describe('Settings > Properties: the page', () => {
  it('opens at /admin/settings/properties on Class and Subclass: each Class with its Subclasses, documents and the default', async () => {
    const { view } = await openProperties()
    const tabs = within(main()).getByRole('tablist', { name: 'Property Lists' })
    expect(within(tabs).getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['Class and Subclass', 'Custom Properties (3)', 'Built In', 'List Columns'])
    expect(within(tabs).getByRole('tab', { name: 'Class and Subclass' }).getAttribute('aria-selected')).toBe('true')
    expect(within(table('Classes')).getAllByRole('columnheader').map((one) => one.textContent)).toEqual(['Class', 'Subclasses', 'Documents', 'Order', 'Actions'])
    expect(rowsOf('Classes').map((row) => cellsOf(row).slice(0, 3))).toEqual([
      ['Agreements', '2', '212'],
      ['Correspondence', '3', '488'],
      ['Docs Default', '0', '391'],
      ['Email', '0', '0'],
      ['Pleadings', '2', '53'],
      ['Research', '0', '0'],
    ])
    // The first Class is chosen, its Subclasses beside it
    expect(within(table('Classes')).getByRole('button', { name: 'Agreements' }).getAttribute('aria-pressed')).toBe('true')
    expect(rowsOf('Subclasses of Agreements').map((row) => cellsOf(row).slice(0, 2))).toEqual([
      ['Lease', '140'],
      ['Loan', '72'],
    ])
    await expectNoAxeViolations(view.container)
  })

  it('opens List Columns, the last tab, at ?tab=columns', async () => {
    await openProperties('/settings/properties?tab=columns')
    expect(within(main()).getByRole('tab', { name: 'List Columns' }).getAttribute('aria-selected')).toBe('true')
    expect(within(main()).getByRole('tabpanel', { name: 'List Columns' })).toBeTruthy()
  })

  it('offers Remove only where nothing holds the word: not the Default Class, nor a Class held only by the Trash', async () => {
    await openProperties()
    const removes = within(table('Classes')).queryAllByRole('button', { name: /^Remove / })
    expect(removes.map((one) => one.getAttribute('aria-label'))).toEqual(['Remove Research'])
    await userEvent.click(within(table('Classes')).getByRole('button', { name: 'Correspondence' }))
    const subclasses = table('Subclasses of Correspondence')
    expect(within(subclasses).queryAllByRole('button', { name: /^Remove / }).map((one) => one.getAttribute('aria-label'))).toEqual(['Remove File Note'])
    expect(within(subclasses).getAllByRole('button', { name: /^Rename / })).toHaveLength(3)
  })

  it('says which Class is the default and links to Firm Settings, where it changes', async () => {
    await openProperties()
    await userEvent.click(within(table('Classes')).getByRole('button', { name: 'Docs' }))
    expect(within(main()).getByText("Docs is the Default Class, which a document gets when its folder sets none, so it can't be removed.")).toBeTruthy()
    expect(within(main()).getByRole('link', { name: 'Change the Default Class on Firm Settings' }).getAttribute('href')).toBe('/admin/settings/firm')
    expect(within(main()).getByText('Docs has no Subclasses.')).toBeTruthy()
  })

  it('keeps the tab in the address, and Built In has no controls', async () => {
    const { router, view } = await openProperties()
    await userEvent.click(within(main()).getByRole('tab', { name: 'Custom Properties (3)' }))
    await waitFor(() => expect(router.state.location.search).toEqual({ tab: 'custom' }))
    await userEvent.click(within(main()).getByRole('tab', { name: 'Built In' }))
    await waitFor(() => expect(router.state.location.search).toEqual({ tab: 'built-in' }))
    const panel = within(main()).getByRole('tabpanel', { name: 'Built In' })
    expect(within(panel).queryAllByRole('button')).toEqual([])
    expect(within(panel).queryAllByRole('textbox')).toEqual([])
    expect(rowsOf('Built In').map(cellsOf).slice(0, 3)).toEqual([
      ['Client', "From the matter it's filed in."],
      ['Matter', "From the matter it's filed in."],
      ['Class', "The Class list: set on a folder for what's filed in it, else the Default Class."],
    ])
    // Those only emails have say so
    expect(rowsOf('Built In').map(cellsOf).slice(-2).map((cells) => cells[0])).toEqual(['Old Document Number', 'From Emails Only'])
    expect(within(panel).getAllByText('Emails Only')).toHaveLength(1)
    await expectNoAxeViolations(view.container)
    await userEvent.click(within(main()).getByRole('tab', { name: 'List Columns' }))
    await waitFor(() => expect(router.state.location.search).toEqual({ tab: 'columns' }))
    expect(within(main()).getByRole('tabpanel', { name: 'List Columns' })).toBeTruthy()
    await userEvent.click(within(main()).getByRole('tab', { name: 'Class and Subclass' }))
    await waitFor(() => expect(router.state.location.search).toEqual({}))
  })

  it('opens on the tab the address names', async () => {
    await openProperties('/settings/properties?tab=custom')
    expect(within(main()).getByRole('tab', { name: 'Custom Properties (3)' }).getAttribute('aria-selected')).toBe('true')
    expect(table('Custom Properties')).toBeTruthy()
  })

  it('says a page that could not be read, with Try Again', async () => {
    await renderApp('/settings/properties', { 'GET /v1/admin/properties': problem(500, 'server-error') })
    expect(await within(main()).findByRole('button', { name: 'Try Again' })).toBeTruthy()
  })
})

describe('Settings > Properties: Classes and Subclasses', () => {
  it('adds a Class, and asks Firm Settings for its Classes again', async () => {
    const { api, queryClient } = await openProperties()
    queryClient.setQueryData(settingsKeys.firm, firmSettings)
    await userEvent.click(within(main()).getByRole('button', { name: 'Add Class' }))
    const dialog = await screen.findByRole('dialog', { name: 'Add Class' })
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Name' }), ' Memos {Enter}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(api.callsTo('POST /v1/admin/properties/classes')[0]!.body).toEqual({ name: 'Memos' })
    expect(rowsOf('Classes').map((row) => cellsOf(row)[0])).toContain('Memos')
    expect(await screen.findByText('Added Memos.')).toBeTruthy()
    expect(queryClient.getQueryState(settingsKeys.firm)?.isInvalidated).toBe(true)
  })

  it("asks the Workspace Editor's folder properties and search folders again after a change, as they name the words", async () => {
    const { queryClient } = await openProperties()
    queryClient.setQueryData(workspaceKeys.properties(5), { properties: [] })
    queryClient.setQueryData(workspaceKeys.searchFolder(9), {})
    queryClient.setQueryData(workspaceKeys.access(5), {})
    await userEvent.click(within(main()).getByRole('button', { name: 'Add Class' }))
    const dialog = await screen.findByRole('dialog', { name: 'Add Class' })
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Name' }), 'Memos{Enter}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(queryClient.getQueryState(workspaceKeys.properties(5))?.isInvalidated).toBe(true)
    expect(queryClient.getQueryState(workspaceKeys.searchFolder(9))?.isInvalidated).toBe(true)
    // A folder's access names no word
    expect(queryClient.getQueryState(workspaceKeys.access(5))?.isInvalidated).toBe(false)
  })

  it('renames a Class: the dialog says the documents follow, shows it is working, and sends it once', async () => {
    const slow = slowAnswer<void>()
    const server = propertiesRoutes()
    const renames = recording(async (request) => {
      await slow.answered
      return (server['PUT /v1/admin/properties/classes'] as (r: Sent) => unknown)(request)
    })
    const { api } = await openProperties('/settings/properties', { ...server, 'PUT /v1/admin/properties/classes': renames.route })
    await userEvent.click(within(table('Classes')).getByRole('button', { name: 'Correspondence' }))
    await userEvent.click(within(main()).getByRole('button', { name: 'Rename Class…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Rename Class Correspondence' })
    expect(dialog.textContent).toContain('The 488 documents that hold it follow the new name, and are indexed again.')
    expect(dialog.textContent).toContain('Folders, search folders and items in the Trash that hold it follow too. Earlier versions keep the old name.')
    const name = within(dialog).getByRole('textbox', { name: 'New Name' }) as HTMLInputElement
    expect(name.value).toBe('Correspondence')
    await userEvent.clear(name)
    await userEvent.type(name, 'Letters/Post 100%')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Rename' }))
    // Working: said, the field held, Cancel greyed, and a second press sends nothing
    expect(await within(dialog).findByText('Renaming. Everything that holds it follows, which can take a few seconds.')).toBeTruthy()
    expect(isDisabled(name)).toBe(true)
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Cancel' }))).toBe(true)
    fireEvent.submit(name.closest('form')!)
    slow.answer()
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(renames.sent).toEqual([{ query: { class: 'Correspondence' }, body: { name: 'Letters/Post 100%' } }])
    expect(api.callsTo('PUT /v1/admin/properties/classes')).toHaveLength(1)
    // The renamed Class stays chosen
    expect(within(table('Classes')).getByRole('button', { name: 'Letters/Post 100%' }).getAttribute('aria-pressed')).toBe('true')
    expect(await screen.findByText('Renamed Correspondence to Letters/Post 100%.')).toBeTruthy()
  })

  it("says a name another Class has beside the field, in the server's words", async () => {
    await openProperties('/settings/properties', {
      'PUT /v1/admin/properties/classes': new (await import('@healdan/api')).ApiError(422, 'validation', 'Fields', {
        fields: [{ field: 'name', code: 'name-taken', detail: "There's a Class named Pleadings already." }],
      }),
    })
    await userEvent.click(within(main()).getByRole('button', { name: 'Rename Class…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Rename Class Agreements' })
    const name = within(dialog).getByRole('textbox', { name: 'New Name' })
    await userEvent.clear(name)
    await userEvent.type(name, 'pleadings{Enter}')
    expect(await within(dialog).findByText("There's a Class named Pleadings already.")).toBeTruthy()
    expect(name.getAttribute('aria-invalid')).toBe('true')
  })

  it('keeps the dialog and what was typed when people are filing, and says to try again', async () => {
    const filing = 'People are filing just now, so nothing was changed. Try again in a moment.'
    await openProperties('/settings/properties', { 'PUT /v1/admin/properties/classes': problem(409, 'busy', filing) })
    await userEvent.click(within(main()).getByRole('button', { name: 'Rename Class…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Rename Class Agreements' })
    const name = within(dialog).getByRole('textbox', { name: 'New Name' }) as HTMLInputElement
    await userEvent.clear(name)
    await userEvent.type(name, 'Contracts{Enter}')
    // The server's sentence, which says what held the change
    expect((await within(dialog).findByRole('alert')).textContent).toBe(filing)
    expect(name.value).toBe('Contracts')
  })

  it('adds, renames and removes a Subclass, naming its Class in the query', async () => {
    const server = propertiesRoutes()
    const adds = recording(server['POST /v1/admin/properties/subclasses'] as (r: Sent) => unknown)
    const renames = recording(server['PUT /v1/admin/properties/subclasses'] as (r: Sent) => unknown)
    const removes = recording(server['DELETE /v1/admin/properties/subclasses'] as (r: Sent) => unknown)
    await openProperties('/settings/properties', {
      ...server,
      'POST /v1/admin/properties/subclasses': adds.route,
      'PUT /v1/admin/properties/subclasses': renames.route,
      'DELETE /v1/admin/properties/subclasses': removes.route,
    })
    await userEvent.click(within(table('Classes')).getByRole('button', { name: 'Correspondence' }))
    await userEvent.click(within(main()).getByRole('button', { name: 'Add Subclass' }))
    const add = await screen.findByRole('dialog', { name: 'Add a Subclass to Correspondence' })
    await userEvent.type(within(add).getByRole('textbox', { name: 'Name' }), 'Memo{Enter}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(adds.sent).toEqual([{ query: { class: 'Correspondence' }, body: { name: 'Memo' } }])

    await userEvent.click(within(table('Subclasses of Correspondence')).getByRole('button', { name: 'Rename Letter In' }))
    const rename = await screen.findByRole('dialog', { name: 'Rename Subclass Letter In' })
    expect(rename.textContent).toContain('The 171 documents that hold it follow the new name')
    const name = within(rename).getByRole('textbox', { name: 'New Name' })
    await userEvent.clear(name)
    await userEvent.type(name, 'Received{Enter}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(renames.sent).toEqual([{ query: { class: 'Correspondence', subclass: 'Letter In' }, body: { name: 'Received' } }])

    await userEvent.click(within(table('Subclasses of Correspondence')).getByRole('button', { name: 'Remove File Note' }))
    const question = await screen.findByRole('alertdialog', { name: 'Remove Subclass File Note?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Remove Subclass File Note?' })).toBeNull())
    expect(removes.sent).toEqual([{ query: { class: 'Correspondence', subclass: 'File Note' }, body: undefined }])
    expect(rowsOf('Subclasses of Correspondence').map((row) => cellsOf(row)[0])).toEqual(['Received', 'Letter Out', 'Memo'])
  })

  it('says how many holders, the Trash\'s among them, when a Remove met one the page did not show', async () => {
    const holders = new (await import('@healdan/api')).ApiError(409, 'in-use', 'Class Research can\'t be removed.', {
      code: 'in-use',
      documents: 0,
      folders: 1,
      searchFolders: 0,
      inTrash: 2,
      searchFolderNames: [],
    })
    const { api } = await openProperties('/settings/properties', { 'DELETE /v1/admin/properties/classes': holders })
    const reads = api.callsTo('GET /v1/admin/properties').length
    await userEvent.click(within(table('Classes')).getByRole('button', { name: 'Remove Research' }))
    const question = await screen.findByRole('alertdialog', { name: 'Remove Class Research?' })
    expect(question.textContent).toContain('Nothing holds it, so nothing else changes. Its Subclasses go with it.')
    await userEvent.click(within(question).getByRole('button', { name: 'Remove' }))
    expect((await within(question).findByRole('alert')).textContent).toBe("Something holds Research now, so it wasn't removed: 1 folder and 2 items in the Trash.")
    // The page is read again, so its rows say what holds what now
    await waitFor(() => expect(api.callsTo('GET /v1/admin/properties').length).toBeGreaterThan(reads))
  })

  it('moves a Class from the keyboard, sending the new order, the focus kept on the button moved', async () => {
    const server = propertiesRoutes()
    const orders = recording(server['PUT /v1/admin/properties/classes/order'] as (r: Sent) => unknown)
    await openProperties('/settings/properties', { ...server, 'PUT /v1/admin/properties/classes/order': orders.route })
    expect(isDisabled(within(table('Classes')).getByRole('button', { name: 'Move Agreements Up' }))).toBe(true)
    within(table('Classes')).getByRole('button', { name: 'Move Research Up' }).focus()
    await userEvent.keyboard('{Enter}')
    await waitFor(() => expect(rowsOf('Classes').map((row) => cellsOf(row)[0]).at(-2)).toBe('Research'))
    expect(orders.sent[0]!.body).toEqual({ names: ['Agreements', 'Correspondence', 'Docs', 'Email', 'Research', 'Pleadings'] })
    expect(await screen.findByText('Research is now 5 of 6.')).toBeTruthy()
    await waitFor(() => expect(document.activeElement).toBe(within(table('Classes')).getByRole('button', { name: 'Move Research Up' })))
  })

  it("says a Subclass order's refusal under its own Class only", async () => {
    const refused = "Class Correspondence's Subclass list has changed since the page was loaded. Reload it and try again."
    await openProperties('/settings/properties', { 'PUT /v1/admin/properties/subclasses/order': problem(409, 'refused', refused) })
    await userEvent.click(within(table('Classes')).getByRole('button', { name: 'Correspondence' }))
    within(table('Subclasses of Correspondence')).getByRole('button', { name: 'Move Letter Out Up' }).focus()
    await userEvent.keyboard('{Enter}')
    expect(await within(main()).findByText(refused)).toBeTruthy()
    await userEvent.click(within(table('Classes')).getByRole('button', { name: 'Agreements' }))
    await waitFor(() => expect(within(main()).queryByText(refused)).toBeNull())
  })

  it('moves a Subclass by dragging its row onto another', async () => {
    const server = propertiesRoutes()
    const orders = recording(server['PUT /v1/admin/properties/subclasses/order'] as (r: Sent) => unknown)
    await openProperties('/settings/properties', { ...server, 'PUT /v1/admin/properties/subclasses/order': orders.route })
    await userEvent.click(within(table('Classes')).getByRole('button', { name: 'Correspondence' }))
    const [first, , last] = rowsOf('Subclasses of Correspondence')
    expect(first!.getAttribute('draggable')).toBe('true')
    const dataTransfer = { setData: () => undefined, getData: () => '', effectAllowed: 'move', dropEffect: 'move' }
    fireEvent.dragStart(last!, { dataTransfer })
    fireEvent.dragOver(first!, { dataTransfer })
    expect(first!.getAttribute('data-drop')).toBe('before')
    fireEvent.drop(first!, { dataTransfer })
    fireEvent.dragEnd(last!, { dataTransfer })
    await waitFor(() => expect(orders.sent).toEqual([{ query: { class: 'Correspondence' }, body: { names: ['File Note', 'Letter In', 'Letter Out'] } }]))
    await waitFor(() => expect(rowsOf('Subclasses of Correspondence').map((row) => cellsOf(row)[0])).toEqual(['File Note', 'Letter In', 'Letter Out']))
  })
})

describe('Settings > Properties: custom properties', () => {
  async function openCustom(routes: Routes = {}) {
    const rendered = await openProperties('/settings/properties?tab=custom', routes)
    await within(main()).findByRole('table', { name: 'Custom Properties' })
    return rendered
  }

  it('lists each with its kind, choices and documents with a value', async () => {
    const { view } = await openCustom()
    expect(within(main()).getByText('Properties the firm adds. A folder can set one for everything filed in it.')).toBeTruthy()
    expect(rowsOf('Custom Properties').map((row) => cellsOf(row).slice(0, 5))).toEqual([
      ['Counterparty', 'Text', 'Every Class', '—', '96'],
      ['Privilege', 'List', 'Every Class', 'None, Legal Advice, Litigation', '31'],
      ['Review Date', 'Date', 'Every Class', '—', '0'],
    ])
    expect(within(table('Custom Properties')).getAllByRole('button', { name: /^Edit / }).map((one) => one.getAttribute('aria-label'))).toEqual([
      'Edit Counterparty',
      'Edit Privilege',
      'Edit Review Date',
    ])
    await expectNoAxeViolations(view.container)
  })

  it('adds a List property with its choices, said before Add Property where they would be refused', async () => {
    const server = propertiesRoutes()
    const adds = recording(server['POST /v1/admin/properties/custom'] as (r: Sent) => unknown)
    const { view } = await openCustom({ ...server, 'POST /v1/admin/properties/custom': adds.route })
    await userEvent.click(within(main()).getByRole('button', { name: 'Add Property' }))
    const dialog = await screen.findByRole('dialog', { name: 'Add Property' })
    expect(dialog.textContent).toContain("Kinds: Text, Number, Date, Yes or No, List, Person. The kind can't change once the property exists.")
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Name' }), 'Status')
    await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Kind' }), 'LIST')
    const choices = within(dialog).getByRole('group', { name: 'Choices' })
    expect(within(dialog).getByText('Add at least one choice.')).toBeTruthy()
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Add Property' }))).toBe(true)
    await userEvent.click(within(choices).getByRole('button', { name: 'Add Choice' }))
    await userEvent.type(within(choices).getByRole('textbox', { name: 'Choice 1' }), 'Open')
    await userEvent.click(within(choices).getByRole('button', { name: 'Add Choice' }))
    await userEvent.type(within(choices).getByRole('textbox', { name: 'Choice 2' }), ' open')
    expect(within(dialog).getByText('Two choices are named open.')).toBeTruthy()
    await userEvent.clear(within(choices).getByRole('textbox', { name: 'Choice 2' }))
    await userEvent.type(within(choices).getByRole('textbox', { name: 'Choice 2' }), 'Closed')
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add Property' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(adds.sent[0]!.body).toEqual({ label: 'Status', kind: 'LIST', choices: ['Open', 'Closed'] })
    expect(rowsOf('Custom Properties').map((row) => cellsOf(row)[0])).toContain('Status')
  })

  it("edits a property: its kind can't be changed, a choice renamed carries its documents, one held can't be removed", async () => {
    const server = propertiesRoutes()
    const edits = recording(server['PUT /v1/admin/properties/custom'] as (r: Sent) => unknown)
    await openCustom({ ...server, 'PUT /v1/admin/properties/custom': edits.route })
    await userEvent.click(within(table('Custom Properties')).getByRole('button', { name: 'Edit Privilege' }))
    const dialog = await screen.findByRole('dialog', { name: 'Edit Privilege' })
    expect(within(dialog).queryByRole('combobox', { name: 'Kind' })).toBeNull()
    expect(dialog.textContent).toContain("Kind: List. The kind can't change once the property exists.")
    // Held, so neither the property nor its held choices can be removed
    expect(within(dialog).queryByRole('button', { name: 'Remove Property…' })).toBeNull()
    const choices = within(dialog).getByRole('group', { name: 'Choices' })
    expect(within(choices).queryByRole('button', { name: 'Remove Litigation' })).toBeNull()
    expect(within(choices).getByRole('button', { name: 'Remove None' })).toBeTruthy()
    const litigation = within(choices).getByRole('textbox', { name: 'Choice 3' })
    await userEvent.clear(litigation)
    await userEvent.type(litigation, 'Disputes')
    await userEvent.click(within(choices).getByRole('button', { name: 'Remove None' }))
    await userEvent.click(within(choices).getByRole('button', { name: 'Move Disputes Up' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(edits.sent).toEqual([
      {
        query: { name: 'privilege' },
        body: { label: 'Privilege', choices: [{ from: 'Litigation', to: 'Disputes' }, { from: 'Legal Advice', to: 'Legal Advice' }] },
      },
    ])
  })

  it('says a choice removed in Edit that something holds now by its name, and reads which choices are held again', async () => {
    const { ApiError } = await import('@healdan/api')
    const start = propertiesPage()
    for (const property of start.custom) property.choices = property.choices.map((choice) => ({ ...choice, held: false }))
    const server = propertiesRoutes(start)
    const read = server['GET /v1/admin/properties'] as () => A['PropertiesPage']
    let refused = false
    await openCustom({
      ...server,
      'GET /v1/admin/properties': () => {
        const page = read()
        // Since the page was read, someone filed under Legal Advice
        if (refused)
          for (const property of page.custom)
            property.choices = property.choices.map((choice) => (choice.name === 'Legal Advice' ? { ...choice, held: true } : choice))
        return page
      },
      'PUT /v1/admin/properties/custom': () => {
        refused = true
        return new ApiError(409, 'in-use', "Something holds None.", { code: 'in-use', documents: 1, folders: 0, searchFolders: 0, inTrash: 0 })
      },
    })
    await userEvent.click(within(table('Custom Properties')).getByRole('button', { name: 'Edit Privilege' }))
    const dialog = await screen.findByRole('dialog', { name: 'Edit Privilege' })
    const choices = within(dialog).getByRole('group', { name: 'Choices' })
    expect(within(choices).getByRole('button', { name: 'Remove Legal Advice' })).toBeTruthy()
    await userEvent.click(within(choices).getByRole('button', { name: 'Remove None' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))

    expect((await within(dialog).findByRole('alert')).textContent).toBe("Something holds None now, so it wasn't removed: 1 document.")
    await waitFor(() => expect(within(choices).queryByRole('button', { name: 'Remove Legal Advice' })).toBeNull())
    expect(within(choices).getByRole('textbox', { name: 'Choice 1' })).toBeTruthy()
  })

  it('says "a choice you removed" when Edit removed more than one and something holds one', async () => {
    const { ApiError } = await import('@healdan/api')
    const page = propertiesPage()
    for (const property of page.custom) property.choices = property.choices.map((choice) => ({ ...choice, held: false }))
    await openCustom({
      ...propertiesRoutes(page),
      'PUT /v1/admin/properties/custom': new ApiError(409, 'in-use', 'Held.', { code: 'in-use', documents: 0, folders: 1, searchFolders: 0, inTrash: 0 }),
    })
    await userEvent.click(within(table('Custom Properties')).getByRole('button', { name: 'Edit Privilege' }))
    const dialog = await screen.findByRole('dialog', { name: 'Edit Privilege' })
    const choices = within(dialog).getByRole('group', { name: 'Choices' })
    await userEvent.click(within(choices).getByRole('button', { name: 'Remove None' }))
    await userEvent.click(within(choices).getByRole('button', { name: 'Remove Litigation' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))

    expect((await within(dialog).findByRole('alert')).textContent).toBe("Something holds a choice you removed now, so it wasn't removed: 1 folder.")
  })

  it('edits a property of another kind without choices, and removes one nothing holds after asking', async () => {
    const server = propertiesRoutes()
    const edits = recording(server['PUT /v1/admin/properties/custom'] as (r: Sent) => unknown)
    const removes = recording(server['DELETE /v1/admin/properties/custom'] as (r: Sent) => unknown)
    await openCustom({ ...server, 'PUT /v1/admin/properties/custom': edits.route, 'DELETE /v1/admin/properties/custom': removes.route })
    await userEvent.click(within(table('Custom Properties')).getByRole('button', { name: 'Edit Review Date' }))
    let dialog = await screen.findByRole('dialog', { name: 'Edit Review Date' })
    expect(within(dialog).queryByRole('group', { name: 'Choices' })).toBeNull()
    const name = within(dialog).getByRole('textbox', { name: 'Name' })
    await userEvent.clear(name)
    await userEvent.type(name, 'Review By{Enter}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(edits.sent).toEqual([{ query: { name: 'reviewdate' }, body: { label: 'Review By' } }])

    await userEvent.click(within(table('Custom Properties')).getByRole('button', { name: 'Edit Review By' }))
    dialog = await screen.findByRole('dialog', { name: 'Edit Review By' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Property…' }))
    const question = await screen.findByRole('alertdialog', { name: 'Remove Review By?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Remove Review By?' })).toBeNull())
    expect(removes.sent).toEqual([{ query: { name: 'reviewdate' }, body: undefined }])
    expect(rowsOf('Custom Properties').map((row) => cellsOf(row)[0])).toEqual(['Counterparty', 'Privilege'])
  })

  it("says a label the server refuses beside Name, and an answer that isn't a field's above the buttons", async () => {
    const { ApiError } = await import('@healdan/api')
    await openCustom({
      'POST /v1/admin/properties/custom': new ApiError(422, 'validation', 'Fields', {
        fields: [{ field: 'label', code: 'name-taken', detail: "There's a property named Class already." }],
      }),
    })
    await userEvent.click(within(main()).getByRole('button', { name: 'Add Property' }))
    const dialog = await screen.findByRole('dialog', { name: 'Add Property' })
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Name' }), 'class')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add Property' }))
    expect(await within(dialog).findByText("There's a property named Class already.")).toBeTruthy()
    expect(within(dialog).getByRole('textbox', { name: 'Name' }).getAttribute('aria-invalid')).toBe('true')
  })

  it('moves a custom property from the keyboard', async () => {
    const server = propertiesRoutes()
    const orders = recording(server['PUT /v1/admin/properties/custom/order'] as (r: Sent) => unknown)
    await openCustom({ ...server, 'PUT /v1/admin/properties/custom/order': orders.route })
    await userEvent.click(within(table('Custom Properties')).getByRole('button', { name: 'Move Review Date Up' }))
    await waitFor(() => expect(orders.sent[0]!.body).toEqual({ names: ['counterparty', 'reviewdate', 'privilege'] }))
    await waitFor(() => expect(rowsOf('Custom Properties').map((row) => cellsOf(row)[0])).toEqual(['Counterparty', 'Review Date', 'Privilege']))
  })

  it('reads an empty page', async () => {
    await renderApp('/settings/properties?tab=custom', { ...propertiesRoutes(propertiesPage({ custom: [] })) })
    expect(await within(main()).findByText('The firm has added no properties yet.')).toBeTruthy()
    await act(async () => undefined)
  })
})

describe('Settings > Properties: the Classes a property applies to', () => {
  async function openCustom(page: A['PropertiesPage'] = propertiesPage(), routes: Routes = {}) {
    const server = propertiesRoutes(page)
    const rendered = await openProperties('/settings/properties?tab=custom', { ...server, ...routes })
    await within(main()).findByRole('table', { name: 'Custom Properties' })
    return { ...rendered, server }
  }

  /** Invoice No, of the Classes given, held by the Classes given */
  function invoices(classes: string[] | null, heldByClass: Record<string, number> = {}, over: Partial<A['CustomProperty']> = {}): A['PropertiesPage'] {
    const held = Object.keys(heldByClass).length > 0
    // Every hidden value can be cleared, unless `over` says otherwise
    const hiddenClearable = classes === null ? 0 : Object.entries(heldByClass).reduce((sum, [name, n]) => (classes.includes(name) ? sum : sum + n), 0)
    return propertiesPage({ custom: [{ name: 'invoiceno', label: 'Invoice No', kind: 'TEXT', documents: 0, held, choices: [], classes, heldByClass, hiddenClearable, ...over }] })
  }

  async function edit(name = 'Invoice No') {
    await userEvent.click(within(table('Custom Properties')).getByRole('button', { name: `Edit ${name}` }))
    return screen.findByRole('dialog', { name: `Edit ${name}` })
  }

  const only = (dialog: HTMLElement) => within(dialog).getByRole('radio', { name: 'Only These Classes' })
  const tick = (dialog: HTMLElement, name: string) => userEvent.click(within(dialog).getByRole('checkbox', { name }))
  const save = (dialog: HTMLElement) => within(dialog).getByRole('button', { name: 'Save' })
  const sentTo = (api: { callsTo: (route: string) => { query?: unknown; body?: unknown }[] }, route: string) =>
    api.callsTo(route).map(({ query, body }) => ({ query, body }))

  it('adds a property for chosen Classes', async () => {
    const { api, view } = await openCustom()
    await userEvent.click(within(main()).getByRole('button', { name: 'Add Property' }))
    const dialog = await screen.findByRole('dialog', { name: 'Add Property' })
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Name' }), 'Invoice No')
    expect((within(dialog).getByRole('radio', { name: 'Every Class' }) as HTMLInputElement).checked).toBe(true)
    expect(within(dialog).queryByRole('checkbox')).toBeNull()
    await userEvent.click(only(dialog))
    expect(within(dialog).getAllByRole('checkbox').map((box) => box.closest('label')!.textContent)).toEqual(propertiesPage().classes.map((one) => one.name))
    // Ticked out of order, sent in the Classes' order
    await tick(dialog, 'Docs')
    await tick(dialog, 'Agreements')
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add Property' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(api.callsTo('POST /v1/admin/properties/custom')[0]!.body).toEqual({ label: 'Invoice No', kind: 'TEXT', classes: ['Agreements', 'Docs'] })
  })

  it('Save waits for a Class to be ticked', async () => {
    await openCustom(invoices(null))
    const dialog = await edit()
    await userEvent.click(only(dialog))
    expect(within(dialog).getByText('Tick at least one Class.')).toBeTruthy()
    expect(isDisabled(save(dialog))).toBe(true)
    await tick(dialog, 'Docs')
    expect(within(dialog).queryByText('Tick at least one Class.')).toBeNull()
    expect(isDisabled(save(dialog))).toBe(false)
  })

  it('opens a No Class property with none ticked, saying how to show it again', async () => {
    const { api } = await openCustom(invoices([]))
    const dialog = await edit()
    expect((only(dialog) as HTMLInputElement).checked).toBe(true)
    expect(within(dialog).getByText('Tick a Class, or Every Class, to show this property again.')).toBeTruthy()
    expect(isDisabled(save(dialog))).toBe(true)
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Every Class' }))
    await userEvent.click(save(dialog))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(api.callsTo('PUT /v1/admin/properties/custom')[0]!.body).toEqual({ label: 'Invoice No', classes: null })
  })

  it('says how many values unticking hides', async () => {
    await openCustom(invoices(null, { Docs: 4, Agreements: 2, Pleadings: 1 }))
    const dialog = await edit()
    await userEvent.click(only(dialog))
    await tick(dialog, 'Docs')
    expect(within(dialog).getByText('3 documents and folders of the Classes you unticked have a value. The values stay, hidden.')).toBeTruthy()
    await tick(dialog, 'Agreements')
    expect(within(dialog).getByText('1 document or folder of the Classes you unticked has a value. The value stays, hidden.')).toBeTruthy()
    await tick(dialog, 'Pleadings')
    expect(within(dialog).queryByText(/you unticked/)).toBeNull()
  })

  it("an edit that doesn't touch Applies To sends no classes", async () => {
    const { api } = await openCustom(invoices(['Agreements', 'Docs']))
    const dialog = await edit()
    // Unticked and ticked again: the same Classes
    await tick(dialog, 'Agreements')
    await tick(dialog, 'Agreements')
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Name' }), ' 2{Enter}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(api.callsTo('PUT /v1/admin/properties/custom')[0]!.body).toEqual({ label: 'Invoice No 2' })
  })

  it("the Applies To column: Every Class, the Classes in their own order, or No Class, marked", async () => {
    const base = propertiesPage().custom
    const custom = [base[0]!, { ...base[1]!, classes: ['Docs', 'Agreements'] }, { ...base[2]!, classes: [] }]
    const { view } = await openCustom(propertiesPage({ custom }))
    expect(within(table('Custom Properties')).getAllByRole('columnheader').map((one) => one.textContent).slice(0, 3)).toEqual(['Name', 'Kind', 'Applies To'])
    expect(rowsOf('Custom Properties').map((row) => cellsOf(row)[2])).toEqual(['Every Class', 'Agreements, Docs', 'No Class'])
    expect(within(rowsOf('Custom Properties')[2]!).getByText('No Class').closest('[data-status="attention"]')).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })

  it('offers to clear hidden values that block a removal', async () => {
    const { api, view } = await openCustom(invoices(['Docs'], { Agreements: 3, Pleadings: 2 }))
    const dialog = await edit()
    expect(within(dialog).queryByRole('button', { name: 'Remove Property…' })).toBeNull()
    expect(within(dialog).getByText("5 documents and folders hold a value that's hidden, as this property doesn't apply to them.")).toBeTruthy()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Clear Hidden Values…' }))
    const question = await screen.findByRole('alertdialog', { name: 'Clear Hidden Values' })
    expect(question.textContent).toContain(
      "This removes Invoice No from 5 documents and folders it doesn't apply to. A value that something below still shows is left alone. It can't be undone.",
    )
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(within(question).getByRole('button', { name: 'Clear Values' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Clear Hidden Values' })).toBeNull())
    expect(sentTo(api, 'DELETE /v1/admin/properties/custom/hidden')).toEqual([{ query: { name: 'invoiceno' }, body: undefined }])
    expect(within(dialog).queryByRole('button', { name: 'Clear Hidden Values…' })).toBeNull()
    // The button went with the question it opened: the focus goes to the Name
    await waitFor(() => expect(document.activeElement).toBe(within(dialog).getByRole('textbox', { name: 'Name' })))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Property…' }))
    await userEvent.click(within(await screen.findByRole('alertdialog', { name: 'Remove Invoice No?' })).getByRole('button', { name: 'Remove' }))
    expect(await within(main()).findByText('The firm has added no properties yet.')).toBeTruthy()
  })

  it('offers it too when a removal is refused for hidden values the page did not show', async () => {
    const { ApiError } = await import('@healdan/api')
    const server = propertiesRoutes(invoices(['Docs']))
    let refused = false
    const { api } = await openCustom(invoices(['Docs']), {
      ...server,
      'DELETE /v1/admin/properties/custom': (request: Sent) => {
        if (refused) return (server['DELETE /v1/admin/properties/custom'] as (r: Sent) => unknown)(request)
        refused = true
        // Since the page was read, a document of a Class it applies to was given another
        Object.assign(server.page().custom[0]!, { held: true, heldByClass: { Agreements: 1 }, hiddenClearable: 1 })
        return new ApiError(409, 'in-use', 'Held.', { code: 'in-use', documents: 1, folders: 0, searchFolders: 0, inTrash: 0 })
      },
    })
    const dialog = await edit()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Property…' }))
    const question = await screen.findByRole('alertdialog', { name: 'Remove Invoice No?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Remove' }))
    expect(await within(question).findByText("1 document or folder holds a value that's hidden, as this property doesn't apply to it.")).toBeTruthy()
    expect(within(question).getByRole('alert').textContent).toBe("Something holds Invoice No now, so it wasn't removed: 1 document.")
    await userEvent.click(within(question).getByRole('button', { name: 'Clear Hidden Values…' }))
    const clear = await screen.findByRole('alertdialog', { name: 'Clear Hidden Values' })
    await userEvent.click(within(clear).getByRole('button', { name: 'Clear Values' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Clear Hidden Values' })).toBeNull())
    // The question is asked afresh, without the refusal, and has the focus
    const again = screen.getByRole('alertdialog', { name: 'Remove Invoice No?' })
    expect(within(again).queryByRole('alert')).toBeNull()
    expect(within(again).queryByRole('button', { name: 'Clear Hidden Values…' })).toBeNull()
    await waitFor(() => expect(again.contains(document.activeElement)).toBe(true))
    await userEvent.click(within(again).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Remove Invoice No?' })).toBeNull())
    expect(api.callsTo('DELETE /v1/admin/properties/custom')).toHaveLength(2)
  })

  /** The `in-use` a search folder's rule gives, over its counts */
  async function namedIn(names: A['NamedSearchFolder'][], counts: { searchFolders?: number; inTrash?: number }) {
    const { ApiError } = await import('@healdan/api')
    return new ApiError(409, 'in-use', 'Held.', { code: 'in-use', documents: 0, folders: 0, searchFolders: 0, inTrash: 0, ...counts, searchFolderNames: names })
  }
  const unpaid = { id: 56, name: 'Unpaid', in: '1001.1 – Charter Dispute', trash: false }

  it('names the search folders whose rules hold an Applies To change back, what was ticked kept', async () => {
    const { api } = await openCustom(invoices(['Agreements', 'Docs']), {
      'PUT /v1/admin/properties/custom': await namedIn([unpaid, { id: 57, name: 'Late', in: 'Litigation', trash: true }, { id: 58, name: 'Old', in: null, trash: true }, { id: 59, name: 'Lost', in: null, trash: false }], { searchFolders: 2, inTrash: 2 }),
    })
    const reads = api.callsTo('GET /v1/admin/properties').length
    const dialog = await edit()
    await tick(dialog, 'Docs')
    await userEvent.click(save(dialog))
    expect((await within(dialog).findByRole('alert')).textContent).toBe(
      "The rules of search folders name Invoice No where it would stop applying, so nothing was saved: 2 search folders and 2 items in the Trash. Search folders whose rules name it: Unpaid (1001.1 – Charter Dispute), Late (Litigation, in the Trash), Old (in the Trash), Lost.",
    )
    expect((within(dialog).getByRole('checkbox', { name: 'Docs' }) as HTMLInputElement).checked).toBe(false)
    await waitFor(() => expect(api.callsTo('GET /v1/admin/properties').length).toBeGreaterThan(reads))
  })

  it('names five of the search folders that hold a removal back, and how many there are in all', async () => {
    const names = [unpaid, ...['A', 'B', 'C', 'D'].map((name, i) => ({ id: 60 + i, name, in: 'Litigation', trash: false }))]
    await openCustom(invoices(null), { 'DELETE /v1/admin/properties/custom': await namedIn(names, { searchFolders: 7 }) })
    const dialog = await edit()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Property…' }))
    const question = await screen.findByRole('alertdialog', { name: 'Remove Invoice No?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Remove' }))
    expect((await within(question).findByRole('alert')).textContent).toBe(
      "Something holds Invoice No now, so it wasn't removed: 7 search folders. The first 5 search folders whose rules name it: Unpaid (1001.1 – Charter Dispute), A (Litigation), B (Litigation), C (Litigation), D (Litigation).",
    )
  })

  it('says the first five only where more search folders than those five are known to hold it back', async () => {
    const live = [unpaid, ...['A', 'B', 'C', 'D'].map((name, i) => ({ id: 60 + i, name, in: 'Litigation', trash: false }))]
    const all = 'Unpaid (1001.1 – Charter Dispute), A (Litigation), B (Litigation), C (Litigation), D (Litigation)'
    const removal = async (names: A['NamedSearchFolder'][], counts: { searchFolders?: number; inTrash?: number }) => {
      const { inUseOf } = await import('../properties/queries')
      return (inUseOf(await namedIn(names, counts), 'Paid') as { message: string }).message
    }
    const classes = async (counts: { searchFolders?: number; inTrash?: number }) => {
      const { inUseOf } = await import('../properties/queries')
      return (inUseOf(await namedIn(live, counts), 'Paid', 'classes') as { message: string }).message
    }

    // Exactly five, and what's in the Trash is documents and folders as far as anyone can tell
    expect(await removal(live, { searchFolders: 5 })).toContain(`: 5 search folders. Search folders whose rules name it: ${all}.`)
    expect(await removal(live, { searchFolders: 5, inTrash: 2 })).toContain(`: 5 search folders and 2 items in the Trash. Search folders whose rules name it: ${all}.`)
    expect(await removal(live, { searchFolders: 6 })).toContain(`The first 5 search folders whose rules name it: ${all}.`)
    // A change of the Classes counts search folders alone, in the Trash too
    expect(await classes({ searchFolders: 5 })).toContain(` Search folders whose rules name it: ${all}.`)
    expect(await classes({ searchFolders: 5, inTrash: 1 })).toContain(`The first 5 search folders whose rules name it: ${all}.`)
  })

  it("blames a choice, not Applies To, when another administrator's new choice is held and only the name was changed", async () => {
    const { ApiError } = await import('@healdan/api')
    const held = new ApiError(409, 'in-use', 'Held.', { code: 'in-use', documents: 1, folders: 0, searchFolders: 0, inTrash: 0, searchFolderNames: [] })
    await openCustom(propertiesPage(), { 'PUT /v1/admin/properties/custom': held })
    const dialog = await edit('Privilege')
    await userEvent.type(within(dialog).getByRole('textbox', { name: /^Name/ }), ' Kind')
    await userEvent.click(save(dialog))
    expect((await within(dialog).findByRole('alert')).textContent).toBe("Something holds a choice you removed now, so it wasn't removed: 1 document.")
  })

  it("says either when an Edit took away both a choice and a Class", async () => {
    const page = propertiesPage()
    Object.assign(page.custom[1]!, { classes: ['Agreements', 'Docs'], heldByClass: {}, choices: [propertiesChoice('None'), propertiesChoice('Legal Advice')] })
    await openCustom(page, { 'PUT /v1/admin/properties/custom': await namedIn([unpaid], { searchFolders: 1 }) })
    const dialog = await edit('Privilege')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove None' }))
    await tick(dialog, 'Docs')
    await userEvent.click(save(dialog))
    expect((await within(dialog).findByRole('alert')).textContent).toBe(
      "Something holds a choice or a Class you removed now, so it wasn't removed: 1 search folder. Search folders whose rules name it: Unpaid (1001.1 – Charter Dispute).",
    )
  })

  /** Privilege of Docs alone, two of its choices held hidden by Correspondence */
  function hiddenChoices(clearable: [number, number] = [4, 2]): A['PropertiesPage'] {
    const page = structuredClone(propertiesPage())
    Object.assign(page.custom[1]!, {
      classes: ['Docs'],
      heldByClass: { Correspondence: 6 },
      hiddenClearable: clearable[0] + clearable[1],
      choices: [propertiesChoice('None'), propertiesChoice('Legal Advice', 0, 4, clearable[0]), propertiesChoice('Litigation', 0, 2, clearable[1])],
    })
    return page
  }

  const clearName = (choice: string) => `Clear Hidden Values of ${choice}…`

  it("clears one choice's hidden values, the question naming it, each button named for its choice", async () => {
    const { api } = await openCustom(hiddenChoices())
    const dialog = await edit('Privilege')
    const choices = within(dialog).getByRole('group', { name: 'Choices' })
    expect(within(choices).getByText("4 documents and folders hold Legal Advice, hidden, as this property doesn't apply to them.")).toBeTruthy()
    expect(within(choices).getByRole('button', { name: clearName('Litigation') })).toBeTruthy()
    await userEvent.click(within(choices).getByRole('button', { name: clearName('Legal Advice') }))
    const question = await screen.findByRole('alertdialog', { name: 'Clear Hidden Values' })
    expect(question.textContent).toContain(
      "This removes the choice Legal Advice of Privilege from 4 documents and folders it doesn't apply to. A value that something below still shows is left alone. It can't be undone.",
    )
    await userEvent.click(within(question).getByRole('button', { name: 'Clear Values' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Clear Hidden Values' })).toBeNull())
    expect(sentTo(api, 'DELETE /v1/admin/properties/custom/hidden')).toEqual([{ query: { name: 'privilege', choice: 'Legal Advice' }, body: undefined }])
    // Nothing holds it now, so it can be removed; the focus goes to its field, the button gone
    expect(within(choices).getByRole('button', { name: 'Remove Legal Advice' })).toBeTruthy()
    expect(within(choices).queryByRole('button', { name: clearName('Legal Advice') })).toBeNull()
    await waitFor(() => expect(document.activeElement).toBe(within(choices).getByRole('textbox', { name: 'Choice 2' })))
  })

  it('counts in the question only what a clear would delete', async () => {
    await openCustom(invoices(['Docs'], { Agreements: 5 }, { hiddenClearable: 2 }))
    const dialog = await edit()
    expect(within(dialog).getByText("5 documents and folders hold a value that's hidden, as this property doesn't apply to them.")).toBeTruthy()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Clear Hidden Values…' }))
    const question = await screen.findByRole('alertdialog', { name: 'Clear Hidden Values' })
    expect(question.textContent).toContain('This removes Invoice No from 2 documents and folders')
  })

  it("offers no clear where nothing can be cleared, and says why, for the property and for a choice", async () => {
    const kept = "They can't be cleared: each still gets its value from a folder above it, passes it to something that shows it, or is in the Trash."
    await openCustom(hiddenChoices([0, 0]))
    const dialog = await edit('Privilege')
    expect(within(dialog).getByText("6 documents and folders hold a value that's hidden, as this property doesn't apply to them.")).toBeTruthy()
    expect(within(dialog).getByText("4 documents and folders hold Legal Advice, hidden, as this property doesn't apply to them.")).toBeTruthy()
    expect(within(dialog).getAllByText(kept)).toHaveLength(3)
    expect(within(dialog).queryByRole('button', { name: /^Clear Hidden Values/ })).toBeNull()
  })

  it('says it of one alone, for the property and for a choice', async () => {
    const page = hiddenChoices([0, 0])
    Object.assign(page.custom[1]!, { heldByClass: { Correspondence: 1 }, choices: [propertiesChoice('None'), propertiesChoice('Legal Advice', 0, 1, 0)] })
    await openCustom(page)
    const dialog = await edit('Privilege')
    expect(within(dialog).getByText("1 document or folder holds a value that's hidden, as this property doesn't apply to it.")).toBeTruthy()
    expect(within(dialog).getByText("1 document or folder holds Legal Advice, hidden, as this property doesn't apply to it.")).toBeTruthy()
    expect(within(dialog).getAllByText("It can't be cleared: it still gets its value from a folder above it, passes it to something that shows it, or is in the Trash.")).toHaveLength(2)
  })

  it('offers no clear while Applies To has unsaved changes', async () => {
    await openCustom(hiddenChoices())
    const dialog = await edit('Privilege')
    await tick(dialog, 'Agreements')
    for (const name of ['Clear Hidden Values…', clearName('Legal Advice'), clearName('Litigation')])
      expect(isDisabled(within(dialog).getByRole('button', { name }))).toBe(true)
    expect(within(dialog).getAllByText('Save your changes to Applies To first.')).toHaveLength(3)
    await tick(dialog, 'Agreements')
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Clear Hidden Values…' }))).toBe(false)
    expect(within(dialog).queryByText('Save your changes to Applies To first.')).toBeNull()
  })

  it('sends no classes with a new label when someone else has renamed a ticked Class meanwhile', async () => {
    const server = propertiesRoutes(invoices(['Agreements']))
    const { api, queryClient } = await openCustom(invoices(['Agreements']), server)
    const dialog = await edit()
    server.page().classes[0]!.name = 'Contracts'
    Object.assign(server.page().custom[0]!, { classes: ['Contracts'], heldByClass: { Contracts: 2 } })
    await act(() => queryClient.refetchQueries({ queryKey: propertiesKeys.page }))
    await within(dialog).findByRole('checkbox', { name: 'Contracts' })
    expect(within(dialog).queryByText(/you unticked/)).toBeNull()
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Name' }), ' 2{Enter}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(api.callsTo('PUT /v1/admin/properties/custom')[0]!.body).toEqual({ label: 'Invoice No 2' })
  })

  it('counts only the Classes unticked now, where some were already hidden', async () => {
    await openCustom(invoices(['Agreements', 'Docs'], { Agreements: 2, Docs: 4, Pleadings: 7 }))
    const dialog = await edit()
    expect(within(dialog).queryByText(/you unticked/)).toBeNull()
    await tick(dialog, 'Agreements')
    expect(within(dialog).getByText('2 documents and folders of the Classes you unticked have a value. The values stay, hidden.')).toBeTruthy()
  })

  it('offers a clear when Save is refused for a removed choice that hidden values hold, and drops the refusal after', async () => {
    const { ApiError } = await import('@healdan/api')
    const start = () => propertiesPage({ custom: [{ ...propertiesPage().custom[1]!, classes: ['Docs'], heldByClass: {}, held: false, choices: [propertiesChoice('None'), propertiesChoice('Legal Advice')] }] })
    const server = propertiesRoutes(start())
    const { api } = await openCustom(start(), {
      ...server,
      'PUT /v1/admin/properties/custom': () => {
        // Since the page was read, a hidden value of the choice removed here came to hold it
        Object.assign(server.page().custom[0]!, { held: true, heldByClass: { Agreements: 3 }, hiddenClearable: 3, choices: [propertiesChoice('None'), propertiesChoice('Legal Advice', 0, 3)] })
        return new ApiError(409, 'in-use', 'Held.', { code: 'in-use', documents: 3, folders: 0, searchFolders: 0, inTrash: 0 })
      },
    })
    const dialog = await edit('Privilege')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Legal Advice' }))
    await userEvent.click(save(dialog))
    expect((await within(dialog).findByRole('alert')).textContent).toBe("Something holds Legal Advice now, so it wasn't removed: 3 documents.")
    await userEvent.click(await within(dialog).findByRole('button', { name: clearName('Legal Advice') }))
    const question = await screen.findByRole('alertdialog', { name: 'Clear Hidden Values' })
    expect(question.textContent).toContain('the choice Legal Advice of Privilege from 3 documents and folders')
    await userEvent.click(within(question).getByRole('button', { name: 'Clear Values' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Clear Hidden Values' })).toBeNull())
    expect(sentTo(api, 'DELETE /v1/admin/properties/custom/hidden')).toEqual([{ query: { name: 'privilege', choice: 'Legal Advice' }, body: undefined }])
    expect(within(dialog).queryByRole('alert')).toBeNull()
    expect(within(dialog).queryByRole('button', { name: clearName('Legal Advice') })).toBeNull()
    await waitFor(() => expect(document.activeElement).toBe(within(dialog).getByRole('textbox', { name: 'Name' })))
  })
})
