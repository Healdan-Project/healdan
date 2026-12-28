// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { tooltipOf } from '../test/tooltip'
import {
  charterAccess,
  charterProperties,
  charterTree,
  classOptions,
  deletedFolder,
  folderAccess,
  folderNode,
  folderProperties,
  groupRow,
  personRow,
  problem,
  restoredFolder,
  ruleColumns,
  ruleRoutes,
  searchFolders,
  tom,
  userList,
  workspaceRoutes,
  wsPartners,
  type FakeApi,
  type Routes,
} from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { PERMISSIONS, permissionsOf } from './levels'
import { workspaceKeys } from './queries'

type A = adminComponents['schemas']

const LABEL = '1001.1 – Charter Dispute – MV Northern Star'
const main = () => screen.getByRole('main')
const tree = () => within(main()).getByRole('treegrid', { name: `Folders of ${LABEL}` })
const row = (name: string | RegExp) => within(tree()).getByRole('row', { name })
/** The panel of the folder chosen in the tree */
const panel = () => within(main()).getByRole('region', { name: 'Chosen Folder' })
const access = () => within(main()).getByRole('table', { name: /^Who Can Use / })
/** Each row of Who Can Use This Folder: its name and its access, as a menu's value or as text */
function accessRows() {
  return within(access())
    .getAllByRole('row')
    .slice(1)
    .map((tr) => {
      const select = tr.querySelector('select')
      const level = select ? select.options[select.selectedIndex]!.textContent : tr.querySelectorAll('td')[0]!.textContent
      return [tr.querySelector('th')!.textContent, level]
    })
}

/** Matter 1001.1's Workspace tab, once its tree and its own folder's access have come */
async function openWorkspace(routes: Routes = {}) {
  const rendered = await renderApp('/matters/11?tab=workspace', { ...workspaceRoutes(), ...routes })
  await within(main()).findByRole('treegrid', { name: `Folders of ${LABEL}` })
  await within(main()).findByRole('table', { name: `Who Can Use ${LABEL}` })
  return rendered
}

/** Chooses a folder in the tree, and waits for its access */
async function choose(name: string) {
  fireEvent.click(row(new RegExp(`^${name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}`)))
  await within(main()).findByRole('table', { name: `Who Can Use ${name}` })
}

const putsTo = (api: FakeApi, id: number) => api.callsTo(`PUT /v1/admin/folders/${id}/access`).map((call) => call.body)

/** A toast, by its message: an alert dialog of the toast region */
const toastOf = async (text: string) => (await screen.findByText(text)).closest('[role="alertdialog"]') as HTMLElement

const isDisabled = (element: Element) => element.matches(':disabled')

/** Presses Tab until the element has the focus, as a person with no mouse would, 40 presses at most */
async function tabTo(element: Element) {
  for (let i = 0; i < 40 && document.activeElement !== element; i++) await userEvent.tab()
  expect(document.activeElement).toBe(element)
}

describe('The Workspace Editor: the tree', () => {
  it("shows every folder and search folder, a lock on each with permissions of its own, and the matter's own folder chosen", async () => {
    const { view } = await openWorkspace()
    const names = within(tree())
      .getAllByRole('row')
      .map((one) => one.getAttribute('aria-label') ?? one.textContent)
    expect(names).toEqual([
      `${LABEL}, Own Permissions`,
      'Correspondence',
      'Drafts',
      'Evidence, Own Permissions',
      'Pleadings',
      'Privileged, Own Permissions',
      "Counsel's Advice",
      'Emails in This Matter',
      'My Recent Docs Here',
    ])
    // A lock, drawn, on just those three
    expect(within(tree()).getAllByTitle('Own Permissions')).toHaveLength(3)
    expect(row(/^Evidence/).querySelector('[title="Own Permissions"]')).toBeTruthy()
    expect(row(/^Drafts/).querySelector('[title="Own Permissions"]')).toBeNull()
    // The matter's own folder is chosen, and who can use it shown
    expect(row(new RegExp(`^${LABEL}`)).getAttribute('aria-current')).toBe('page')
    expect(within(panel()).getByRole('heading', { level: 2 }).textContent).toBe(LABEL)
    expect(accessRows()).toEqual([
      ['Everyone', 'Read/Write'],
      ['Partners', 'Read/Write'],
      ['Tom Reeve Owner', 'Full Access'],
    ])
    expect(within(panel()).getByText("This is the matter's own folder: Edit renames the matter, and Delete moves it to the Trash.")).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })

  it("loads a folder's access when it's chosen, Read alone and any other set shown as Custom", async () => {
    const { api, view } = await openWorkspace()
    await choose('Evidence')
    expect(api.callsTo('GET /v1/admin/folders/113/access')).toHaveLength(1)
    expect(row(/^Evidence/).getAttribute('aria-current')).toBe('page')
    expect(accessRows()).toEqual([
      ['Everyone', 'Custom'],
      ['Partners', 'Custom'],
      ['Tom Reeve Owner', 'Full Access'],
    ])
    // The menu offers the three levels, and Custom only for a row that is
    const everyone = within(access()).getByRole('combobox', { name: 'Access for Everyone' })
    expect(within(everyone).getAllByRole('option').map((option) => option.textContent)).toEqual(['Read Only', 'Read/Write', 'Full Access', 'Custom'])
    const tom = within(access()).getByRole('combobox', { name: 'Access for Tom Reeve' })
    expect(within(tom).getAllByRole('option').map((option) => option.textContent)).toEqual(['Read Only', 'Read/Write', 'Full Access'])
    await expectNoAxeViolations(view.container)
  })
})

describe('Who Can Use This Folder', () => {
  it('sets exactly a level’s permissions, and Save sends each row as flags, a row the server listed by its group’s id', async () => {
    const { api } = await openWorkspace({ 'PUT /v1/admin/folders/110/access': charterAccess[110] })
    const save = within(panel()).getByRole('button', { name: 'Save' })
    expect(save.hasAttribute('disabled')).toBe(true)
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    expect(save.hasAttribute('disabled')).toBe(false)
    await userEvent.click(save)
    await waitFor(() =>
      expect(putsTo(api, 110)).toEqual([
        {
          rows: [
            { groupId: 2, permissions: ['read', 'download', 'print', 'email', 'preview'] },
            { groupId: 20, permissions: permissionsOf('read-write') },
            { groupId: 106, permissions: [...PERMISSIONS] },
          ],
        },
      ]),
    )
    expect(await screen.findByText(`Saved who can use ${LABEL}`)).toBeTruthy()
  })

  it("sends a person's row the server listed back by their own group's id, so a person whose account has gone doesn't stop the save", async () => {
    const gone = personRow({ id: 12, username: 'jo', name: 'Jo Lister' }, 'read-only')
    const { api } = await openWorkspace({
      'GET /v1/admin/folders/113/access': folderAccess(113, [groupRow(wsPartners, 'read-write'), gone, personRow(tom, 'full-access', { owner: true })]),
      'PUT /v1/admin/folders/113/access': charterAccess[113],
    })
    await choose('Evidence')
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Partners' }), 'full-access')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(putsTo(api, 113)).toHaveLength(1))
    expect((putsTo(api, 113)[0] as A['FolderAccessChange']).rows).toEqual([
      { groupId: 20, permissions: [...PERMISSIONS] },
      { groupId: 112, permissions: permissionsOf('read-only') },
      { groupId: 106, permissions: [...PERMISSIONS] },
    ])
  })

  it('edits the 25 permissions one by one under Show Every Permission, a row that matches no level shown as Custom', async () => {
    const { api, view } = await openWorkspace({ 'PUT /v1/admin/folders/110/access': charterAccess[110] })
    const every = within(panel()).getByRole('button', { name: 'Show Every Permission' })
    expect(every.getAttribute('aria-expanded')).toBe('false')
    await userEvent.click(every)
    expect(every.getAttribute('aria-expanded')).toBe('true')
    const everyone = within(panel()).getByRole('group', { name: 'Every Permission of Everyone' })
    const boxes = within(everyone).getAllByRole('checkbox')
    expect(boxes.map((box) => box.closest('label')!.textContent)).toEqual([
      'Read', 'Download', 'Write', 'Add', 'Security', 'Immutable', 'Delete', 'Rename', 'Import', 'Export', 'Sign', 'Archive', 'Workflow',
      'Calendar', 'Subscription', 'Print', 'Password', 'Move', 'Email', 'Automation', 'Store', 'Reading Request', 'Preview', 'Custom ID', 'Revision',
    ])
    expect(boxes.filter((box) => (box as HTMLInputElement).checked)).toHaveLength(10)
    await expectNoAxeViolations(view.container)
    await userEvent.click(within(everyone).getByRole('checkbox', { name: 'Delete' }))
    expect(accessRows()[0]).toEqual(['Everyone', 'Custom'])
    await userEvent.click(within(everyone).getByRole('checkbox', { name: 'Sign' }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(putsTo(api, 110)).toHaveLength(1))
    const [sent] = putsTo(api, 110) as A['FolderAccessChange'][]
    expect(sent!.rows![0]).toEqual({ groupId: 2, permissions: ['read', 'download', 'write', 'add', 'rename', 'sign', 'print', 'move', 'email', 'preview'] })
  })

  it("says a row left with no permission before Save, which waits for it", async () => {
    await openWorkspace()
    await choose('Evidence')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Show Every Permission' }))
    await userEvent.click(within(within(panel()).getByRole('group', { name: 'Every Permission of Everyone' })).getByRole('checkbox', { name: 'Read' }))
    expect(within(panel()).getByText('Everyone has no permission left. Give it one, or remove it.')).toBeTruthy()
    expect(within(panel()).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(true)
    await userEvent.click(within(access()).getByRole('button', { name: 'Remove Everyone' }))
    expect(within(panel()).queryByText('Everyone has no permission left. Give it one, or remove it.')).toBeNull()
    expect(within(panel()).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(false)
  })

  it("keeps the owner's row on the matter's own folder, at Full Access, and lets it go from a folder inside", async () => {
    const { api } = await openWorkspace({ 'PUT /v1/admin/folders/110/access': charterAccess[110] })
    expect(within(access()).queryByRole('button', { name: 'Remove Tom Reeve' })).toBeNull()
    expect(within(panel()).getByText("The owner's row stays on the matter's own folder, with Full Access.")).toBeTruthy()
    // Its access is shown, not offered to change, in the menu or one by one
    expect(within(access()).queryByRole('combobox', { name: 'Access for Tom Reeve' })).toBeNull()
    expect(accessRows()[2]).toEqual(['Tom Reeve Owner', 'Full Access'])
    await userEvent.click(within(panel()).getByRole('button', { name: 'Show Every Permission' }))
    const tomsEvery = within(panel()).getByRole('group', { name: 'Every Permission of Tom Reeve' })
    expect(within(tomsEvery).getAllByRole('checkbox').every((box) => box.matches(':disabled') && (box as HTMLInputElement).checked)).toBe(true)
    expect(within(within(panel()).getByRole('group', { name: 'Every Permission of Partners' })).getByRole('checkbox', { name: 'Read' }).matches(':disabled')).toBe(false)
    await userEvent.click(within(access()).getByRole('button', { name: 'Remove Everyone' }))
    expect(accessRows().map(([name]) => name)).toEqual(['Partners', 'Tom Reeve Owner'])
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect((putsTo(api, 110)[0] as A['FolderAccessChange']).rows).toHaveLength(2))
    await choose('Privileged')
    expect(within(access()).getByRole('button', { name: 'Remove Tom Reeve' })).toBeTruthy()
    expect(within(access()).getByRole('combobox', { name: 'Access for Tom Reeve' })).toBeTruthy()
  })

  it("sends the owner's row on the matter's own folder with every permission, whatever was stored for a read-only account", async () => {
    const stored = { ...charterAccess[110]!, rows: charterAccess[110]!.rows.map((one) => (one.owner ? { ...one, permissions: permissionsOf('read-only') } : one)) }
    const { api } = await openWorkspace({ 'GET /v1/admin/folders/110/access': stored, 'PUT /v1/admin/folders/110/access': charterAccess[110] })
    expect(accessRows()[2]).toEqual(['Tom Reeve Owner', 'Full Access'])
    await userEvent.click(within(access()).getByRole('button', { name: 'Remove Everyone' }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(putsTo(api, 110)).toHaveLength(1))
    const owner = (putsTo(api, 110)[0] as A['FolderAccessChange']).rows!.find((one) => one.userId === tom.id || one.groupId === 106)
    expect(owner?.permissions).toEqual([...PERMISSIONS])
  })

  it("moves the focus to the next row's Remove once a row is removed, and to Add Person or Group when none follows", async () => {
    await openWorkspace()
    // On the matter's own folder the owner's row, last, has no Remove
    await userEvent.click(within(access()).getByRole('button', { name: 'Remove Everyone' }))
    expect(document.activeElement).toBe(within(access()).getByRole('button', { name: 'Remove Partners' }))
    await userEvent.click(within(access()).getByRole('button', { name: 'Remove Partners' }))
    expect(document.activeElement).toBe(within(panel()).getByRole('button', { name: 'Add Person or Group' }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Discard Changes' }))
    await choose('Evidence')
    await userEvent.click(within(access()).getByRole('button', { name: 'Remove Tom Reeve' }))
    expect(document.activeElement).toBe(within(panel()).getByRole('button', { name: 'Add Person or Group' }))
  })

  it('takes back what was changed with Discard Changes', async () => {
    await openWorkspace()
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Partners' }), 'full-access')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Discard Changes' }))
    expect(accessRows()[1]).toEqual(['Partners', 'Read/Write'])
    expect(within(panel()).queryByRole('button', { name: 'Discard Changes' })).toBeNull()
  })

  it('shows whose permissions a folder follows, and Set Own Permissions makes them its own', async () => {
    const { api, view } = await openWorkspace({
      'PUT /v1/admin/folders/111/access': { ...charterAccess[110]!, folderId: 111 },
    })
    await choose('Correspondence')
    expect(within(panel()).getByText(`It follows the permissions of ${LABEL}.`)).toBeTruthy()
    // Shown, not edited
    expect(within(access()).queryAllByRole('combobox')).toEqual([])
    expect(within(panel()).queryByRole('button', { name: 'Save' })).toBeNull()
    expect(within(panel()).queryByRole('button', { name: 'Add Person or Group' })).toBeNull()
    expect(accessRows()).toEqual([
      ['Everyone', 'Read/Write'],
      ['Partners', 'Read/Write'],
      ['Tom Reeve Owner', 'Full Access'],
    ])
    await expectNoAxeViolations(view.container)
    await userEvent.click(within(panel()).getByRole('button', { name: 'Set Own Permissions' }))
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(putsTo(api, 111)).toHaveLength(1))
    expect((putsTo(api, 111)[0] as A['FolderAccessChange']).rows![0]).toEqual({ groupId: 2, permissions: permissionsOf('read-only') })
  })

  it('names the folders below that follow the one giving up its own permissions, as they take its parent’s too', async () => {
    await openWorkspace()
    await choose('Privileged')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Follow Parent' }))
    const dialog = await screen.findByRole('alertdialog', { name: `Follow the Permissions of ${LABEL}?` })
    expect(within(dialog).getByText(`Privileged gives up its own permissions, and takes those of ${LABEL} from then on.`)).toBeTruthy()
    expect(within(dialog).getByText("Counsel's Advice follows it, so it takes them too.")).toBeTruthy()
    await expectNoAxeViolations(dialog)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    // A folder with nothing below it says nothing of what's below
    await choose('Evidence')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Follow Parent' }))
    const evidence = await screen.findByRole('alertdialog', { name: `Follow the Permissions of ${LABEL}?` })
    expect(within(evidence).queryByText(/follows? it, so/)).toBeNull()
  })

  it("asks before Follow Parent, which gives up the folder's own permissions, and isn't offered on the matter's own folder", async () => {
    const { api } = await openWorkspace({ 'PUT /v1/admin/folders/113/access': { ...charterAccess[111]!, folderId: 113 } })
    expect(within(panel()).queryByRole('button', { name: 'Follow Parent' })).toBeNull()
    await choose('Evidence')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Follow Parent' }))
    const dialog = await screen.findByRole('alertdialog', { name: `Follow the Permissions of ${LABEL}?` })
    expect(within(dialog).getByText(`Evidence gives up its own permissions, and takes those of ${LABEL} from then on.`)).toBeTruthy()
    await expectNoAxeViolations(dialog)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Follow Parent' }))
    await waitFor(() => expect(putsTo(api, 113)).toEqual([{ followParent: true }]))
    expect(await within(panel()).findByText(`It follows the permissions of ${LABEL}.`)).toBeTruthy()
  })

  it('adds a person or a group, found by one search of both, at Read Only, and sends a person added here by their id', async () => {
    const { api } = await openWorkspace({ 'PUT /v1/admin/folders/110/access': charterAccess[110] })
    await userEvent.click(within(panel()).getByRole('button', { name: 'Add Person or Group' }))
    let dialog = await screen.findByRole('dialog', { name: 'Add Person or Group' })
    const find = within(dialog).getByRole('combobox', { name: 'Find a Person or Group' })
    await userEvent.type(find, 'a')
    await waitFor(() => expect(api.callsTo('GET /v1/admin/groups').at(-1)?.query).toEqual({ q: 'a', limit: 20 }))
    await waitFor(() => expect(api.callsTo('GET /v1/users').at(-1)?.query).toEqual({ q: 'a' }))
    // Each with its query's signal, so a search nobody waits for any more is called off
    expect(api.callsTo('GET /v1/admin/groups').at(-1)?.signal).toBeInstanceOf(AbortSignal)
    expect(api.callsTo('GET /v1/users').at(-1)?.signal).toBeInstanceOf(AbortSignal)
    const list = await screen.findByRole('listbox')
    // Partners is already in the list, so only Trainees is offered among the groups
    expect(within(list).getByRole('group', { name: 'Groups' })).toBeTruthy()
    expect(within(within(list).getByRole('group', { name: 'Groups' })).getAllByRole('option').map((one) => one.textContent)).toEqual(['Trainees'])
    expect(within(within(list).getByRole('group', { name: 'People' })).getAllByRole('option').map((one) => one.textContent)).toEqual(['Helen Ashcombehelen', 'Sam Okaforsam'])
    await expectNoAxeViolations(dialog)
    await userEvent.click(within(list).getByRole('option', { name: /Sam Okafor/ }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(accessRows()).toEqual([
      ['Everyone', 'Read/Write'],
      ['Partners', 'Read/Write'],
      ['Sam Okafor', 'Read Only'],
      ['Tom Reeve Owner', 'Full Access'],
    ])
    await userEvent.click(within(panel()).getByRole('button', { name: 'Add Person or Group' }))
    dialog = await screen.findByRole('dialog', { name: 'Add Person or Group' })
    await userEvent.type(within(dialog).getByRole('combobox', { name: 'Find a Person or Group' }), 'train')
    await userEvent.click(await screen.findByRole('option', { name: 'Trainees' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(putsTo(api, 110)).toHaveLength(1))
    expect((putsTo(api, 110)[0] as A['FolderAccessChange']).rows).toEqual([
      { groupId: 2, permissions: permissionsOf('read-write') },
      { groupId: 20, permissions: permissionsOf('read-write') },
      { groupId: 21, permissions: permissionsOf('read-only') },
      { userId: 10, permissions: permissionsOf('read-only') },
      { groupId: 106, permissions: [...PERMISSIONS] },
    ])
  })

  it("shows the server's refusal beside Save, in the rule's words, and keeps what was changed", async () => {
    await openWorkspace({ 'PUT /v1/admin/folders/110/access': problem(409, 'refused', 'guest can be given Read Only at most.') })
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'full-access')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    const alert = await within(panel()).findByRole('alert')
    expect(alert.textContent).toBe('guest can be given Read Only at most.')
    expect(accessRows()[0]).toEqual(['Everyone', 'Full Access'])
    await expectNoAxeViolations(panel())
  })

  it('offers Apply to Subfolders only where the server does, and asks first, naming the folders below whose own permissions it replaces', async () => {
    const { api } = await openWorkspace({ 'POST /v1/admin/folders/110/apply-access': undefined })
    await userEvent.click(within(panel()).getByRole('button', { name: 'Apply to Subfolders' }))
    const dialog = await screen.findByRole('alertdialog', { name: `Apply to the Subfolders of ${LABEL}?` })
    expect(within(dialog).getByText(`Every folder and search folder below ${LABEL}, at every level, gives up permissions of its own and follows these from then on.`)).toBeTruthy()
    expect(within(dialog).getByText('These have permissions of their own now, which are replaced, so they are opened up to these: Evidence and Privileged.')).toBeTruthy()
    await expectNoAxeViolations(dialog)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Apply to Subfolders' }))
    await waitFor(() => expect(api.callsTo('POST /v1/admin/folders/110/apply-access')).toHaveLength(1))
    expect(await screen.findByText(`The subfolders of ${LABEL} now follow it`)).toBeTruthy()
    // A folder with nothing below it isn't offered it
    await choose('Correspondence')
    expect(within(panel()).queryByRole('button', { name: 'Apply to Subfolders' })).toBeNull()
  })

  it('waits for the changes to be saved before applying them to the subfolders', async () => {
    await openWorkspace()
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Partners' }), 'full-access')
    expect(within(panel()).getByRole('button', { name: 'Apply to Subfolders' }).hasAttribute('disabled')).toBe(true)
    expect(within(panel()).getByText('Save the changes before applying them to the subfolders.')).toBeTruthy()
  })
})

describe("The Workspace Editor's folders", () => {
  it('makes a folder in the folder chosen, saying first that a name is taken, and chooses it', async () => {
    let shown: A['WorkspaceNode'] = charterTree
    const made = folderNode(120, 'Exhibits')
    const { api } = await openWorkspace({
      'GET /v1/admin/workspaces/*/tree': () => shown,
      'POST /v1/admin/folders/110/children': () => {
        shown = { ...charterTree, children: [...charterTree.children.slice(0, 3), made, ...charterTree.children.slice(3)] }
        return made
      },
      'GET /v1/admin/folders/120/access': { ...charterAccess[111]!, folderId: 120 },
    })
    await userEvent.click(within(main()).getByRole('button', { name: 'New Folder' }))
    const dialog = await screen.findByRole('dialog', { name: `New Folder in ${LABEL}` })
    const name = within(dialog).getByRole('textbox', { name: /Name/ })
    await userEvent.type(name, 'drafts')
    expect(within(dialog).getByText("There's already a folder called drafts here.")).toBeTruthy()
    expect(within(dialog).getByRole('button', { name: 'Create' }).hasAttribute('disabled')).toBe(true)
    await expectNoAxeViolations(dialog)
    await userEvent.clear(name)
    await userEvent.type(name, ' Exhibits ')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(api.callsTo('POST /v1/admin/folders/110/children').map((call) => call.body)).toEqual([{ name: 'Exhibits' }])
    await waitFor(() => expect(row(/^Exhibits/).getAttribute('aria-current')).toBe('page'))
    expect(await within(main()).findByRole('table', { name: 'Who Can Use Exhibits' })).toBeTruthy()
  })

  it('renames a folder from its panel, or by F2 in the tree', async () => {
    const { api } = await openWorkspace({ 'PATCH /v1/admin/folders/*': undefined })
    await choose('Drafts')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Rename' }))
    let dialog = await screen.findByRole('dialog', { name: 'Rename Drafts' })
    const name = within(dialog).getByRole('textbox', { name: /Name/ })
    expect(within(dialog).getByRole('button', { name: 'Rename' }).hasAttribute('disabled')).toBe(true)
    await userEvent.clear(name)
    await userEvent.type(name, 'Pleadings')
    expect(within(dialog).getByText("There's already a folder called Pleadings here.")).toBeTruthy()
    await userEvent.clear(name)
    await userEvent.type(name, 'Draft Pleadings')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Rename' }))
    await waitFor(() => expect(api.callsTo('PATCH /v1/admin/folders/112').map((call) => call.body)).toEqual([{ name: 'Draft Pleadings' }]))

    // A search folder too, by the same route
    fireEvent.keyDown(row(/^My Recent Docs Here/), { key: 'F2' })
    dialog = await screen.findByRole('dialog', { name: 'Rename My Recent Docs Here' })
    await userEvent.clear(within(dialog).getByRole('textbox', { name: /Name/ }))
    await userEvent.type(within(dialog).getByRole('textbox', { name: /Name/ }), 'Mine, Lately')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Rename' }))
    await waitFor(() => expect(api.callsTo('PATCH /v1/admin/folders/119').map((call) => call.body)).toEqual([{ name: 'Mine, Lately' }]))
  })

  it("says why the matter's own folder isn't renamed or deleted here", async () => {
    const { api } = await openWorkspace()
    expect(within(panel()).queryByRole('button', { name: 'Rename' })).toBeNull()
    expect(within(panel()).queryByRole('button', { name: 'Delete' })).toBeNull()
    const note = "This is the matter's own folder: Edit renames the matter, and Delete moves it to the Trash."
    expect(screen.getAllByText(note)).toHaveLength(1)
    // F2 and Delete say it again, as a toast
    fireEvent.keyDown(row(new RegExp(`^${LABEL}`)), { key: 'F2' })
    await waitFor(() => expect(screen.getAllByText(note)).toHaveLength(2))
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(api.callsTo('PATCH /v1/admin/folders/*')).toEqual([])
  })

  it('moves a folder within the workspace, saying first where it is already', async () => {
    const { api } = await openWorkspace({ 'POST /v1/admin/folders/112/move': undefined })
    await choose('Drafts')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Move To…' }))
    const dialog = await screen.findByRole('dialog', { name: 'Move Drafts To…' })
    const into = within(dialog).getByRole('combobox', { name: /Into/ })
    // Folders only, and not the folder itself
    expect(within(into).getAllByRole('option').map((option) => option.textContent)).toEqual([
      LABEL,
      `${LABEL} › Correspondence`,
      `${LABEL} › Evidence`,
      `${LABEL} › Pleadings`,
      `${LABEL} › Privileged`,
      `${LABEL} › Privileged › Counsel's Advice`,
    ])
    await userEvent.selectOptions(into, '110')
    expect(within(dialog).getByText("It's in that folder already.")).toBeTruthy()
    expect(within(dialog).getByRole('button', { name: 'Move' }).hasAttribute('disabled')).toBe(true)
    await expectNoAxeViolations(dialog)
    await userEvent.selectOptions(into, '115')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Move' }))
    await waitFor(() => expect(api.callsTo('POST /v1/admin/folders/112/move').map((call) => call.body)).toEqual([{ folderId: 115 }]))
    expect(await screen.findByText('Moved Drafts to Privileged')).toBeTruthy()
  })

  it('asks before a delete, naming what the folder holds, and chooses its parent after', async () => {
    const { api } = await openWorkspace({
      'GET /v1/folders/115/contents': { folders: 1, documents: 3 },
      'DELETE /v1/admin/folders/115': deletedFolder({ trashItemId: 905, folders: 1, documents: 3 }),
    })
    await choose('Privileged')
    fireEvent.keyDown(row(/^Privileged/), { key: 'Delete' })
    const dialog = await screen.findByRole('alertdialog', { name: 'Move Privileged to the Trash?' })
    expect(await within(dialog).findByText('It holds 1 folder and 3 documents, which go with it.')).toBeTruthy()
    expect(within(dialog).getByText('An administrator can restore it from the Trash in Healdan.')).toBeTruthy()
    await expectNoAxeViolations(dialog)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Move to Trash' }))
    await waitFor(() => expect(api.callsTo('DELETE /v1/admin/folders/115')).toHaveLength(1))
    expect(await screen.findByText('Moved Privileged to the Trash')).toBeTruthy()
    await waitFor(() => expect(within(panel()).getByRole('heading', { level: 2 }).textContent).toBe(LABEL))
  })

  it("offers Undo on a matter's folder's delete, which restores the delete's Trash item back where it was, once", async () => {
    let trees = 0
    const { api } = await openWorkspace({
      'GET /v1/admin/workspaces/110/tree': () => {
        trees++
        return charterTree
      },
      'GET /v1/folders/115/contents': { folders: 1, documents: 3 },
      'DELETE /v1/admin/folders/115': deletedFolder({ trashItemId: 905, folders: 1, documents: 3 }),
      'POST /v1/trash/905/restore': restoredFolder(905, 'Privileged'),
    })
    fireEvent.keyDown(row(/^Privileged/), { key: 'Delete' })
    const dialog = await screen.findByRole('alertdialog', { name: 'Move Privileged to the Trash?' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Move to Trash' }))
    const done = await toastOf('Moved Privileged to the Trash')
    const undo = within(done).getByRole('button', { name: 'Undo' })
    await expectNoAxeViolations(done)
    const before = trees
    // Both presses before the toast has gone
    fireEvent.click(undo)
    fireEvent.click(undo)
    expect(await screen.findByText('Restored "Privileged"')).toBeTruthy()
    // No folderId: back where it was
    expect(api.callsTo('POST /v1/trash/*/restore').map((call) => [call.path, call.body])).toEqual([['/v1/trash/905/restore', undefined]])
    // The tree is asked again, so the folder shows
    await waitFor(() => expect(trees).toBeGreaterThan(before))
  })

  it.each([
    ['restored already', problem(404, 'not-found'), "Couldn't restore Drafts: It's already been restored, or it's no longer in the Trash."],
    [
      'its place gone',
      problem(409, 'place-gone'),
      "Couldn't restore Drafts: The folder it was deleted from is gone, or you can't restore into it. Restore it from the Trash to choose another place.",
    ],
    ["the rule's own words", problem(409, 'refused', 'Another folder in it is called Drafts.'), "Couldn't restore Drafts: Another folder in it is called Drafts."],
  ])("says why Undo didn't restore the folder: %s", async (_why, refusal, said) => {
    const { api } = await openWorkspace({
      'GET /v1/folders/112/contents': { folders: 0, documents: 0 },
      'DELETE /v1/admin/folders/112': deletedFolder({ trashItemId: 906 }),
      'POST /v1/trash/906/restore': refusal,
    })
    fireEvent.keyDown(row(/^Drafts/), { key: 'Delete' })
    await userEvent.click(within(await screen.findByRole('alertdialog', { name: 'Move Drafts to the Trash?' })).getByRole('button', { name: 'Move to Trash' }))
    await userEvent.click(within(await toastOf('Moved Drafts to the Trash')).getByRole('button', { name: 'Undo' }))
    expect(await screen.findByText(said)).toBeTruthy()
    expect(api.callsTo('POST /v1/trash/906/restore')).toHaveLength(1)
    expect(screen.queryByText(/^Restored/)).toBeNull()
  })
})

describe('The values a folder sets', () => {
  it("shows each value, where it comes from, and saves every property shown, a Subclass offered only within its Class", async () => {
    const { api, view } = await openWorkspace({
      'PUT /v1/admin/folders/111/properties': ({ body }: { body?: unknown }) => ({ folderId: 111, properties: [] as A['FolderProperty'][], ...(body as object) }),
    })
    // The matter's own folder: the install's default Class
    const values = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    expect((within(values).getByRole('combobox', { name: 'Class' }) as HTMLSelectElement).value).toBe('')
    expect(within(values).getByText("The install's default: Correspondence")).toBeTruthy()
    await choose('Correspondence')
    const own = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    await waitFor(() => expect((within(own).getByRole('combobox', { name: 'Class' }) as HTMLSelectElement).value).toBe('Correspondence'))
    const subclass = within(own).getByRole('combobox', { name: 'Subclass' }) as HTMLSelectElement
    expect(subclass.value).toBe('Letters')
    expect(within(subclass).getAllByRole('option').map((option) => option.textContent)).toEqual(['Not Set Here', 'Emails', 'Letters'])
    await expectNoAxeViolations(view.container)
    await userEvent.selectOptions(subclass, 'Emails')
    await userEvent.click(within(own).getByRole('button', { name: 'Save Values' }))
    await waitFor(() =>
      expect(api.callsTo('PUT /v1/admin/folders/111/properties').map((call) => call.body)).toEqual([{ values: { docclass: 'Correspondence', docsubclass: 'Emails', confidential: null } }]),
    )
  })

  it("sends back the server's own value of each field left alone, a day, a folder, a document and a person as they came", async () => {
    const local = { source: 'local' as const, inheritedFrom: null, options: null, classes: null }
    const values: A['FolderProperties'] = {
      folderId: 112,
      properties: [
        { name: 'docclass', label: 'Class', type: 'string', value: 'Evidence', source: 'local', inheritedFrom: null, options: classOptions, classes: null },
        // Midnight in Rome on 5 March, which is the 4th in UTC
        { name: 'filed', label: 'Filed', type: 'date', value: '2026-03-04T23:00:00Z', ...local },
        { name: 'related', label: 'Related Folder', type: 'folder', value: 115, ...local },
        { name: 'source', label: 'Source Document', type: 'document', value: 10388, ...local },
        { name: 'reviewer', label: 'Reviewer', type: 'user', value: { id: tom.id, name: tom.name }, ...local },
        { name: 'confidential', label: 'Confidential', type: 'boolean', value: true, source: 'inherited', inheritedFrom: { id: 110, name: LABEL }, options: null, classes: null },
      ],
    }
    const { api } = await openWorkspace({
      'GET /v1/admin/folders/112/properties': values,
      'PUT /v1/admin/folders/112/properties': values,
    })
    await choose('Drafts')
    const form = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    await waitFor(() => expect((within(form).getByRole('combobox', { name: 'Confidential' }) as HTMLSelectElement).value).toBe(''))
    await userEvent.selectOptions(within(form).getByRole('combobox', { name: 'Confidential' }), 'false')
    await userEvent.click(within(form).getByRole('button', { name: 'Save Values' }))
    await waitFor(() => expect(api.callsTo('PUT /v1/admin/folders/112/properties')).toHaveLength(1))
    expect(api.callsTo('PUT /v1/admin/folders/112/properties')[0]!.body).toEqual({
      values: { docclass: 'Evidence', filed: '2026-03-04T23:00:00Z', related: 115, source: 10388, reviewer: { id: tom.id, name: tom.name }, confidential: false },
    })
  })

  it('sends a folder or a document typed in as its id, saying first when it isn’t a whole number', async () => {
    const local = { value: null, source: null, inheritedFrom: null, options: null, classes: null }
    const values: A['FolderProperties'] = {
      folderId: 112,
      properties: [
        { name: 'related', label: 'Related Folder', type: 'folder', ...local },
        { name: 'source', label: 'Source Document', type: 'document', ...local },
      ],
    }
    const { api } = await openWorkspace({
      'GET /v1/admin/folders/112/properties': values,
      'PUT /v1/admin/folders/112/properties': values,
    })
    await choose('Drafts')
    const form = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    const related = await within(form).findByRole('textbox', { name: 'Related Folder' })
    await userEvent.type(related, '11.5')
    expect(within(form).getByText("That isn't the right kind of value.")).toBeTruthy()
    expect(within(form).getByRole('button', { name: 'Save Values' }).hasAttribute('disabled')).toBe(true)
    await userEvent.clear(related)
    await userEvent.type(related, '115')
    await userEvent.type(within(form).getByRole('textbox', { name: 'Source Document' }), '10388')
    await userEvent.click(within(form).getByRole('button', { name: 'Save Values' }))
    await waitFor(() => expect(api.callsTo('PUT /v1/admin/folders/112/properties')).toHaveLength(1))
    expect(api.callsTo('PUT /v1/admin/folders/112/properties')[0]!.body).toEqual({ values: { related: 115, source: 10388 } })
  })

  /** A Class, and two properties of chosen Classes: Invoice No of Correspondence's, Exhibit of Evidence's */
  function classed(docclass: Partial<A['FolderProperty']>, invoiceno: Partial<A['FolderProperty']> = {}): A['FolderProperties'] {
    const none = { value: null, source: null, inheritedFrom: null, options: null }
    return {
      folderId: 112,
      properties: [
        { name: 'docclass', label: 'Class', type: 'string', ...none, options: classOptions, classes: null, ...docclass },
        { name: 'invoiceno', label: 'Invoice No', type: 'string', ...none, classes: ['Correspondence'], ...invoiceno },
        { name: 'exhibit', label: 'Exhibit', type: 'string', ...none, classes: ['Evidence'] },
      ],
    }
  }

  async function openClassed(values: A['FolderProperties']) {
    const rendered = await openWorkspace({
      'GET /v1/admin/folders/112/properties': values,
      'PUT /v1/admin/folders/112/properties': values,
    })
    await choose('Drafts')
    const form = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    await within(form).findByRole('combobox', { name: 'Class' })
    return { ...rendered, form }
  }

  const sentTo112 = (api: FakeApi) => api.callsTo('PUT /v1/admin/folders/112/properties').map((call) => call.body)

  it("shows only the properties of the folder's Class", async () => {
    const { form } = await openClassed(classed({ value: 'Correspondence', source: 'inherited', inheritedFrom: { id: 110, name: LABEL } }))
    expect(within(form).getByRole('textbox', { name: 'Invoice No' })).toBeTruthy()
    expect(within(form).queryByRole('textbox', { name: 'Exhibit' })).toBeNull()
    await userEvent.selectOptions(within(form).getByRole('combobox', { name: 'Class' }), 'Evidence')
    expect(within(form).getByRole('textbox', { name: 'Exhibit' })).toBeTruthy()
    expect(within(form).queryByRole('textbox', { name: 'Invoice No' })).toBeNull()
  })

  it('leaves the others out of the save', async () => {
    const { api, form } = await openClassed(classed({ value: 'Correspondence', source: 'local' }, { value: 'A-1', source: 'local' }))
    await userEvent.selectOptions(within(form).getByRole('combobox', { name: 'Class' }), 'Evidence')
    await userEvent.type(within(form).getByRole('textbox', { name: 'Exhibit' }), 'JS1')
    await userEvent.click(within(form).getByRole('button', { name: 'Save Values' }))
    await waitFor(() => expect(sentTo112(api)).toEqual([{ values: { docclass: 'Evidence', exhibit: 'JS1' } }]))
  })

  it('drops what was typed into a field that leaves on a Class change', async () => {
    const { api, form } = await openClassed(classed({ value: 'Correspondence', source: 'local' }, { value: 'A-1', source: 'local' }))
    const choose112 = (value: string) => userEvent.selectOptions(within(form).getByRole('combobox', { name: 'Class' }), value)
    const saveValues = within(form).getByRole('button', { name: 'Save Values' })
    await userEvent.type(within(form).getByRole('textbox', { name: 'Invoice No' }), '23')
    await choose112('Evidence')
    await userEvent.type(within(form).getByRole('textbox', { name: 'Exhibit' }), 'JS1')
    await choose112('Correspondence')
    // Back as the form opened, so there is nothing to save
    expect((within(form).getByRole('textbox', { name: 'Invoice No' }) as HTMLInputElement).value).toBe('A-1')
    expect(saveValues.hasAttribute('disabled')).toBe(true)
    await choose112('Evidence')
    expect((within(form).getByRole('textbox', { name: 'Exhibit' }) as HTMLInputElement).value).toBe('')
    await userEvent.click(saveValues)
    await waitFor(() => expect(sentTo112(api)).toEqual([{ values: { docclass: 'Evidence', exhibit: null } }]))
  })

  it('takes a value that comes to apply while a change is unsaved from the latest read, and sends it back', async () => {
    const inherited = { value: 'Evidence', source: 'inherited' as const, inheritedFrom: { id: 110, name: LABEL } }
    const { api, form, queryClient } = await openClassed(classed(inherited))
    await userEvent.type(within(form).getByRole('textbox', { name: 'Exhibit' }), 'JS1')
    expect(within(form).queryByRole('textbox', { name: 'Invoice No' })).toBeNull()
    // Someone ticks Evidence for Invoice No, and the folder, which kept a value, is read again
    act(() => queryClient.setQueryData(workspaceKeys.properties(112), classed(inherited, { value: 'INV-0042', source: 'local', classes: ['Evidence'] })))
    expect(((await within(form).findByRole('textbox', { name: 'Invoice No' })) as HTMLInputElement).value).toBe('INV-0042')
    expect((within(form).getByRole('textbox', { name: 'Exhibit' }) as HTMLInputElement).value).toBe('JS1')
    await userEvent.click(within(form).getByRole('button', { name: 'Save Values' }))
    await waitFor(() => expect(sentTo112(api)).toEqual([{ values: { docclass: null, invoiceno: 'INV-0042', exhibit: 'JS1' } }]))
  })

  it("says beside the field that the inherited Class hasn't the property", async () => {
    const values = classed({ value: 'Correspondence', source: 'local' }, { value: 'A-1', source: 'local' })
    const { ApiError } = await import('@healdan/api')
    await openWorkspace({
      'GET /v1/admin/folders/112/properties': values,
      'PUT /v1/admin/folders/112/properties': new ApiError(422, 'validation', 'No.', { code: 'validation', fields: [{ field: 'invoiceno', code: 'not-for-class', detail: 'x' }] }),
    })
    await choose('Drafts')
    const form = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    await userEvent.type(await within(form).findByRole('textbox', { name: 'Invoice No' }), '23')
    await userEvent.selectOptions(within(form).getByRole('combobox', { name: 'Class' }), '')
    await userEvent.click(within(form).getByRole('button', { name: 'Save Values' }))
    expect(await within(form).findByText("This property doesn't apply to the Class.")).toBeTruthy()
  })

  it("keeps sending the stored Class's values when the folder stops setting a Class, what it will inherit being unknown", async () => {
    const { api, form } = await openClassed(classed({ value: 'Correspondence', source: 'local' }, { value: 'A-1', source: 'local' }))
    await userEvent.selectOptions(within(form).getByRole('combobox', { name: 'Class' }), '')
    expect(within(form).getByRole('textbox', { name: 'Invoice No' })).toBeTruthy()
    await userEvent.click(within(form).getByRole('button', { name: 'Save Values' }))
    await waitFor(() => expect(sentTo112(api)).toEqual([{ values: { docclass: null, invoiceno: 'A-1' } }]))
  })

  it('says a value comes from a folder above', async () => {
    await openWorkspace()
    await choose("Counsel's Advice")
    const values = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    await waitFor(() => expect(within(values).getByText('From Privileged: Evidence')).toBeTruthy())
    expect(within(values).getByText('From Privileged: Yes')).toBeTruthy()
  })
})

describe("A search folder's rule", () => {
  it('shows the rule for editing, in place of values, and saves it whole, saying first what is wrong', async () => {
    const { api, view } = await openWorkspace({
      'PATCH /v1/admin/search-folders/119': ({ body }: { body?: unknown }) => ({ id: 119, name: 'My Recent Docs Here', ...(body as object) }),
    })
    await choose('My Recent Docs Here')
    const rule = await within(panel()).findByRole('region', { name: 'Rule' })
    expect(within(panel()).queryByRole('region', { name: 'Values It Sets' })).toBeNull()
    const days = within(rule).getByRole('textbox', { name: /Changed Within/ }) as HTMLInputElement
    await waitFor(() => expect(days.value).toBe('14'))
    expect((within(rule).getByRole('checkbox', { name: 'Only Changes by Whoever Opens It' }) as HTMLInputElement).checked).toBe(true)
    expect((within(rule).getByRole('combobox', { name: 'Kind' }) as HTMLSelectElement).value).toBe('all')
    // A Subclass only once there's a Class
    expect(within(rule).queryByRole('combobox', { name: 'Subclass' })).toBeNull()
    await expectNoAxeViolations(view.container)
    await userEvent.clear(days)
    await userEvent.type(days, '0')
    expect(within(rule).getByText('The days have to be a whole number, 1 or more.')).toBeTruthy()
    expect(within(rule).getByRole('button', { name: 'Save Rule' }).hasAttribute('disabled')).toBe(true)
    await userEvent.clear(days)
    await userEvent.type(days, '7')
    await userEvent.selectOptions(within(rule).getByRole('combobox', { name: 'Class' }), 'Evidence')
    await userEvent.selectOptions(within(rule).getByRole('combobox', { name: 'Subclass' }), 'Witness Statements')
    await userEvent.click(within(rule).getByRole('button', { name: 'Save Rule' }))
    await waitFor(() =>
      expect(api.callsTo('PATCH /v1/admin/search-folders/119').map((call) => call.body)).toEqual([
        { rule: { days: 7, onlyMine: true, kind: 'all', docClass: 'Evidence', docSubclass: 'Witness Statements', conditions: [] } },
      ]),
    )
  })

  describe('with conditions on properties', () => {
    const PATCH = 'PATCH /v1/admin/search-folders/119'
    const status: A['SearchFolderCondition'] = { property: 'p.status', label: 'Status', type: 'string', list: true, values: ['Late', 'Open'], none: true }
    const reference: A['SearchFolderCondition'] = { property: 'p.reference', label: 'Reference', type: 'string', list: false, text: 'north' }
    const exhibit: A['SearchFolderCondition'] = { property: 'p.exhibit', label: 'Exhibit No', type: 'string', list: false, text: 'JS' }
    const court: A['SearchFolderCondition'] = { property: 'p.court', label: 'Court', type: 'string', list: false, none: true }
    const everyKind: A['SearchFolderCondition'][] = [
      status,
      reference,
      { property: 'p.amountdue', label: 'Amount Due', type: 'decimal', list: false, min: '-0.5', max: '1250.5' },
      { property: 'p.due', label: 'Due', type: 'date', list: false, from: '2026-01-01', to: '2026-01-31' },
      { property: 'p.paid', label: 'Paid', type: 'boolean', list: false, values: ['no'] },
      { property: 'p.approver', label: 'Approver', type: 'user', list: false, values: ['alee', 'gone'], people: [{ username: 'alee', displayName: 'Ann Lee' }, { username: 'gone', displayName: 'gone' }] },
    ]
    const ruleWith = (over: Partial<A['SearchFolderRule']>): A['SearchFolderRule'] => ({ days: null, onlyMine: false, kind: 'all', docClass: null, docSubclass: null, conditions: [], ...over })

    async function openRule(stored: A['SearchFolderRule'], routes: Routes = {}, classLabel = 'Evidence') {
      const answer: A['SearchFolder'] = { id: 119, name: 'My Recent Docs Here', rule: stored }
      const rendered = await openWorkspace({ ...ruleRoutes(), 'GET /v1/admin/search-folders/119': answer, [PATCH]: answer, ...routes })
      await choose('My Recent Docs Here')
      const rule = await within(panel()).findByRole('region', { name: 'Rule' })
      await within(rule).findByRole('option', { name: classLabel })
      const save = within(rule).getByRole('button', { name: 'Save Rule' })
      const sent = () => rendered.api.callsTo(PATCH).map((call) => (call.body as A['SearchFolderChange']).rule)
      const condition = (label: string) => within(rule).getByRole('group', { name: `${label} Condition` })
      return { ...rendered, rule, save, sent, condition }
    }

    it('draws what the server gave, people by name, and sends each form as the route takes it', async () => {
      const { rule, save, sent, condition, view } = await openRule(ruleWith({ conditions: everyKind }))
      expect((within(rule).getByRole('radio', { name: 'At Any Time' }) as HTMLInputElement).checked).toBe(true)
      const ticks = within(condition('Status')).getAllByRole('checkbox') as HTMLInputElement[]
      expect(ticks.map((box) => [box.closest('label')!.textContent, box.checked])).toEqual([['Late', true], ['Open', true], ['Paid', false], ['None', true]])
      expect((within(condition('Reference')).getByRole('textbox') as HTMLInputElement).value).toBe('north')
      expect((within(condition('Amount Due')).getByRole('textbox', { name: 'At Most' }) as HTMLInputElement).value).toBe('1250.5')
      expect(within(condition('Due')).getByRole('group', { name: 'From' }).textContent).toContain('2026')
      expect((within(condition('Paid')).getByRole('checkbox', { name: 'No' }) as HTMLInputElement).checked).toBe(true)
      // One removed since is still there, by username, and can be taken off
      expect(within(within(condition('Approver')).getByRole('list')).getAllByRole('listitem').map((one) => one.textContent)).toEqual(['Ann Lee', 'gone'])
      await expectNoAxeViolations(view.container)
      expect(isDisabled(save)).toBe(true)

      await userEvent.click(within(condition('Approver')).getByRole('button', { name: 'Remove gone' }))
      await userEvent.click(save)
      await waitFor(() =>
        expect(sent()).toEqual([
          {
            days: null,
            onlyMine: false,
            kind: 'all',
            docClass: null,
            docSubclass: null,
            conditions: [
              { property: 'p.status', values: ['Late', 'Open'], none: true },
              { property: 'p.reference', text: 'north' },
              { property: 'p.amountdue', min: '-0.5', max: '1250.5' },
              { property: 'p.due', from: '2026-01-01', to: '2026-01-31' },
              { property: 'p.paid', values: ['no'] },
              { property: 'p.approver', values: ['alee'] },
            ],
          },
        ]),
      )
    })

    it('draws the days as saved, not one left unfinished under Has No Value', async () => {
      const due: A['SearchFolderCondition'] = { property: 'p.due', label: 'Due', type: 'date', list: false, to: '2026-03-31' }
      const saved = { id: 119, name: 'My Recent Docs Here', rule: ruleWith({ conditions: [{ property: 'p.due', label: 'Due', type: 'date', list: false, none: true }] }) }
      const { save, condition } = await openRule(ruleWith({ conditions: [due] }), { [PATCH]: saved })
      const from = () => within(within(condition('Due')).getByRole('group', { name: /^From/ }))
      await userEvent.click(from().getByRole('spinbutton', { name: /month/i }))
      await userEvent.keyboard('030126')
      expect(isDisabled(save)).toBe(true)
      await userEvent.click(within(condition('Due')).getByRole('checkbox', { name: 'Has No Value' }))
      await userEvent.click(save)
      await waitFor(() => expect(from().getByRole('spinbutton', { name: /month/i }).textContent).toMatch(/mm/i))
    })

    it('takes a window or none, Only Changes by Whoever Opens It needing one', async () => {
      const { rule, save, sent } = await openRule(ruleWith({ days: 14, onlyMine: true }))
      const mine = () => within(rule).getByRole('checkbox', { name: 'Only Changes by Whoever Opens It' }) as HTMLInputElement
      expect(within(rule).getByText(/changed within the window/)).toBeTruthy()
      expect(mine().checked).toBe(true)
      await userEvent.click(within(rule).getByRole('radio', { name: 'At Any Time' }))
      expect(within(rule).queryByRole('textbox', { name: /Changed Within/ })).toBeNull()
      expect(within(rule).getByText(/whenever they changed/)).toBeTruthy()
      expect(mine().checked).toBe(false)
      expect(mine().getAttribute('aria-disabled')).toBe('true')
      await userEvent.click(mine())
      expect(mine().checked).toBe(false)
      // Put back as it was, there's nothing to save
      await userEvent.click(within(rule).getByRole('radio', { name: 'Within a Number of Days' }))
      expect(isDisabled(save)).toBe(true)
      await userEvent.click(within(rule).getByRole('radio', { name: 'At Any Time' }))
      await userEvent.click(save)
      await waitFor(() => expect(sent()).toEqual([{ days: null, onlyMine: false, kind: 'all', docClass: null, docSubclass: null, conditions: [] }]))
    })

    it('needs the days once a rule with no window is given one', async () => {
      const { rule, save, sent } = await openRule(ruleWith({}))
      await userEvent.click(within(rule).getByRole('radio', { name: 'Within a Number of Days' }))
      expect(isDisabled(save)).toBe(true)
      await userEvent.type(within(rule).getByRole('textbox', { name: /Changed Within/ }), '7')
      await userEvent.click(save)
      await waitFor(() => expect(sent()).toEqual([{ days: 7, onlyMine: false, kind: 'all', docClass: null, docSubclass: null, conditions: [] }]))
    })

    it("asks before a new Class drops the conditions on what it doesn't have: Cancel keeps the Class, Change Class drops them", async () => {
      const { rule, save, sent } = await openRule(ruleWith({ docClass: 'Evidence', conditions: [exhibit, court, reference] }))
      const docClass = () => within(rule).getByRole('combobox', { name: 'Class' }) as HTMLSelectElement
      await userEvent.selectOptions(docClass(), 'Pleadings')
      let question = await screen.findByRole('alertdialog', { name: 'Change the Class?' })
      expect(within(question).getByText("Changing the Class removes the conditions on Exhibit No, which Pleadings doesn't have.")).toBeTruthy()
      await userEvent.click(within(question).getByRole('button', { name: 'Cancel' }))
      await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
      expect(docClass().value).toBe('Evidence')
      expect(within(rule).getAllByRole('group', { name: / Condition$/ })).toHaveLength(3)
      expect(isDisabled(save)).toBe(true)

      await userEvent.selectOptions(docClass(), 'Correspondence')
      question = await screen.findByRole('alertdialog', { name: 'Change the Class?' })
      expect(within(question).getByText("Changing the Class removes the conditions on Exhibit No and Court, which Correspondence doesn't have.")).toBeTruthy()
      await userEvent.click(within(question).getByRole('button', { name: 'Change Class' }))
      await waitFor(() => expect(docClass().value).toBe('Correspondence'))
      await userEvent.click(save)
      await waitFor(() => expect(sent()).toEqual([{ days: null, onlyMine: false, kind: 'all', docClass: 'Correspondence', docSubclass: null, conditions: [{ property: 'p.reference', text: 'north' }] }]))
    })

    const author: A['SearchFolderCondition'] = { property: 'p.author', label: 'Author', type: 'user', list: false, none: true }
    const subject: A['SearchFolderCondition'] = { property: 'p.emailsubject', label: 'Subject', type: 'string', list: false, text: 'Intake' }
    const sentDate: A['SearchFolderCondition'] = { property: 'p.emailsent', label: 'Sent', type: 'date', list: false, from: '2026-03-01' }

    it("asks before Documents, Not Emails drops an email's conditions: Cancel keeps the Kind, Change Kind drops them", async () => {
      const { rule, save, sent, condition } = await openRule(ruleWith({ conditions: [author, subject, sentDate] }))
      const kind = () => within(rule).getByRole('combobox', { name: 'Kind' }) as HTMLSelectElement
      await userEvent.selectOptions(kind(), 'emails')
      expect(screen.queryByRole('alertdialog')).toBeNull()
      expect(kind().value).toBe('emails')

      await userEvent.selectOptions(kind(), 'documents')
      let question = await screen.findByRole('alertdialog', { name: 'Change the Kind?' })
      expect(within(question).getByText('Changing the Kind removes the conditions on Subject and Sent, which only emails have.')).toBeTruthy()
      await userEvent.click(within(question).getByRole('button', { name: 'Cancel' }))
      await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
      expect(kind().value).toBe('emails')
      expect(condition('Subject')).toBeTruthy()

      await userEvent.selectOptions(kind(), 'documents')
      question = await screen.findByRole('alertdialog', { name: 'Change the Kind?' })
      await userEvent.click(within(question).getByRole('button', { name: 'Change Kind' }))
      await waitFor(() => expect(kind().value).toBe('documents'))
      await userEvent.click(save)
      await waitFor(() => expect(sent()).toEqual([{ days: null, onlyMine: false, kind: 'documents', docClass: null, docSubclass: null, conditions: [{ property: 'p.author', none: true }] }]))
    })

    it("names only the emails' conditions in the Kind's question, and keeps one the Class lacks for its own sentence", async () => {
      const { rule, condition } = await openRule(ruleWith({ docClass: 'Pleadings', conditions: [exhibit, subject] }))
      await userEvent.selectOptions(within(rule).getByRole('combobox', { name: 'Kind' }), 'documents')
      const question = await screen.findByRole('alertdialog', { name: 'Change the Kind?' })
      expect(within(question).getByText('Changing the Kind removes the conditions on Subject, which only emails have.')).toBeTruthy()
      await userEvent.click(within(question).getByRole('button', { name: 'Change Kind' }))
      await waitFor(() => expect(within(rule).queryByRole('group', { name: 'Subject Condition' })).toBeNull())
      expect(within(condition('Exhibit No')).getByText(/^Exhibit No isn't a property of Pleadings\./)).toBeTruthy()
    })

    it('keeps the built-in conditions with any Class, and asks nothing', async () => {
      const { rule, save, sent } = await openRule(ruleWith({ docClass: 'Evidence', conditions: [author, subject] }))
      const docClass = within(rule).getByRole('combobox', { name: 'Class' }) as HTMLSelectElement
      for (const next of ['Pleadings', '']) {
        await userEvent.selectOptions(docClass, next)
        expect(screen.queryByRole('alertdialog')).toBeNull()
        expect(docClass.value).toBe(next)
      }
      await userEvent.click(save)
      await waitFor(() => expect(sent()[0]?.conditions).toEqual([{ property: 'p.author', none: true }, { property: 'p.emailsubject', text: 'Intake' }]))
    })

    it('asks nothing about a condition no rule can name when the Class changes, and holds Save back', async () => {
      // Subject is hidden in the profile since the rule was saved
      const { rule, save, condition } = await openRule(ruleWith({ conditions: [subject] }), { 'GET /v1/admin/search-folders/properties': { properties: ruleColumns } })
      await within(condition('Subject')).findByText("Subject can't be used in a rule any more. Remove the condition.")
      const docClass = within(rule).getByRole('combobox', { name: 'Class' }) as HTMLSelectElement
      await userEvent.selectOptions(docClass, 'Pleadings')
      expect(screen.queryByRole('alertdialog')).toBeNull()
      expect(docClass.value).toBe('Pleadings')
      expect(condition('Subject')).toBeTruthy()
      expect(isDisabled(save)).toBe(true)
    })

    it('drops what the server said of a condition once the Kind changes', async () => {
      const { ApiError } = await import('@healdan/api')
      const fields = [{ field: 'rule.conditions[0].text', code: 'invalid', detail: 'No.' }]
      const { rule, save, condition } = await openRule(ruleWith({ conditions: [reference] }), { [PATCH]: new ApiError(422, 'validation', 'No.', { code: 'validation', fields }) })
      await userEvent.type(within(condition('Reference')).getByRole('textbox'), 'gate')
      await userEvent.click(save)
      expect(await within(condition('Reference')).findByRole('alert')).toBeTruthy()
      await userEvent.selectOptions(within(rule).getByRole('combobox', { name: 'Kind' }), 'emails')
      expect(within(rule).queryByRole('alert')).toBeNull()
    })

    it('calls a Class by its label beside the conditions and in the question', async () => {
      const labelled = classOptions.map((one) => ({ ...one, label: `${one.label} Papers` }))
      const routes: Routes = { 'GET /v1/admin/folders/110/properties': folderProperties(110, { docclass: { options: labelled } }) }
      const { rule } = await openRule(ruleWith({ docClass: 'Evidence', conditions: [exhibit] }), routes, 'Evidence Papers')
      expect(within(rule).getByText(/ and of Evidence Papers\./)).toBeTruthy()
      await userEvent.selectOptions(within(rule).getByRole('combobox', { name: 'Class' }), 'Pleadings Papers')
      const question = await screen.findByRole('alertdialog', { name: 'Change the Class?' })
      expect(within(question).getByText("Changing the Class removes the conditions on Exhibit No, which Pleadings Papers doesn't have.")).toBeTruthy()
    })

    it('asks too when the Class is taken away, and not when every condition stays', async () => {
      const { rule } = await openRule(ruleWith({ docClass: 'Evidence', conditions: [court] }))
      const docClass = within(rule).getByRole('combobox', { name: 'Class' }) as HTMLSelectElement
      await userEvent.selectOptions(docClass, 'Pleadings')
      expect(screen.queryByRole('alertdialog')).toBeNull()
      expect(docClass.value).toBe('Pleadings')
      await userEvent.selectOptions(docClass, '')
      const question = await screen.findByRole('alertdialog', { name: 'Change the Class?' })
      expect(within(question).getByText("Taking the Class away removes the conditions on Court, as a rule with no Class has only the properties of every Class.")).toBeTruthy()
    })

    it("shows the server's refusal of each condition beside it, what was typed kept, until that condition changes", async () => {
      const { ApiError } = await import('@healdan/api')
      const fields = [
        { field: 'rule.conditions[0].values', code: 'not-an-option', detail: "Late isn't in Status's list any more. Choose another." },
        { field: 'rule.conditions[1]', code: 'required', detail: 'Say what Reference has to be, or remove the condition.' },
      ]
      const { rule, save, condition } = await openRule(ruleWith({ conditions: [status, reference] }), { [PATCH]: new ApiError(422, 'validation', 'No.', { code: 'validation', fields }) })
      await userEvent.type(within(condition('Reference')).getByRole('textbox'), 'gate')
      await userEvent.click(save)
      expect((await within(condition('Status')).findByRole('alert')).textContent).toBe(fields[0]!.detail)
      expect(within(condition('Reference')).getByRole('alert').textContent).toBe(fields[1]!.detail)
      // Each has its place, so nothing is said again above Save
      expect(within(rule).getAllByRole('alert')).toHaveLength(2)
      expect((within(condition('Reference')).getByRole('textbox') as HTMLInputElement).value).toBe('northgate')
      await userEvent.click(within(condition('Status')).getByRole('checkbox', { name: 'Late' }))
      expect(within(condition('Status')).queryByRole('alert')).toBeNull()
      expect(within(condition('Reference')).getByRole('alert')).toBeTruthy()
      // A condition is judged by the rule's Class, so another one takes what was said with it
      await userEvent.selectOptions(within(rule).getByRole('combobox', { name: 'Class' }), 'Evidence')
      expect(within(rule).queryByRole('alert')).toBeNull()
    })

    it('keeps a changed Class and what was typed when the server refuses a condition that stayed, and saves once it is mended', async () => {
      const { ApiError } = await import('@healdan/api')
      const detail = "Late isn't in Status's list any more. Choose another."
      const refused = new ApiError(422, 'validation', 'No.', { code: 'validation', fields: [{ field: 'rule.conditions[1].values', code: 'not-an-option', detail }] })
      const saved = ruleWith({ docClass: 'Correspondence', conditions: [{ ...reference, text: 'northgate' }, { ...status, values: ['Open'] }] })
      let saves = 0
      const { rule, save, sent, condition } = await openRule(ruleWith({ docClass: 'Evidence', conditions: [exhibit, reference, status] }), {
        [PATCH]: () => (++saves === 1 ? refused : { id: 119, name: 'My Recent Docs Here', rule: saved }),
      })
      const docClass = () => (within(rule).getByRole('combobox', { name: 'Class' }) as HTMLSelectElement).value
      await userEvent.type(within(condition('Reference')).getByRole('textbox'), 'gate')
      await userEvent.selectOptions(within(rule).getByRole('combobox', { name: 'Class' }), 'Correspondence')
      const question = await screen.findByRole('alertdialog', { name: 'Change the Class?' })
      await userEvent.click(within(question).getByRole('button', { name: 'Change Class' }))
      await waitFor(() => expect(within(rule).queryByRole('group', { name: 'Exhibit No Condition' })).toBeNull())
      await userEvent.click(save)

      // The second of the conditions as they were sent, the dropped one no longer among them
      expect((await within(condition('Status')).findByRole('alert')).textContent).toBe(detail)
      expect(within(rule).getAllByRole('alert')).toHaveLength(1)
      expect(docClass()).toBe('Correspondence')
      expect(within(rule).queryByRole('group', { name: 'Exhibit No Condition' })).toBeNull()
      expect((within(condition('Reference')).getByRole('textbox') as HTMLInputElement).value).toBe('northgate')
      expect((within(condition('Status')).getByRole('checkbox', { name: 'Late' }) as HTMLInputElement).checked).toBe(true)

      await userEvent.click(within(condition('Status')).getByRole('checkbox', { name: 'Late' }))
      expect(within(rule).queryByRole('alert')).toBeNull()
      await userEvent.click(save)
      await waitFor(() => expect(sent()).toHaveLength(2))
      const text = { property: 'p.reference', text: 'northgate' }
      expect(sent().map((one) => [one.docClass, one.conditions])).toEqual([
        ['Correspondence', [text, { property: 'p.status', values: ['Late', 'Open'], none: true }]],
        ['Correspondence', [text, { property: 'p.status', values: ['Open'], none: true }]],
      ])
      await waitFor(() => expect(isDisabled(save)).toBe(true))
    })

    it('says a refusal that names no condition above Save, as before', async () => {
      const { rule, save, condition } = await openRule(ruleWith({ conditions: [reference] }), { [PATCH]: problem(409, 'refused', 'The rule was refused, for a reason.') })
      await userEvent.type(within(condition('Reference')).getByRole('textbox'), 'gate')
      await userEvent.click(save)
      expect((await within(rule).findByRole('alert')).textContent).toBe('The rule was refused, for a reason.')
      expect(within(condition('Reference')).queryByRole('alert')).toBeNull()
      expect((within(condition('Reference')).getByRole('textbox') as HTMLInputElement).value).toBe('northgate')
    })

    it("keeps the rest of the form when the properties can't be read, with Try Again", async () => {
      let down = true
      const { rule, save, sent } = await openRule(ruleWith({ conditions: [reference] }), { 'GET /v1/admin/search-folders/properties': () => (down ? problem(500, 'server-error') : { properties: ruleColumns }) })
      const again = await within(rule).findByRole('button', { name: 'Try Again' })
      expect(within(rule).queryByRole('combobox', { name: 'Add a Condition' })).toBeNull()
      await userEvent.selectOptions(within(rule).getByRole('combobox', { name: 'Kind' }), 'emails')
      await userEvent.click(save)
      await waitFor(() => expect(sent()[0]!.conditions).toEqual([{ property: 'p.reference', text: 'north' }]))
      down = false
      await userEvent.click(again)
      expect(await within(rule).findByRole('combobox', { name: 'Add a Condition' })).toBeTruthy()
    })
  })

  it('gives a new search folder conditions, the server naming one beside it', async () => {
    const { ApiError } = await import('@healdan/api')
    const POST = 'POST /v1/admin/folders/115/search-folders'
    const refused = new ApiError(422, 'validation', 'No.', { code: 'validation', fields: [{ field: 'rule.conditions[0].values', code: 'not-an-option', detail: "Open isn't in Status's list any more. Choose another." }] })
    const { api } = await openWorkspace({ ...ruleRoutes(), [POST]: refused })
    await choose('Privileged')
    await userEvent.click(within(main()).getByRole('button', { name: 'New Search Folder' }))
    const dialog = await screen.findByRole('dialog', { name: 'New Search Folder in Privileged' })
    await userEvent.type(within(dialog).getByRole('textbox', { name: /Name/ }), 'Open Items')
    await userEvent.click(within(dialog).getByRole('radio', { name: 'At Any Time' }))
    await userEvent.selectOptions(await within(dialog).findByRole('combobox', { name: 'Add a Condition' }), 'Status')
    const create = within(dialog).getByRole('button', { name: 'Create' })
    expect(isDisabled(create)).toBe(true)
    const row = within(dialog).getByRole('group', { name: 'Status Condition' })
    await userEvent.click(within(row).getByRole('checkbox', { name: 'Open' }))
    await expectNoAxeViolations(dialog)
    await userEvent.click(create)
    await waitFor(() =>
      expect(api.callsTo(POST).map((call) => call.body)).toEqual([
        { name: 'Open Items', rule: { days: null, onlyMine: false, kind: 'all', docClass: null, docSubclass: null, conditions: [{ property: 'p.status', values: ['Open'] }] } },
      ]),
    )
    expect((await within(row).findByRole('alert')).textContent).toBe("Open isn't in Status's list any more. Choose another.")
    expect(within(dialog).getAllByRole('alert')).toHaveLength(1)
    expect((within(row).getByRole('checkbox', { name: 'Open' }) as HTMLInputElement).checked).toBe(true)
  })

  it("keeps the focus among a condition's people in the dialog, which holds it", async () => {
    await openWorkspace({ ...ruleRoutes(), 'GET /v1/admin/users': ({ query }: { query?: Record<string, unknown> }) => userList(query) })
    await choose('Privileged')
    await userEvent.click(within(main()).getByRole('button', { name: 'New Search Folder' }))
    const dialog = await screen.findByRole('dialog', { name: 'New Search Folder in Privileged' })
    await userEvent.selectOptions(await within(dialog).findByRole('combobox', { name: 'Add a Condition' }), 'Approver')
    const approver = within(within(dialog).getByRole('group', { name: 'Approver Condition' }))
    const box = () => approver.getByRole('combobox', { name: 'Add a Person' })
    // What holds the focus in a dialog may act a frame later
    const settle = () => act(() => new Promise((resolve) => setTimeout(resolve, 100)))
    await settle()
    expect(document.activeElement).toBe(box())
    await userEvent.keyboard('hel')
    await userEvent.click(await screen.findByRole('option', { name: /Helen Ashcombe/ }))
    await settle()
    expect(document.activeElement).toBe(box())
    await userEvent.click(approver.getByRole('button', { name: 'Remove Helen Ashcombe' }))
    await settle()
    expect(document.activeElement).toBe(box())
  })

  it('makes a search folder in the folder chosen, its name checked as a folder’s is', async () => {
    const { api } = await openWorkspace({ 'POST /v1/admin/folders/115/search-folders': { id: 130, name: 'Advice Emails', rule: { days: 30, onlyMine: false, kind: 'emails', docClass: null, docSubclass: null, conditions: [] } } })
    await choose('Privileged')
    await userEvent.click(within(main()).getByRole('button', { name: 'New Search Folder' }))
    const dialog = await screen.findByRole('dialog', { name: 'New Search Folder in Privileged' })
    await userEvent.type(within(dialog).getByRole('textbox', { name: /Name/ }), 'A/B')
    expect(within(dialog).getByText("A name can't have / or \\ in it.")).toBeTruthy()
    await userEvent.clear(within(dialog).getByRole('textbox', { name: /Name/ }))
    await userEvent.type(within(dialog).getByRole('textbox', { name: /Name/ }), 'Advice Emails')
    await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Kind' }), 'emails')
    await expectNoAxeViolations(dialog)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create' }))
    await waitFor(() =>
      expect(api.callsTo('POST /v1/admin/folders/115/search-folders').map((call) => call.body)).toEqual([
        { name: 'Advice Emails', rule: { days: 30, onlyMine: false, kind: 'emails', docClass: null, docSubclass: null, conditions: [] } },
      ]),
    )
  })
})

describe('The Workspace Editor by keyboard', () => {
  it('walks the tree, chooses a folder and saves its access, with no mouse', async () => {
    const { api } = await openWorkspace({ 'PUT /v1/admin/folders/113/access': charterAccess[113] })
    // Into the tree from the tab, as Tab goes
    within(main()).getByRole('tab', { name: 'Workspace' }).focus()
    await tabTo(row(new RegExp(`^${LABEL}`)))
    await userEvent.keyboard('{ArrowDown}{ArrowDown}{ArrowDown}')
    expect(document.activeElement).toBe(row(/^Evidence/))
    await userEvent.keyboard('{Enter}')
    await within(main()).findByRole('table', { name: 'Who Can Use Evidence' })
    // On into the panel, to Partners' menu, and Save
    const partners = within(access()).getByRole('combobox', { name: 'Access for Partners' })
    await tabTo(partners)
    await userEvent.selectOptions(partners, 'read-write')
    await tabTo(within(panel()).getByRole('button', { name: 'Save' }))
    await userEvent.keyboard('{Enter}')
    await waitFor(() => expect(putsTo(api, 113)).toHaveLength(1))
    expect((putsTo(api, 113)[0] as A['FolderAccessChange']).rows![1]).toEqual({ groupId: 20, permissions: permissionsOf('read-write') })
    // F2 on a row renames it, and Esc goes back to the tree
    row(/^Drafts/).focus()
    await userEvent.keyboard('{F2}')
    expect(await screen.findByRole('dialog', { name: 'Rename Drafts' })).toBeTruthy()
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it('opens a folder’s menu with Shift+F10, whose items act on it', async () => {
    await openWorkspace()
    row(/^Pleadings/).focus()
    await userEvent.keyboard('{Shift>}{F10}{/Shift}')
    const menu = await screen.findByRole('menu', { name: 'Actions for Pleadings' })
    expect(within(menu).getAllByRole('menuitem').map((item) => item.textContent)).toEqual(['New Folder', 'New Search Folder', 'Rename', 'Move To…', 'Delete', 'Reindex'])
    await userEvent.keyboard('{ArrowDown}{ArrowDown}{Enter}')
    expect(await screen.findByRole('dialog', { name: 'Rename Pleadings' })).toBeTruthy()
  })
})

/** A request that waits until the test answers it, or refuses it */
function held<T>() {
  let answer!: (value: T) => void
  let refuse!: (error: unknown) => void
  const promise = new Promise<T>((resolve, reject) => {
    answer = resolve
    refuse = reject
  })
  return { promise, answer, refuse }
}

const level = (name: string) => {
  const select = within(access()).getByRole('combobox', { name: `Access for ${name}` }) as HTMLSelectElement
  return select.options[select.selectedIndex]!.textContent
}

describe("The Workspace Editor keeps what's being edited", () => {
  it("keeps an unsaved change, and a refusal that came meanwhile, across a visit to the Overview, which never asked for the tree before the Workspace tab", async () => {
    const answer = held<A['FolderAccess']>()
    const { api } = await renderApp('/matters/11', { ...workspaceRoutes(), 'PUT /v1/admin/folders/110/access': () => answer.promise })
    await screen.findByRole('heading', { level: 1, name: '1001.1 Charter Dispute – MV Northern Star' })
    expect(api.callsTo('GET /v1/admin/workspaces/*/tree')).toEqual([])
    await userEvent.click(within(main()).getByRole('tab', { name: 'Workspace' }))
    await within(main()).findByRole('table', { name: `Who Can Use ${LABEL}` })
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    await userEvent.click(within(main()).getByRole('tab', { name: 'Overview' }))
    await userEvent.click(within(main()).getByRole('tab', { name: 'Workspace' }))
    expect(level('Everyone')).toBe('Read Only')
    expect(within(panel()).getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(false)

    // Saved, then off to the Overview before the server answers: its refusal is there on the way back
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(putsTo(api, 110)).toHaveLength(1))
    await userEvent.click(within(main()).getByRole('tab', { name: 'Overview' }))
    answer.refuse(problem(409, 'refused', 'guest can be given Read Only at most.'))
    await userEvent.click(within(main()).getByRole('tab', { name: 'Workspace' }))
    expect((await within(panel()).findByRole('alert')).textContent).toBe('guest can be given Read Only at most.')
    expect(level('Everyone')).toBe('Read Only')
  })

  it('asks before choosing another folder while who can use it is changed and unsaved, and Cancel keeps the change', async () => {
    const { api, view } = await openWorkspace()
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    fireEvent.click(row(/^Correspondence/))
    let dialog = await screen.findByRole('alertdialog', { name: `Leave the Changes to ${LABEL}?` })
    expect(within(dialog).getByText(`The changes to ${LABEL} aren't saved. Opening Correspondence discards them.`)).toBeTruthy()
    await expectNoAxeViolations(view.container)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
    expect(row(new RegExp(`^${LABEL}`)).getAttribute('aria-current')).toBe('page')
    expect(level('Everyone')).toBe('Read Only')

    fireEvent.click(row(/^Correspondence/))
    dialog = await screen.findByRole('alertdialog', { name: `Leave the Changes to ${LABEL}?` })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Discard Changes' }))
    expect(await within(main()).findByRole('table', { name: 'Who Can Use Correspondence' })).toBeTruthy()
    expect(row(/^Correspondence/).getAttribute('aria-current')).toBe('page')
    expect(putsTo(api, 110)).toEqual([])
  })

  it('asks too while the values it sets, or a search folder’s rule, are changed and unsaved', async () => {
    await openWorkspace()
    await choose('Correspondence')
    const values = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    await waitFor(() => expect((within(values).getByRole('combobox', { name: 'Subclass' }) as HTMLSelectElement).value).toBe('Letters'))
    await userEvent.selectOptions(within(values).getByRole('combobox', { name: 'Subclass' }), 'Emails')
    fireEvent.click(row(/^Drafts/))
    let dialog = await screen.findByRole('alertdialog', { name: 'Leave the Changes to Correspondence?' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Discard Changes' }))
    await within(main()).findByRole('table', { name: 'Who Can Use Drafts' })

    await choose('My Recent Docs Here')
    const rule = await within(panel()).findByRole('region', { name: 'Rule' })
    const days = within(rule).getByRole('textbox', { name: /Changed Within/ }) as HTMLInputElement
    await waitFor(() => expect(days.value).toBe('14'))
    await userEvent.type(days, '0')
    fireEvent.click(row(/^Drafts/))
    dialog = await screen.findByRole('alertdialog', { name: 'Leave the Changes to My Recent Docs Here?' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    expect((within(panel()).getByRole('textbox', { name: /Changed Within/ }) as HTMLInputElement).value).toBe('140')
  })

  it('holds the folder chosen while a save is on its way, and opens it once saved', async () => {
    const answer = held<A['FolderAccess']>()
    const { api } = await openWorkspace({ 'PUT /v1/admin/folders/110/access': () => answer.promise })
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(putsTo(api, 110)).toHaveLength(1))
    fireEvent.click(row(/^Correspondence/))
    // Said where a screen reader hears it, in the region that's there all along
    await waitFor(() => expect(within(panel()).getByRole('status').textContent).toBe('Opens Correspondence once the changes are saved.'))
    expect(screen.queryByRole('alertdialog')).toBeNull()
    expect(row(new RegExp(`^${LABEL}`)).getAttribute('aria-current')).toBe('page')
    answer.answer(charterAccess[110]!)
    expect(await within(main()).findByRole('table', { name: 'Who Can Use Correspondence' })).toBeTruthy()
    expect(await screen.findByText(`Saved who can use ${LABEL}`)).toBeTruthy()
  })

  it("stays with the refusal of a save on its way, and forgets the folder chosen meanwhile", async () => {
    const answer = held<A['FolderAccess']>()
    await openWorkspace({ 'PUT /v1/admin/folders/110/access': () => answer.promise })
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'full-access')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    fireEvent.click(row(/^Correspondence/))
    await waitFor(() => expect(within(panel()).getByRole('status').textContent).toBe('Opens Correspondence once the changes are saved.'))
    answer.refuse(problem(409, 'refused', 'guest can be given Read Only at most.'))
    expect((await within(panel()).findByRole('alert')).textContent).toBe('guest can be given Read Only at most.')
    // The panel tells the editor a render after it draws its refusal
    await waitFor(() => expect(within(panel()).getByRole('status').textContent).toBe(''))
    expect(row(new RegExp(`^${LABEL}`)).getAttribute('aria-current')).toBe('page')
    expect(level('Everyone')).toBe('Full Access')
  })

  it('keeps the folder chosen, change and all, when a folder is made, or another deleted from its row', async () => {
    const { api } = await openWorkspace({
      'POST /v1/admin/folders/110/children': folderNode(120, 'Exhibits'),
      'DELETE /v1/admin/folders/112': deletedFolder(),
      'GET /v1/folders/112/contents': { folders: 0, documents: 0 },
    })
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    await userEvent.click(within(main()).getByRole('button', { name: 'New Folder' }))
    const dialog = await screen.findByRole('dialog', { name: `New Folder in ${LABEL}` })
    await userEvent.type(within(dialog).getByRole('textbox', { name: /Name/ }), 'Exhibits')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create' }))
    await waitFor(() => expect(api.callsTo('POST /v1/admin/folders/110/children')).toHaveLength(1))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(within(panel()).getByRole('heading', { level: 2 }).textContent).toBe(LABEL)
    expect(level('Everyone')).toBe('Read Only')

    fireEvent.keyDown(row(/^Drafts/), { key: 'Delete' })
    const question = await screen.findByRole('alertdialog', { name: 'Move Drafts to the Trash?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Move to Trash' }))
    await waitFor(() => expect(api.callsTo('DELETE /v1/admin/folders/112')).toHaveLength(1))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Move Drafts to the Trash?' })).toBeNull())
    expect(within(panel()).getByRole('heading', { level: 2 }).textContent).toBe(LABEL)
    expect(level('Everyone')).toBe('Read Only')
  })
})

describe('The Workspace Editor holds what it saves', () => {
  it('holds who can use the folder while its save is on its way, so nothing changed meanwhile is lost under Saved', async () => {
    const answer = held<A['FolderAccess']>()
    const { api } = await openWorkspace({ 'PUT /v1/admin/folders/110/access': () => answer.promise })
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Show Every Permission' }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(putsTo(api, 110)).toHaveLength(1))
    expect(isDisabled(within(access()).getByRole('combobox', { name: 'Access for Everyone' }))).toBe(true)
    expect(isDisabled(within(access()).getByRole('button', { name: 'Remove Partners' }))).toBe(true)
    expect(isDisabled(within(within(panel()).getByRole('group', { name: 'Every Permission of Partners' })).getByRole('checkbox', { name: 'Write' }))).toBe(true)
    expect(isDisabled(within(panel()).getByRole('button', { name: 'Add Person or Group' }))).toBe(true)
    expect(isDisabled(within(panel()).getByRole('button', { name: 'Apply to Subfolders' }))).toBe(true)
    answer.answer({ ...charterAccess[110]!, rows: charterAccess[110]!.rows.map((one) => (one.groupId === 2 ? { ...one, level: 'read-only', permissions: permissionsOf('read-only') } : one)) })
    expect(await screen.findByText(`Saved who can use ${LABEL}`)).toBeTruthy()
    await waitFor(() => expect(isDisabled(within(access()).getByRole('combobox', { name: 'Access for Everyone' }))).toBe(false))
    expect(level('Everyone')).toBe('Read Only')
  })

  it('holds the values a folder sets while they are saved, keeping the focus on Save Values', async () => {
    const answer = held<A['FolderProperties']>()
    await openWorkspace({ 'PUT /v1/admin/folders/111/properties': () => answer.promise })
    await choose('Correspondence')
    const values = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    await waitFor(() => expect((within(values).getByRole('combobox', { name: 'Subclass' }) as HTMLSelectElement).value).toBe('Letters'))
    await userEvent.selectOptions(within(values).getByRole('combobox', { name: 'Subclass' }), 'Emails')
    await userEvent.click(within(values).getByRole('button', { name: 'Save Values' }))
    await waitFor(() => expect(isDisabled(within(values).getByRole('combobox', { name: 'Class' }))).toBe(true))
    expect(isDisabled(within(values).getByRole('combobox', { name: 'Subclass' }))).toBe(true)
    expect(document.activeElement).toBe(within(values).getByRole('button', { name: 'Save Values' }))
    answer.answer(folderProperties(111, { docclass: { value: 'Correspondence', source: 'local' }, docsubclass: { value: 'Emails', source: 'local' } }))
    expect(await screen.findByText('Saved the values of Correspondence')).toBeTruthy()
    expect(isDisabled(within(values).getByRole('combobox', { name: 'Class' }))).toBe(false)
  })

  it("holds a search folder's rule while it's saved, the focus moved to Save Rule when Enter saved it from a field", async () => {
    const answer = held<A['SearchFolder']>()
    await openWorkspace({ 'PATCH /v1/admin/search-folders/119': () => answer.promise })
    await choose('My Recent Docs Here')
    const rule = await within(panel()).findByRole('region', { name: 'Rule' })
    const days = within(rule).getByRole('textbox', { name: /Changed Within/ }) as HTMLInputElement
    await waitFor(() => expect(days.value).toBe('14'))
    await userEvent.type(days, '0{Enter}')
    await waitFor(() => expect(isDisabled(days)).toBe(true))
    expect(isDisabled(within(rule).getByRole('checkbox', { name: /Only/ }))).toBe(true)
    expect(document.activeElement).toBe(within(rule).getByRole('button', { name: 'Save Rule' }))
    answer.answer({ ...searchFolders[119]!, rule: { ...searchFolders[119]!.rule, days: 140 } })
    expect(await screen.findByText('Saved the rule of My Recent Docs Here')).toBeTruthy()
    expect(isDisabled(days)).toBe(false)
  })

  it('never lets an answer asked for before a save land after it, for who can use the folder, its values or its rule', async () => {
    const savedAccess = { ...charterAccess[110]!, rows: charterAccess[110]!.rows.map((one) => (one.groupId === 2 ? { ...one, level: 'read-only' as const, permissions: permissionsOf('read-only') } : one)) }
    const late = { access: held<A['FolderAccess']>(), values: held<A['FolderProperties']>(), rule: held<A['SearchFolder']>() }
    const asked = { access: 0, values: 0, rule: 0 }
    const { queryClient } = await openWorkspace({
      'GET /v1/admin/folders/110/access': () => (asked.access++ === 0 ? charterAccess[110] : late.access.promise),
      'PUT /v1/admin/folders/110/access': savedAccess,
      'GET /v1/admin/folders/111/properties': () => (asked.values++ === 0 ? charterProperties[111] : late.values.promise),
      'PUT /v1/admin/folders/111/properties': folderProperties(111, { docclass: { value: 'Correspondence', source: 'local' }, docsubclass: { value: 'Emails', source: 'local' } }),
      'GET /v1/admin/search-folders/119': () => (asked.rule++ === 0 ? searchFolders[119] : late.rule.promise),
      'PATCH /v1/admin/search-folders/119': { ...searchFolders[119]!, rule: { ...searchFolders[119]!.rule, days: 140 } },
    })
    // A refetch, as on a return to the window, still on its way when the save is answered, then answered with the old
    void queryClient.refetchQueries({ queryKey: workspaceKeys.access(110) })
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    expect(await screen.findByText(`Saved who can use ${LABEL}`)).toBeTruthy()
    late.access.answer(charterAccess[110]!)
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(level('Everyone')).toBe('Read Only')

    await choose('Correspondence')
    const values = await within(panel()).findByRole('region', { name: 'Values It Sets' })
    await waitFor(() => expect((within(values).getByRole('combobox', { name: 'Subclass' }) as HTMLSelectElement).value).toBe('Letters'))
    void queryClient.refetchQueries({ queryKey: workspaceKeys.properties(111) })
    await userEvent.selectOptions(within(values).getByRole('combobox', { name: 'Subclass' }), 'Emails')
    await userEvent.click(within(values).getByRole('button', { name: 'Save Values' }))
    expect(await screen.findByText('Saved the values of Correspondence')).toBeTruthy()
    late.values.answer(charterProperties[111]!)
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect((within(values).getByRole('combobox', { name: 'Subclass' }) as HTMLSelectElement).value).toBe('Emails')

    await choose('My Recent Docs Here')
    const rule = await within(panel()).findByRole('region', { name: 'Rule' })
    const days = within(rule).getByRole('textbox', { name: /Changed Within/ }) as HTMLInputElement
    await waitFor(() => expect(days.value).toBe('14'))
    void queryClient.refetchQueries({ queryKey: workspaceKeys.searchFolder(119) })
    await userEvent.type(days, '0')
    await userEvent.click(within(rule).getByRole('button', { name: 'Save Rule' }))
    expect(await screen.findByText('Saved the rule of My Recent Docs Here')).toBeTruthy()
    late.rule.answer(searchFolders[119]!)
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(days.value).toBe('140')
  })
})

describe('Leaving the page over a change in the Workspace Editor', () => {
  it('asks before a link in the left pane leaves the page while a change is unsaved, and Cancel keeps it', async () => {
    const { router, view } = await openWorkspace()
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    await userEvent.click(within(screen.getByRole('navigation', { name: 'Navigation' })).getByRole('link', { name: 'Clients' }))
    let dialog = await screen.findByRole('alertdialog', { name: `Leave the Changes to ${LABEL}?` })
    expect(within(dialog).getByText(`The changes to ${LABEL} aren't saved. Leaving this page discards them.`)).toBeTruthy()
    await expectNoAxeViolations(view.container)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
    expect(router.state.location.pathname).toBe('/matters/11')
    expect(level('Everyone')).toBe('Read Only')

    // The crumb asks too, and Discard Changes leaves
    await userEvent.click(within(within(main()).getByRole('navigation', { name: 'Breadcrumb' })).getByRole('link', { name: 'Matters' }))
    dialog = await screen.findByRole('alertdialog', { name: `Leave the Changes to ${LABEL}?` })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Discard Changes' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/matters'))
  })

  it('asks while a save is on its way, saying so, and leaves without asking once nothing is unsaved', async () => {
    const answer = held<A['FolderAccess']>()
    const { api, router } = await openWorkspace({ 'PUT /v1/admin/folders/110/access': () => answer.promise })
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(putsTo(api, 110)).toHaveLength(1))
    await userEvent.click(within(screen.getByRole('navigation', { name: 'Navigation' })).getByRole('link', { name: 'Clients' }))
    const dialog = await screen.findByRole('alertdialog', { name: `Leave the Changes to ${LABEL}?` })
    expect(within(dialog).getByText(`The changes to ${LABEL} are still being saved. If you leave this page now, you won't hear whether they were.`)).toBeTruthy()
    expect(within(dialog).getByRole('button', { name: 'Leave Page' })).toBeTruthy()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    answer.answer(charterAccess[110]!)
    expect(await screen.findByText(`Saved who can use ${LABEL}`)).toBeTruthy()
    // Saved: nothing to ask about
    await userEvent.click(within(screen.getByRole('navigation', { name: 'Navigation' })).getByRole('link', { name: 'Clients' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/clients'))
    expect(screen.queryByRole('alertdialog', { name: /^Leave the Changes/ })).toBeNull()
  })

  it('changes tab without asking, and asks the browser before the window is closed or reloaded over a change', async () => {
    const { router } = await openWorkspace()
    const unload = () => {
      const event = new Event('beforeunload', { cancelable: true })
      window.dispatchEvent(event)
      return event.defaultPrevented
    }
    expect(unload()).toBe(false)
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    expect(unload()).toBe(true)
    await userEvent.click(within(main()).getByRole('tab', { name: 'Overview' }))
    await waitFor(() => expect(router.state.location.search).toEqual({}))
    expect(screen.queryByRole('alertdialog')).toBeNull()
    await userEvent.click(within(main()).getByRole('tab', { name: 'Workspace' }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Discard Changes' }))
    expect(unload()).toBe(false)
  })

  it('goes to the Matters list without asking once the matter itself is deleted', async () => {
    const { router } = await openWorkspace({ 'DELETE /v1/admin/matters/11': { trashItemId: 77, folders: 8, documents: 412 } satisfies A['DeletedMatter'] })
    await userEvent.selectOptions(within(access()).getByRole('combobox', { name: 'Access for Everyone' }), 'read-only')
    await userEvent.click(within(main()).getByRole('button', { name: 'Delete' }))
    const dialog = await screen.findByRole('alertdialog', { name: 'Move 1001.1 to the Trash?' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Move to Trash' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/matters'))
    expect(screen.queryByRole('alertdialog', { name: /^Leave the Changes/ })).toBeNull()
  })

  // Web polish spec 5.3: every icon-only button is named in a tooltip
  it('names its icon buttons in tooltips', async () => {
    await openWorkspace()
    await choose('Evidence')
    expect(await tooltipOf(within(access()).getByRole('button', { name: 'Remove Everyone' }))).toBe('Remove Everyone')
  })
})
