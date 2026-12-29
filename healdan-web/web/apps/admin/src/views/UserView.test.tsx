// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { ApiError, type adminComponents } from '@healdan/api'
import { formatDate, formatDateTime } from '@healdan/ui'
import { AUDIT_PAGE_SIZE } from '../monitoring/queries'
import { TYPING_DELAY_MS } from '../pickers/typing'
import { expectNoAxeViolations } from '../test/axe'
import {
  adminGroup,
  adminRow,
  auditTrail,
  everyone,
  helenRow,
  jamieRow,
  me,
  noRefusals,
  peopleRoutes,
  peopleWhoSignIn,
  priyaRow,
  problem,
  ronnieRow,
  sallyRow,
  trainees,
  userCheckout,
  userOf,
  userRow,
  users,
  type FakeApi,
  type Routes,
} from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { slowAnswer } from '../test/slowAnswer'

type A = adminComponents['schemas']
type Sent = { body?: unknown }

const PASSWORD = 'Tq7-mapLe-29'
const main = () => screen.getByRole('main')
const facts = () => {
  const list = within(main()).getByRole('region', { name: 'Details' }).querySelector('dl')!
  return Array.from(list.querySelectorAll('dt'), (term) => [term.textContent, term.nextElementSibling?.textContent])
}
const action = (name: string) => within(main()).queryByRole('button', { name })
/** The names of the page's own actions, beside its title: icons, each named by its tooltip */
const headActions = () =>
  within(main())
    .getAllByRole('button')
    .filter((button) => button.closest('[class*="pageHeadActions"]') !== null)
    .map((button) => button.getAttribute('aria-label'))
/** What the More menu offers, each with whether it's greyed out: opened, read and closed, as the page is hidden behind it */
async function moreItems() {
  await userEvent.click(action('More')!)
  const items = within(await screen.findByRole('menu')).getAllByRole('menuitem').map((item) => [item.textContent, item.getAttribute('aria-disabled') === 'true'])
  await userEvent.keyboard('{Escape}')
  await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
  return items
}
const moreNames = async () => (await moreItems()).map(([name]) => name)
/** Chooses one of the More menu's items */
async function choose(name: string) {
  await userEvent.click(action('More')!)
  await userEvent.click(await screen.findByRole('menuitem', { name }))
}
const isDisabled = (button: HTMLElement | null) => button?.getAttribute('disabled') !== null
const groupsOf = (name: string) => within(within(main()).getByRole('list', { name: `Groups of ${name}` })).getAllByRole('listitem')
/** What a button's description says: the sentences its aria-describedby names */
const why = (button: HTMLElement | null) => (button?.getAttribute('aria-describedby') ?? '').split(' ').filter(Boolean).map((id) => document.getElementById(id)?.textContent)

async function openPerson(id: number, over: Routes = {}) {
  const rendered = await renderApp(`/users/${id}`, { ...peopleRoutes(), ...over })
  await within(main()).findByRole('heading', { level: 1 })
  return rendered
}

describe("A person's page", () => {
  it('shows their details, their groups, their devices and what they hold, with the actions at its top', async () => {
    const { view } = await openPerson(priyaRow.id)
    expect(within(main()).getByRole('navigation', { name: 'Breadcrumb' }).textContent).toBe('UsersPriya Nair')
    expect(within(main()).getByRole('heading', { level: 1 }).textContent).toBe('Priya Nair')
    expect(within(main()).getByText('Active')).toBeTruthy()
    // The language by its name, once the options have come
    await waitFor(() => expect(facts()).toEqual([
      ['Username', 'priya'],
      ['Email', 'priya.nair@example.test'],
      ['Signs In With', `Password, set ${formatDate('2026-10-03T09:00:00Z')}`],
      ['Language', 'English'],
      ['Time Zone', 'Europe/London'],
      ['Account Made', formatDate('2026-10-01T09:00:00Z')],
      ['Last Sign-In', formatDateTime('2026-11-19T10:39:00Z')],
    ]))
    // Edit is an icon; what changes how they sign in is in words, in the More menu
    expect(headActions()).toEqual(['Edit', 'More'])
    expect(action('More')?.getAttribute('aria-describedby')).toBeNull()
    expect(await moreItems()).toEqual([['Reset Password', false], ['Sign Out Everywhere', false], ['Disable', false]])
    // Everyone stays, as every account but a read-only one is in it
    expect(groupsOf('Priya Nair').map((item) => item.textContent)).toEqual(['EveryoneEveryone but a read-only account is in Everyone.', 'Trainees'])
    expect(within(main()).getByRole('button', { name: 'Remove Trainees' })).toBeTruthy()
    expect(within(main()).queryByRole('button', { name: 'Remove Everyone' })).toBeNull()
    const devices = await within(main()).findByRole('table', { name: 'Signed-In Devices of Priya Nair' })
    expect(within(devices).getAllByRole('row').slice(1).map((row) => row.textContent)).toEqual([
      `Healdan Helper on ThinkPadComputer linux-9e0bPassword${formatDateTime('2026-11-02T08:00:00Z')}${formatDateTime('2026-11-19T10:33:00Z')}${formatDate('2027-02-02T08:00:00Z')}Revoke`,
    ])
    const checkouts = await within(main()).findByRole('table', { name: 'Checked Out by Priya Nair' })
    expect(within(checkouts).getAllByRole('row').slice(1).map((row) => Array.from(row.children, (cell) => cell.textContent))).toEqual([
      ['10412', 'Witness Statement.docx', '1.3', '1001.1 – Charter Dispute', formatDateTime('2026-11-19T09:00:00Z'), 'Healdan Helper on ThinkPad', 'LibreOffice', 'Release'],
      ['10398', 'Board Minutes.xlsx', '1.0', '', '', '', '', 'Release'],
    ])
    expect(within(checkouts).getByRole('link', { name: '1001.1 – Charter Dispute' }).getAttribute('href')).toBe('/admin/matters/11')
    expect(within(main()).getByText('They own no matter.')).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })

  it("offers no Reset Password to someone who signs in through a provider, and says what its group map sets again", async () => {
    const { view } = await openPerson(helenRow.id)
    expect(await moreNames()).not.toContain('Reset Password')
    expect(facts()).toContainEqual(['Signs In With', 'Authentik'])
    expect(facts()).toContainEqual(['Time Zone', 'None'])
    expect(within(main()).getByText('Helen Ashcombe signs in through Authentik: in a group its group map names, a change made here is set again at their next sign-in.')).toBeTruthy()
    // Once the groups' maps have been read
    await waitFor(() => expect(groupsOf('Helen Ashcombe').map((item) => item.textContent)).toContainEqual("Fee EarnersSet by Authentik's group map at each sign-in through it."))
    // The matters they own, in the Matters list
    const owned = within(main()).getByRole('link', { name: 'Owner of 3 matters' })
    expect(owned.getAttribute('href')).toBe(`/admin/matters?owner=${helenRow.id}`)
    await expectNoAxeViolations(view.container)
  })

  it('offers Unlink from their provider where Reset Password would be, to someone who signs in through one, and only to them (spec 7.2)', async () => {
    const { view } = await openPerson(helenRow.id)
    expect(await moreItems()).toEqual([['Unlink from Authentik…', false], ['Sign Out Everywhere', false], ['Disable', false]])
    await expectNoAxeViolations(view.container)
    view.unmount()
    await openPerson(priyaRow.id)
    expect((await moreNames()).filter((name) => String(name).startsWith('Unlink'))).toEqual([])
  })

  it("asks before Unlink, naming the person, their address and their devices, then unlinks them, and the page shows a password account", async () => {
    let linked = true
    const { api, view } = await openPerson(helenRow.id, {
      'GET /v1/admin/users/5': () => (linked ? users[helenRow.id] : userOf(userRow({ ...helenRow, signsInWith: { kind: 'password', provider: null } }), { mustChangePassword: true })),
      'POST /v1/admin/users/5/unlink': () => {
        linked = false
        return { userId: 5, username: 'helen', name: 'Helen Ashcombe', temporaryPassword: null } satisfies A['UnlinkedPerson']
      },
    })
    await choose('Unlink from Authentik…')
    const question = await screen.findByRole('alertdialog', { name: 'Unlink Helen Ashcombe from Authentik?' })
    expect(question.textContent).toContain('Helen Ashcombe will sign in with a password from now on.')
    expect(question.textContent).toContain(
      'Healdan emails a temporary password to helen@example.test and signs out the 2 devices they use. Their documents and groups stay as they are.',
    )
    expect(question.textContent).toContain("If it can't be emailed, it's shown here, once.")
    await expectNoAxeViolations(view.baseElement)
    // Nothing is sent until it's answered
    expect(api.callsTo('POST /v1/admin/users/5/unlink')).toHaveLength(0)
    await userEvent.click(within(question).getByRole('button', { name: 'Unlink' }))
    expect(await screen.findByText('Unlinked Helen Ashcombe. Their temporary password was emailed to them.')).toBeTruthy()
    expect(api.callsTo('POST /v1/admin/users/5/unlink')).toHaveLength(1)
    // The page is asked again: a password account now, the focus back on the menu, with Reset Password where Unlink was
    await waitFor(() => expect(facts()).toContainEqual(['Signs In With', 'Password, which they must change at their next sign-in']))
    await waitFor(() => expect(document.activeElement).toBe(action('More')))
    expect(await moreNames()).toEqual(['Reset Password', 'Sign Out Everywhere', 'Disable'])
    // Their devices too, which the unlink signed out
    expect(api.callsTo('GET /v1/admin/users/5/devices').length).toBeGreaterThan(1)
  })

  it("shows the temporary password once when it couldn't be emailed, keeping it while the page reads the person again", async () => {
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText: () => Promise.resolve() } })
    let linked = true
    await openPerson(helenRow.id, {
      'GET /v1/admin/users/5': () => (linked ? users[helenRow.id] : userOf(userRow({ ...helenRow, signsInWith: { kind: 'password', provider: null } }), { mustChangePassword: true })),
      'POST /v1/admin/users/5/unlink': () => {
        linked = false
        return { userId: 5, username: 'helen', name: 'Helen Ashcombe', temporaryPassword: PASSWORD } satisfies A['UnlinkedPerson']
      },
    })
    await choose('Unlink from Authentik…')
    await userEvent.click(within(await screen.findByRole('alertdialog', { name: 'Unlink Helen Ashcombe from Authentik?' })).getByRole('button', { name: 'Unlink' }))
    const shown = await screen.findByRole('dialog', { name: 'Helen Ashcombe Is Unlinked' })
    expect(within(shown).getByRole('group', { name: 'Temporary Password' }).textContent).toBe(PASSWORD)
    // The page reads them again behind it, a password account now, and the password stays until Done
    await within(screen.getByRole('main', { hidden: true })).findByText('Password, which they must change at their next sign-in')
    await userEvent.keyboard('{Escape}')
    expect(screen.getByRole('dialog', { name: 'Helen Ashcombe Is Unlinked' })).toBe(shown)
    await userEvent.click(within(shown).getByRole('button', { name: 'Done' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(document.body.textContent).not.toContain(PASSWORD)
    // Unlink left the menu while the password was shown, and the focus still goes back to the menu
    await waitFor(() => expect(document.activeElement).toBe(action('More')))
    vi.unstubAllGlobals()
  })

  it("greys out what the server would refuse, with its sentence: here the admin account's own, which is the caller's", async () => {
    const { view } = await openPerson(adminRow.id)
    expect(await moreItems()).toEqual([['Reset Password', true], ['Sign Out Everywhere', false], ['Disable', true]])
    expect(within(main()).getByText("The admin account can't be disabled.")).toBeTruthy()
    expect(within(main()).getByText('Change your own password from your person menu.')).toBeTruthy()
    // A greyed item can't take the focus, so the menu's button tells a screen reader each sentence
    expect(why(action('More')).sort()).toEqual(['Change your own password from your person menu.', "The admin account can't be disabled."])
    expect(action('Edit')?.getAttribute('aria-describedby')).toBeNull()
    // It can't leave admin either, so admin has no Remove, and says why
    expect(within(main()).queryByRole('button', { name: 'Remove admin' })).toBeNull()
    expect(groupsOf('Alex Morgan')[0]?.textContent).toBe('admin Reads Every DocumentThe admin account is always in admin.')
    expect(within(main()).getByText('A member of admin: they can use Healdan Admin and read every document.')).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })

  it('asks before Disable, naming what it ends, then shows the account disabled', async () => {
    let sent = 0
    const { api, view } = await openPerson(priyaRow.id, {
      'POST /v1/admin/users/7/disable': () => {
        sent += 1
        return userOf({ ...priyaRow, status: 'disabled', devices: 0 })
      },
    })
    await choose('Disable')
    const question = await screen.findByRole('alertdialog', { name: 'Disable Priya Nair?' })
    expect(question.textContent).toContain("They can't sign in until their account is enabled again.")
    expect(question.textContent).toContain('It signs them out everywhere: their 1 device is signed out, and their open sessions close.')
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(within(question).getByRole('button', { name: 'Disable' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Disable Priya Nair?' })).toBeNull())
    expect(sent).toBe(1)
    expect(await within(main()).findByText('Disabled')).toBeTruthy()
    expect(await screen.findByText('Disabled Priya Nair')).toBeTruthy()
    await waitFor(() => expect(document.activeElement).toBe(action('More')))
    expect(await moreNames()).toEqual(['Reset Password', 'Sign Out Everywhere', 'Enable', 'Delete…'])
    // The devices it signed out are asked for again
    await waitFor(() => expect(api.callsTo('GET /v1/admin/users/7/devices').length).toBeGreaterThan(1))
  })

  it("keeps Disable's question open with the server's sentence, for a change made meanwhile", async () => {
    await openPerson(priyaRow.id, { 'POST /v1/admin/users/7/disable': problem(409, 'refused', 'That would leave no enabled administrator.') })
    await choose('Disable')
    const question = await screen.findByRole('alertdialog', { name: 'Disable Priya Nair?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Disable' }))
    expect((await within(question).findByRole('alert')).textContent).toBe('That would leave no enabled administrator.')
  })

  it('enables a disabled account, and clears a sign-in block, asking nothing', async () => {
    const { unmount } = (
      await openPerson(sallyRow.id, { 'POST /v1/admin/users/8/enable': () => userOf({ ...sallyRow, status: 'active' }) })
    ).view
    await choose('Enable')
    expect(await screen.findByText('Enabled Sally Oldham')).toBeTruthy()
    expect(await within(main()).findByText('Active')).toBeTruthy()
    expect(await moreNames()).toContain('Disable')
    unmount()

    await openPerson(jamieRow.id, { 'POST /v1/admin/users/12/clear-block': () => userOf({ ...jamieRow, status: 'active', blockedUntil: null }) })
    expect(within(main()).getByText(`Blocked until ${formatDateTime(jamieRow.blockedUntil!)}`)).toBeTruthy()
    await choose('Clear Sign-In Block')
    expect(await screen.findByText('Cleared the sign-in block of Jamie Clarke')).toBeTruthy()
    expect(await within(main()).findByText('Active')).toBeTruthy()
    // The item chosen has gone, and the focus is back on the menu's button
    await waitFor(() => expect(document.activeElement).toBe(action('More')))
    expect(await moreNames()).not.toContain('Clear Sign-In Block')
  })

  it('takes its own refusal line away when a dialog opens', async () => {
    await openPerson(sallyRow.id, { 'POST /v1/admin/users/8/enable': problem(409, 'refused', 'That account is read-only now.') })
    await choose('Enable')
    expect((await within(main()).findByRole('alert')).textContent).toBe('That account is read-only now.')
    await userEvent.click(action('Edit')!)
    const dialog = await screen.findByRole('dialog', { name: 'Edit Sally Oldham' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(within(main()).queryByRole('alert')).toBeNull()
  })

  it("takes its own refusal line away when the person's status changes, as at a new read", async () => {
    let person = users[jamieRow.id]!
    await openPerson(jamieRow.id, { 'GET /v1/admin/users/12': () => person, 'POST /v1/admin/users/12/clear-block': problem(500, 'server-error') })
    await choose('Clear Sign-In Block')
    expect((await within(main()).findByRole('alert')).textContent).toBe('Something went wrong.')
    // Another administrator cleared it meanwhile, and the page reads it at a return to the window
    person = userOf({ ...jamieRow, status: 'active', blockedUntil: null })
    await act(async () => void window.dispatchEvent(new Event('focus')))
    expect(await within(main()).findByText('Active')).toBeTruthy()
    expect(within(main()).queryByRole('alert')).toBeNull()
  })

  it("asks before Reset Password, saying they're signed out everywhere, then shows the temporary password once", async () => {
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText: () => Promise.resolve() } })
    let sent: unknown
    const { api, view } = await openPerson(priyaRow.id, {
      'POST /v1/admin/users/7/reset-password': ({ body }: Sent) => {
        sent = body
        return { temporaryPassword: PASSWORD, emailed: false, notEmailed: 'not-asked' } satisfies A['TemporaryPassword']
      },
    })
    await choose('Reset Password')
    const question = await screen.findByRole('alertdialog', { name: 'Reset the Password of Priya Nair?' })
    expect(question.textContent).toContain('They get a temporary password, which they must change at their next sign-in.')
    expect(question.textContent).toContain('Their open sessions close and their device tokens are revoked')
    expect(within(question).getByRole('checkbox', { name: 'Email It to Them' })).toBeTruthy()
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(within(question).getByRole('button', { name: 'Reset Password' }))
    const shown = await screen.findByRole('dialog', { name: 'New Password for Priya Nair' })
    expect(sent).toEqual({ emailPassword: false } satisfies A['PasswordReset'])
    expect(within(shown).getByRole('group', { name: 'Temporary Password' }).textContent).toBe(PASSWORD)
    expect(within(shown).getByRole('button', { name: 'Copy' })).toBeTruthy()
    // The dialog itself: React Aria's announcer still names the pending button that has gone with the question
    await expectNoAxeViolations(shown)
    // The page is asked for again, as the password has changed and the devices are signed out
    await waitFor(() => expect(api.callsTo('GET /v1/admin/users/7').length).toBeGreaterThan(1))
    // Only Done closes it, as it is the password's only showing (P4-R38)
    await userEvent.keyboard('{Escape}')
    await userEvent.click(document.body)
    expect(screen.getByRole('dialog', { name: 'New Password for Priya Nair' })).toBe(shown)
    expect(within(shown).getByRole('group', { name: 'Temporary Password' }).textContent).toBe(PASSWORD)
    await userEvent.click(within(shown).getByRole('button', { name: 'Done' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(document.body.textContent).not.toContain(PASSWORD)
    await waitFor(() => expect(document.activeElement).toBe(action('More')))
    vi.unstubAllGlobals()
  })

  it('emails the temporary password when asked, and shows nothing', async () => {
    let sent: unknown
    await openPerson(priyaRow.id, {
      'POST /v1/admin/users/7/reset-password': ({ body }: Sent) => {
        sent = body
        return { temporaryPassword: null, emailed: true, notEmailed: null } satisfies A['TemporaryPassword']
      },
    })
    await choose('Reset Password')
    const question = await screen.findByRole('alertdialog', { name: 'Reset the Password of Priya Nair?' })
    await userEvent.click(within(question).getByRole('checkbox', { name: 'Email It to Them' }))
    await userEvent.click(within(question).getByRole('button', { name: 'Reset Password' }))
    const shown = await screen.findByRole('dialog', { name: 'New Password for Priya Nair' })
    expect(sent).toEqual({ emailPassword: true })
    expect(within(shown).getByText('Emailed Priya Nair a temporary password, at priya.nair@example.test. They change it when they sign in with it.')).toBeTruthy()
    expect(within(shown).queryByRole('group', { name: 'Temporary Password' })).toBeNull()
  })

  it('asks before Sign Out Everywhere, and says it signs you out here too when it is your own account', async () => {
    const { view } = await openPerson(priyaRow.id, { 'POST /v1/admin/users/7/sign-out': { sessions: 1, devices: 1 } satisfies A['SignedOut'] })
    await choose('Sign Out Everywhere')
    const question = await screen.findByRole('alertdialog', { name: 'Sign Priya Nair Out Everywhere?' })
    expect(question.textContent).not.toContain('signs you out here too')
    await userEvent.click(within(question).getByRole('button', { name: 'Sign Out Everywhere' }))
    expect(await screen.findByText('Signed Priya Nair out: 1 session closed, 1 device signed out')).toBeTruthy()
    view.unmount()

    await openPerson(me.id)
    await choose('Sign Out Everywhere')
    expect((await screen.findByRole('alertdialog', { name: 'Sign Alex Morgan Out Everywhere?' })).textContent).toContain('This is your own account, so it signs you out here too.')
  })

  it('edits the names, email, language and time zone, sending only what changed', async () => {
    let sent: unknown
    const { view } = await openPerson(priyaRow.id, {
      'PATCH /v1/admin/users/7': ({ body }: Sent) => {
        sent = body
        return userOf({ ...priyaRow, lastName: 'Nair-Lee', name: 'Priya Nair-Lee' }, { checkedOut: 2 })
      },
    })
    await userEvent.click(action('Edit')!)
    const dialog = await screen.findByRole('dialog', { name: 'Edit Priya Nair' })
    const save = within(dialog).getByRole('button', { name: 'Save' })
    // Nothing changed yet
    expect(isDisabled(save)).toBe(true)
    const last = within(dialog).getByRole('textbox', { name: 'Last Name' })
    await userEvent.clear(last)
    await userEvent.type(last, 'Nair-Lee ')
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(save)
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(sent).toEqual({ lastName: 'Nair-Lee' } satisfies A['UserChange'])
    expect(within(main()).getByRole('heading', { level: 1 }).textContent).toBe('Priya Nair-Lee')
    expect(await screen.findByText('Saved Priya Nair-Lee')).toBeTruthy()
  })

  it("sends only what was changed in it, whatever a new read of the person brings while it's open", async () => {
    let sent: unknown
    let person = users[priyaRow.id]!
    await openPerson(priyaRow.id, {
      'GET /v1/admin/users/7': () => person,
      'PATCH /v1/admin/users/7': ({ body }: Sent) => {
        sent = body
        return userOf({ ...priyaRow, firstName: 'Priyanka', name: 'Priyanka Nair-Lee', lastName: 'Nair-Lee' })
      },
    })
    await userEvent.click(action('Edit')!)
    const dialog = await screen.findByRole('dialog', { name: 'Edit Priya Nair' })
    // Another administrator changes the last name meanwhile, and the page reads it at a return to the window
    person = userOf({ ...priyaRow, lastName: 'Nair-Lee', name: 'Priya Nair-Lee' })
    await act(async () => void window.dispatchEvent(new Event('focus')))
    await waitFor(() => expect(screen.getAllByText('Priya Nair-Lee').length).toBeGreaterThan(0))
    // Nothing typed, so nothing to save: the old last name isn't sent back over theirs
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Save' }))).toBe(true)
    const first = within(dialog).getByRole('textbox', { name: 'First Name' })
    await userEvent.clear(first)
    await userEvent.type(first, 'Priyanka')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(sent).toEqual({ firstName: 'Priyanka' } satisfies A['UserChange'])
  })

  it('tells two devices of the same name apart by their computer', async () => {
    await openPerson(helenRow.id)
    const devices = await within(main()).findByRole('table', { name: 'Signed-In Devices of Helen Ashcombe' })
    expect(within(devices).getAllByRole('rowheader').map((cell) => cell.textContent)).toEqual(['Healdan Helper on MacBookComputer mac-7f3a', 'Healdan Helper on Office PCComputer win-22c1'])
  })

  it('lets a name stored blank stay blank while another field changes, as the server keeps it (P4-R29, R31)', async () => {
    let sent: unknown
    const blank = userOf({ ...priyaRow, firstName: null, name: 'Nair' })
    await openPerson(priyaRow.id, {
      'GET /v1/admin/users/7': blank,
      'PATCH /v1/admin/users/7': ({ body }: Sent) => {
        sent = body
        return userOf({ ...priyaRow, firstName: null, name: 'Nair', email: 'p.nair@example.test' })
      },
    })
    await userEvent.click(action('Edit')!)
    const dialog = await screen.findByRole('dialog', { name: 'Edit Nair' })
    // Not needed, as it was blank when the dialog opened; the other name, which wasn't, still is
    expect(within(dialog).getByRole('textbox', { name: 'First Name' }).getAttribute('aria-required')).toBeNull()
    expect(within(dialog).getByRole('textbox', { name: 'Last Name' }).getAttribute('aria-required')).toBe('true')
    const email = within(dialog).getByRole('textbox', { name: 'Email' })
    await userEvent.clear(email)
    await userEvent.type(email, 'p.nair@example.test')
    const save = within(dialog).getByRole('button', { name: 'Save' })
    expect(isDisabled(save)).toBe(false)
    await userEvent.click(save)
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    // The blank name is left out, so it stays as it is
    expect(sent).toEqual({ email: 'p.nair@example.test' } satisfies A['UserChange'])
  })

  it('saves a first name for someone whose stored email has no dot after its @, which the server takes', async () => {
    let sent: unknown
    await openPerson(priyaRow.id, {
      'GET /v1/admin/users/7': userOf({ ...priyaRow, email: 'root@localhost' }),
      'PATCH /v1/admin/users/7': ({ body }: Sent) => {
        sent = body
        return userOf({ ...priyaRow, email: 'root@localhost', firstName: 'Priyanka', name: 'Priyanka Nair' })
      },
    })
    await userEvent.click(action('Edit')!)
    const dialog = await screen.findByRole('dialog', { name: 'Edit Priya Nair' })
    const first = within(dialog).getByRole('textbox', { name: 'First Name' })
    await userEvent.clear(first)
    await userEvent.type(first, 'Priyanka')
    expect(within(dialog).queryByText("That isn't an email address.")).toBeNull()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(sent).toEqual({ firstName: 'Priyanka' } satisfies A['UserChange'])
  })

  it("doesn't judge the email it opened with, which Save leaves as it is, as it does a name stored blank", async () => {
    let sent: unknown
    await openPerson(priyaRow.id, {
      'GET /v1/admin/users/7': userOf({ ...priyaRow, email: 'priya at the office' }),
      'PATCH /v1/admin/users/7': ({ body }: Sent) => {
        sent = body
        return userOf({ ...priyaRow, email: 'priya at the office' }, { language: 'de' })
      },
    })
    await userEvent.click(action('Edit')!)
    const dialog = await screen.findByRole('dialog', { name: 'Edit Priya Nair' })
    await waitFor(() => expect(within(dialog).getByRole('combobox', { name: 'Language' }).textContent).toContain('German'))
    fireEvent.change(within(dialog).getByRole('combobox', { name: 'Language' }), { target: { value: 'de' } })
    expect(within(dialog).queryByText("That isn't an email address.")).toBeNull()
    const save = within(dialog).getByRole('button', { name: 'Save' })
    expect(isDisabled(save)).toBe(false)
    // Changed, it's judged
    const email = within(dialog).getByRole('textbox', { name: 'Email' })
    await userEvent.type(email, 's')
    expect(within(dialog).getByText("That isn't an email address.")).toBeTruthy()
    expect(isDisabled(save)).toBe(true)
    await userEvent.type(email, '{Backspace}')
    await userEvent.click(save)
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(sent).toEqual({ language: 'de' } satisfies A['UserChange'])
  })

  it('still needs a name that was there when the dialog opened, once it is cleared', async () => {
    await openPerson(priyaRow.id)
    await userEvent.click(action('Edit')!)
    const dialog = await screen.findByRole('dialog', { name: 'Edit Priya Nair' })
    expect(within(dialog).getByRole('textbox', { name: 'First Name' }).getAttribute('aria-required')).toBe('true')
    await userEvent.clear(within(dialog).getByRole('textbox', { name: 'First Name' }))
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'Email' }), 'x')
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Save' }))).toBe(true)
  })

  it("keeps a language the options don't list as a choice, as it is", async () => {
    await openPerson(priyaRow.id, { 'GET /v1/admin/users/7': userOf(priyaRow, { language: 'fr' }) })
    expect(facts()).toContainEqual(['Language', 'fr'])
    await userEvent.click(action('Edit')!)
    const dialog = await screen.findByRole('dialog', { name: 'Edit Priya Nair' })
    const language = within(dialog).getByRole('combobox', { name: 'Language' }) as HTMLSelectElement
    expect(language.value).toBe('fr')
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Save' }))).toBe(true)
  })

  it("sends their groups with Save, which asks first when it adds them to admin, saying they'll read every document", async () => {
    let sent: unknown
    const { view } = await openPerson(priyaRow.id, {
      'PUT /v1/admin/users/7/groups': ({ body }: Sent) => {
        sent = body
        return userOf({ ...priyaRow, admin: true, groups: [adminGroup, everyone, trainees].map(({ id, name }) => ({ id, name })) })
      },
    })
    const save = within(main()).getByRole('button', { name: 'Save' })
    expect(isDisabled(save)).toBe(true)
    await userEvent.click(await within(main()).findByRole('option', { name: /^admin/ }))
    await waitFor(() => expect(groupsOf('Priya Nair')).toHaveLength(3))
    expect(groupsOf('Priya Nair')[2]?.textContent).toBe('admin Reads Every Document')
    await expectNoAxeViolations(view.container)
    // Save asks first, and Cancel sends nothing, the change kept
    await userEvent.click(save)
    let question = await screen.findByRole('alertdialog', { name: 'Add Priya Nair to admin?' })
    expect(question.textContent).toContain('Members of admin can use Healdan Admin and read every document')
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(within(question).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Add Priya Nair to admin?' })).toBeNull())
    expect(sent).toBeUndefined()
    expect(groupsOf('Priya Nair')).toHaveLength(3)
    await userEvent.click(save)
    question = await screen.findByRole('alertdialog', { name: 'Add Priya Nair to admin?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Add to admin' }))
    expect(await screen.findByText('Saved the groups of Priya Nair')).toBeTruthy()
    expect(sent).toEqual({ groupIds: [everyone.id, trainees.id, adminGroup.id] } satisfies A['UserGroups'])
    expect(within(main()).getByText('A member of admin: they can use Healdan Admin and read every document.')).toBeTruthy()
  })

  it('saves their groups as they are now with what changed here, so one another administrator took away meanwhile stays away', async () => {
    const brief = (...groups: { id: number; name: string }[]) => groups.map(({ id, name }) => ({ id, name }))
    // In admin as the page opens; another administrator takes them out while a group is removed here
    let meanwhile = false
    let sent: unknown
    await openPerson(priyaRow.id, {
      'GET /v1/admin/users/7': () => (meanwhile ? userOf({ ...priyaRow, groups: brief(everyone, trainees) }) : userOf({ ...priyaRow, admin: true, groups: brief(adminGroup, everyone, trainees) })),
      'PUT /v1/admin/users/7/groups': ({ body }: Sent) => {
        sent = body
        return userOf({ ...priyaRow, groups: brief(everyone) })
      },
    })
    await userEvent.click(within(main()).getByRole('button', { name: `Remove ${trainees.name}` }))
    meanwhile = true
    await userEvent.click(within(main()).getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Saved the groups of Priya Nair')).toBeTruthy()
    // admin isn't put back, and nothing asked to add them to it
    expect(sent).toEqual({ groupIds: [everyone.id] } satisfies A['UserGroups'])
    expect(screen.queryByRole('alertdialog', { name: 'Add Priya Nair to admin?' })).toBeNull()
  })

  it("keeps a read-only account in guest, and offers it no group", async () => {
    const { view } = await openPerson(ronnieRow.id)
    expect(groupsOf('Ronnie Hale').map((item) => item.textContent)).toEqual(['guestA read-only account is always in guest.'])
    expect(within(main()).queryByRole('textbox', { name: 'Add a Group' })).toBeNull()
    expect(within(main()).getByText('A read-only account is in no group but its own and guest.')).toBeTruthy()
    expect(facts()).toContainEqual(['Signs In With', 'Password, which they must change at their next sign-in'])
    expect(facts()).toContainEqual(['Last Sign-In', 'Never'])
    await expectNoAxeViolations(view.container)
  })

  it('lists who can sign in as them, adds someone, and asks before taking one off', async () => {
    let list: A['Impersonator'][] = [{ id: helenRow.id, username: 'helen', name: 'Helen Ashcombe', signInAs: 'helen>priya', cannot: 'Their account is disabled.' }]
    const { api, view } = await openPerson(priyaRow.id, {
      'GET /v1/admin/users/7/impersonators': () => list,
      'GET /v1/users': { items: [{ id: sallyRow.id, username: sallyRow.username, name: sallyRow.name }], offset: 0, limit: 20, total: 1 },
      [`PUT /v1/admin/users/7/impersonators/${sallyRow.id}`]: () => {
        list = [...list, { id: sallyRow.id, username: sallyRow.username, name: sallyRow.name, signInAs: `${sallyRow.username}>priya`, cannot: null }]
      },
      [`DELETE /v1/admin/users/7/impersonators/${helenRow.id}`]: () => {
        list = list.filter((one) => one.id !== helenRow.id)
      },
    })
    const region = within(main()).getByRole('region', { name: 'Who Can Sign In as Them' })
    const table = await within(region).findByRole('table', { name: 'Who Can Sign In as Priya Nair' })
    expect(within(table).getAllByRole('row')[1]!.textContent).toBe("Helen AshcombeCan't at the moment. Their account is disabled.helen>priya")
    await expectNoAxeViolations(view.container)

    await userEvent.click(within(region).getByRole('button', { name: 'Add Someone' }))
    const dialog = await screen.findByRole('dialog', { name: 'Let Someone Sign In as Priya Nair' })
    expect(dialog.textContent).not.toContain('is an administrator')
    await userEvent.type(within(dialog).getByRole('combobox', { name: /Person/ }), 'sal')
    await userEvent.click(await screen.findByRole('option', { name: new RegExp(sallyRow.name) }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add' }))
    expect(await within(region).findByText(`${sallyRow.username}>priya`)).toBeTruthy()

    await userEvent.click(within(region).getByRole('button', { name: 'Remove Helen Ashcombe' }))
    const question = await screen.findByRole('alertdialog', { name: 'Stop Helen Ashcombe Signing In as Priya Nair?' })
    expect(question.textContent).toContain('Anything they have open as Priya Nair closes.')
    await userEvent.click(within(question).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(within(region).queryByText('helen>priya')).toBeNull())
    expect(api.callsTo(`DELETE /v1/admin/users/7/impersonators/${helenRow.id}`)).toHaveLength(1)
    await waitFor(() => expect(document.activeElement).toBe(within(region).getByRole('heading', { name: 'Who Can Sign In as Them' })))
  })

  it('warns before someone is let sign in as an administrator, and offers nobody for a provider account', async () => {
    const first = await openPerson(adminRow.id)
    await userEvent.click(await within(main()).findByRole('button', { name: 'Add Someone' }))
    const dialog = await screen.findByRole('dialog', { name: /Let Someone Sign In as/ })
    expect(dialog.textContent).toContain('is an administrator. Whoever you add can use the Admin app and read every document')
    first.view.unmount()

    const { api } = await openPerson(helenRow.id)
    expect(within(main()).getByRole('region', { name: 'Who Can Sign In as Them' }).textContent).toContain('so nobody else can sign in as them.')
    expect(within(main()).queryByRole('button', { name: 'Add Someone' })).toBeNull()
    expect(api.callsTo('GET /v1/admin/users/5/impersonators')).toHaveLength(0)
  })

  it('asks before signing out one of their devices', async () => {
    const { api } = await openPerson(helenRow.id, { 'DELETE /v1/admin/users/5/devices/501': undefined })
    const devices = await within(main()).findByRole('table', { name: 'Signed-In Devices of Helen Ashcombe' })
    await userEvent.click(within(devices).getByRole('button', { name: 'Revoke Healdan Helper on MacBook' }))
    const question = await screen.findByRole('alertdialog', { name: 'Revoke Healdan Helper on MacBook?' })
    expect(question.textContent).toContain("Helen Ashcombe's other devices stay signed in.")
    await userEvent.click(within(question).getByRole('button', { name: 'Revoke' }))
    expect(await screen.findByText('Revoked Healdan Helper on MacBook')).toBeTruthy()
    expect(api.callsTo('DELETE /v1/admin/users/5/devices/501')).toHaveLength(1)
    await waitFor(() => expect(api.callsTo('GET /v1/admin/users/5/devices').length).toBeGreaterThan(1))
  })

  it("asks before releasing one of their check-outs, through the public route, naming the computer that holds it", async () => {
    const { api } = await openPerson(priyaRow.id, { 'DELETE /v1/documents/10412/checkout': {} })
    const checkouts = await within(main()).findByRole('table', { name: 'Checked Out by Priya Nair' })
    await userEvent.click(within(checkouts).getByRole('button', { name: 'Release Witness Statement.docx' }))
    const question = await screen.findByRole('alertdialog', { name: 'Release Witness Statement.docx?' })
    expect(question.textContent).toContain("What they haven't saved to Healdan from Healdan Helper on ThinkPad is lost")
    await userEvent.click(within(question).getByRole('button', { name: 'Release' }))
    expect(await screen.findByText('Released Witness Statement.docx')).toBeTruthy()
    expect(api.callsTo('DELETE /v1/documents/10412/checkout')).toHaveLength(1)
    // Someone else's, released as an administrator may: no computer is named
    expect(api.callsTo('DELETE /v1/documents/10412/checkout')[0]?.query).toBeUndefined()
    await waitFor(() => expect(api.callsTo('GET /v1/admin/users/7/checkouts').length).toBeGreaterThan(1))
  })

  it('releases your own check-out held on a computer by naming that computer, as the route asks of its holder', async () => {
    const { api } = await openPerson(adminRow.id, { 'GET /v1/admin/users/1/checkouts': [userCheckout()], 'DELETE /v1/documents/10388/checkout': {} })
    const checkouts = await within(main()).findByRole('table', { name: 'Checked Out by Alex Morgan' })
    await userEvent.click(within(checkouts).getByRole('button', { name: 'Release Heads of Terms.docx' }))
    const question = await screen.findByRole('alertdialog', { name: 'Release Heads of Terms.docx?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Release' }))
    expect(await screen.findByText('Released Heads of Terms.docx')).toBeTruthy()
    expect(api.callsTo('DELETE /v1/documents/10388/checkout')[0]?.query).toEqual({ elsewhere: 'mac-7f3a' })
  })

  it('says so when the address names nobody', async () => {
    const { view } = await renderApp('/users/999', peopleRoutes())
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Person Not Found' })).toBeTruthy()
    expect(within(main()).getByRole('link', { name: 'Go to Users' }).getAttribute('href')).toBe('/admin/users')
    view.unmount()
    await renderApp('/users/x7', peopleRoutes())
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Person Not Found' })).toBeTruthy()
  })

  it("keeps the page, and a dialog open on it, while a new read fails, and says it couldn't refresh (P4-R15)", async () => {
    let failing = false
    await openPerson(priyaRow.id, { 'GET /v1/admin/users/7': () => (failing ? problem(500, 'server-error') : users[priyaRow.id]) })
    await userEvent.click(action('Edit')!)
    const dialog = await screen.findByRole('dialog', { name: 'Edit Priya Nair' })
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'First Name' }), { target: { value: 'Priyanka' } })
    failing = true
    await act(async () => void window.dispatchEvent(new Event('focus')))
    // The page stays behind the dialog, which a screen reader is kept in
    expect(await screen.findByText("Couldn't refresh this, so it shows what was read last.")).toBeTruthy()
    expect(screen.getByRole('dialog', { name: 'Edit Priya Nair' })).toBe(dialog)
    expect((within(dialog).getByRole('textbox', { name: 'First Name' }) as HTMLInputElement).value).toBe('Priyanka')
  })
})

describe("A person's Delete (issue #340)", () => {
  const pause = () => act(() => new Promise((resolve) => setTimeout(resolve, TYPING_DELAY_MS + 100)))
  const confirmBox = (dialog: HTMLElement) => within(dialog).getByRole('textbox', { name: 'Type sally.old to confirm' }) as HTMLInputElement
  const ownerBox = (dialog: HTMLElement) => within(dialog).getByRole('combobox', { name: 'New Owner' }) as HTMLInputElement
  const deleteButton = (dialog: HTMLElement) => within(dialog).getByRole('button', { name: 'Delete' })
  /** What the dialog's description says: each sentence its aria-describedby names */
  const described = (dialog: HTMLElement) => (dialog.getAttribute('aria-describedby') ?? '').split(' ').map((id) => document.getElementById(id)?.textContent)
  const WARNING = "This can't be undone. Sally Oldham's account is removed, and the username sally.old is free for someone else. What they filed and did keeps their name."
  /** The owner search, over the people who can sign in, as the server answers it */
  const owners: Routes = { 'GET /v1/users': ({ query }: { query?: Record<string, unknown> }) => peopleWhoSignIn(query?.q) }

  /** Sally Oldham's page, disabled, holding what `over` says, with Delete open over it */
  async function openDelete(over: Partial<A['User']> = {}, routes: Routes = {}) {
    const rendered = await openPerson(sallyRow.id, { 'GET /v1/admin/users/8': userOf(sallyRow, over), ...owners, ...routes })
    await choose('Delete…')
    const dialog = await screen.findByRole('alertdialog', { name: 'Delete Sally Oldham?' })
    return { ...rendered, dialog }
  }

  /** Chooses Sam Okafor as the new owner of their matters */
  async function chooseSam(dialog: HTMLElement) {
    await userEvent.type(ownerBox(dialog), 'sam')
    await pause()
    await userEvent.click(await screen.findByRole('option', { name: 'Sam Okafor sam' }))
  }

  it('is offered only on a disabled person\'s page, after Enable', async () => {
    const { view } = await openPerson(sallyRow.id)
    expect(headActions()).toEqual(['Edit', 'More'])
    expect(await moreItems()).toEqual([['Reset Password', false], ['Sign Out Everywhere', false], ['Enable', false], ['Delete…', false]])
    expect(action('More')?.getAttribute('aria-describedby')).toBeNull()
    await expectNoAxeViolations(view.container)
    view.unmount()
    // An active person has Disable, and no Delete
    await openPerson(priyaRow.id)
    expect(await moreNames()).toEqual(['Reset Password', 'Sign Out Everywhere', 'Disable'])
  })

  it("is greyed out with the server's sentence when it would be refused", async () => {
    const sentence = 'This account holds the firm\'s settings, so it stays.'
    await openPerson(sallyRow.id, { 'GET /v1/admin/users/8': userOf(sallyRow, { refusals: { ...noRefusals, delete: sentence } }) })
    // Enable is still offered
    expect(await moreItems()).toEqual([['Reset Password', false], ['Sign Out Everywhere', false], ['Enable', false], ['Delete…', true]])
    expect(why(action('More'))).toEqual([sentence])
    expect(within(main()).getByText(sentence)).toBeTruthy()
  })

  it('warns that it can\'t be undone, with no other line for someone who holds nothing and signs in with a password', async () => {
    const { dialog, view } = await openDelete()
    expect(described(dialog)).toEqual([WARNING])
    expect(within(dialog).getByText("This can't be undone.").tagName).toBe('STRONG')
    expect(within(dialog).queryByRole('list')).toBeNull()
    expect(within(dialog).queryByRole('combobox', { name: 'New Owner' })).toBeNull()
    // The username to type, as code, and a field nothing fills in or corrects
    expect(within(dialog).getByText('sally.old', { selector: 'code' })).toBeTruthy()
    expect(confirmBox(dialog).getAttribute('autocomplete')).toBe('off')
    expect(confirmBox(dialog).getAttribute('spellcheck')).toBe('false')
    expect(document.activeElement).toBe(confirmBox(dialog))
    expect(isDisabled(deleteButton(dialog))).toBe(true)
    expect(dialog.textContent).not.toMatch(/\b(he|she|his|her|him)\b/i)
    await expectNoAxeViolations(view.baseElement)
  })

  it('says their check-outs are released and their matters need a new owner, each only when they have some', async () => {
    const { dialog, view } = await openDelete({ checkedOut: 2, mattersOwned: 3 })
    expect(described(dialog)).toEqual([WARNING, 'Their 2 check-outs are released. Changes not yet saved back to Healdan are lost.', 'Their 3 matters need a new owner.'])
    expect(ownerBox(dialog).getAttribute('aria-required')).toBe('true')
    await expectNoAxeViolations(view.baseElement)
    view.unmount()

    const one = (await openDelete({ checkedOut: 1, mattersOwned: 1 })).dialog
    expect(described(one)).toEqual([WARNING, 'Their 1 check-out is released. Changes not yet saved back to Healdan are lost.', 'Their 1 matter needs a new owner.'])
  })

  it('says the documents they only locked are released too, in a line of their own', async () => {
    const { dialog, view } = await openDelete({ checkedOut: 1, locked: 2 })
    expect(described(dialog)).toEqual([WARNING, 'Their 1 check-out is released. Changes not yet saved back to Healdan are lost.', 'Their 2 locked documents are released.'])
    view.unmount()

    const one = (await openDelete({ locked: 1 })).dialog
    expect(described(one)).toEqual([WARNING, 'Their 1 locked document is released.'])
  })

  it('says a provider that still lets them sign in makes them a new account, for someone who signs in through one', async () => {
    const { view } = await openPerson(helenRow.id, { 'GET /v1/admin/users/5': userOf({ ...helenRow, status: 'disabled', devices: 0 }) })
    await choose('Delete…')
    const dialog = await screen.findByRole('alertdialog', { name: 'Delete Helen Ashcombe?' })
    expect(described(dialog)).toEqual([
      "This can't be undone. Helen Ashcombe's account is removed, and the username helen is free for someone else. What they filed and did keeps their name.",
      'Helen Ashcombe signs in through Authentik. If Authentik still lets them sign in, Healdan makes them a new, empty account at their next sign-in. Remove them in Authentik first.',
    ])
    expect(within(dialog).queryByRole('combobox', { name: 'New Owner' })).toBeNull()
    await expectNoAxeViolations(view.baseElement)
  })

  it('offers Delete only once their username is typed exactly and, as they own matters, a new owner is chosen', async () => {
    const { dialog } = await openDelete({ mattersOwned: 3 })
    await userEvent.type(confirmBox(dialog), 'sally.ol')
    expect(isDisabled(deleteButton(dialog))).toBe(true)
    await userEvent.type(confirmBox(dialog), 'd ')
    expect(isDisabled(deleteButton(dialog))).toBe(true)
    await userEvent.type(confirmBox(dialog), '{Backspace}')
    // Typed, but their matters still need an owner
    expect(isDisabled(deleteButton(dialog))).toBe(true)
    await chooseSam(dialog)
    expect(ownerBox(dialog).value).toBe('Sam Okafor')
    expect(isDisabled(deleteButton(dialog))).toBe(false)
  })

  it('needs only their username when they own no matter', async () => {
    const { dialog } = await openDelete({ checkedOut: 2 })
    await userEvent.type(confirmBox(dialog), 'sally.old')
    expect(isDisabled(deleteButton(dialog))).toBe(false)
  })

  it('never offers the person being deleted as the new owner', async () => {
    const { api, dialog } = await openDelete({ mattersOwned: 1 }, {
      'GET /v1/users': {
        items: [
          { id: sallyRow.id, username: sallyRow.username, name: sallyRow.name },
          { id: 10, username: 'sam', name: 'Sam Okafor' },
        ],
        offset: 0,
        limit: 20,
        total: 2,
      },
    })
    await userEvent.type(ownerBox(dialog), 'sa')
    await pause()
    const list = await screen.findByRole('listbox')
    expect(within(list).getAllByRole('option').map((option) => option.textContent)).toEqual(['Sam Okafor sam'])
    expect(api.callsTo('GET /v1/users').at(-1)?.query).toEqual({ q: 'sa' })
  })

  it('says to type it exactly when what is typed is their username in another case', async () => {
    const { dialog } = await openDelete()
    await userEvent.type(confirmBox(dialog), 'Sally.Old')
    expect(within(dialog).getByText('Type it exactly as shown, small and capital letters included.')).toBeTruthy()
    expect(confirmBox(dialog).getAttribute('aria-invalid')).toBe('true')
    expect(isDisabled(deleteButton(dialog))).toBe(true)
    await userEvent.clear(confirmBox(dialog))
    await userEvent.type(confirmBox(dialog), 'sally.old')
    expect(within(dialog).queryByText('Type it exactly as shown, small and capital letters included.')).toBeNull()
    expect(isDisabled(deleteButton(dialog))).toBe(false)
  })

  it('holds while it is on its way, then goes to the Users list and says who was deleted, sending the new owner', async () => {
    const slow = slowAnswer<undefined>()
    let sent: unknown
    const { api, dialog, router } = await openDelete(
      { checkedOut: 2, mattersOwned: 3 },
      {
        'POST /v1/admin/users/8/delete': ({ body }: Sent) => {
          sent = body
          return slow.answered
        },
      },
    )
    await chooseSam(dialog)
    await userEvent.type(confirmBox(dialog), 'sally.old')
    await userEvent.click(deleteButton(dialog))
    await waitFor(() => expect(deleteButton(dialog).hasAttribute('data-pending')).toBe(true))
    expect(sent).toEqual({ username: 'sally.old', newOwnerId: 10 } satisfies A['UserDeletion'])
    // Held: Cancel greyed out, and Esc does nothing
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Cancel' }))).toBe(true)
    await userEvent.keyboard('{Escape}')
    expect(screen.getByRole('alertdialog', { name: 'Delete Sally Oldham?' })).toBe(dialog)
    const asked = api.callsTo('GET /v1/admin/users/8').length
    await act(async () => slow.answer(undefined))
    await waitFor(() => expect(router.state.location.pathname).toBe('/users'))
    expect(await screen.findByText('Deleted Sally Oldham')).toBeTruthy()
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Users' })).toBeTruthy()
    // The toast is an alertdialog too
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: 'Delete Sally Oldham?' })).toBeNull())
    // Their page is forgotten, not asked for again
    expect(api.callsTo('GET /v1/admin/users/8')).toHaveLength(asked)
  })

  it('sends no new owner for someone who owns no matter', async () => {
    let sent: unknown
    const { dialog, router } = await openDelete({}, {
      'POST /v1/admin/users/8/delete': ({ body }: Sent) => {
        sent = body
        return undefined
      },
    })
    await userEvent.type(confirmBox(dialog), 'sally.old{Enter}')
    await waitFor(() => expect(router.state.location.pathname).toBe('/users'))
    expect(sent).toEqual({ username: 'sally.old' } satisfies A['UserDeletion'])
  })

  it("says a field the server refuses beside it, in the catalogue's words", async () => {
    const { dialog } = await openDelete(
      { mattersOwned: 3 },
      {
        'POST /v1/admin/users/8/delete': new ApiError(422, 'validation', 'x', {
          status: 422,
          code: 'validation',
          fields: [
            { field: 'username', code: 'invalid' },
            { field: 'newOwnerId', code: 'invalid' },
          ],
        }),
      },
    )
    await chooseSam(dialog)
    await userEvent.type(confirmBox(dialog), 'sally.old')
    await userEvent.click(deleteButton(dialog))
    expect(await within(dialog).findByText("That isn't their username. Type it exactly as shown.")).toBeTruthy()
    expect(within(dialog).getByText('Choose someone who can sign in, other than Sally Oldham.')).toBeTruthy()
    expect(confirmBox(dialog).getAttribute('aria-invalid')).toBe('true')
    expect(ownerBox(dialog).getAttribute('aria-invalid')).toBe('true')
    // Nothing else is said above the buttons
    expect(within(dialog).queryByRole('alert')).toBeNull()
    expect(screen.getByRole('alertdialog', { name: 'Delete Sally Oldham?' })).toBe(dialog)
  })

  it('asks for a new owner when the server says they own a matter the page didn\'t know of, and reads their page again', async () => {
    const sent: unknown[] = []
    const { api, dialog } = await openDelete({}, {
      'POST /v1/admin/users/8/delete': ({ body }: Sent) => {
        sent.push(body)
        if (sent.length === 1) throw new ApiError(422, 'validation', 'x', { status: 422, code: 'validation', fields: [{ field: 'newOwnerId', code: 'required' }] })
        return undefined
      },
    })
    const asked = api.callsTo('GET /v1/admin/users/8').length
    await userEvent.type(confirmBox(dialog), 'sally.old')
    await userEvent.click(deleteButton(dialog))
    const owner = await within(dialog).findByRole('combobox', { name: 'New Owner' })
    expect(owner.getAttribute('aria-invalid')).toBe('true')
    expect(described(dialog)).toContain('Their 1 matter needs a new owner.')
    // Said beside the field, not above the buttons
    expect(within(dialog).queryByRole('alert')).toBeNull()
    expect(isDisabled(deleteButton(dialog))).toBe(true)
    await waitFor(() => expect(api.callsTo('GET /v1/admin/users/8').length).toBeGreaterThan(asked))
    await chooseSam(dialog)
    await userEvent.click(deleteButton(dialog))
    await waitFor(() => expect(sent).toHaveLength(2))
    expect(sent[1]).toEqual({ username: 'sally.old', newOwnerId: 10 } satisfies A['UserDeletion'])
  })

  it("keeps the dialog open with the rule's sentence, and what was typed and chosen, when it's refused", async () => {
    const { dialog } = await openDelete({ mattersOwned: 3 }, { 'POST /v1/admin/users/8/delete': problem(409, 'refused', 'Disable this person before deleting them.') })
    await chooseSam(dialog)
    await userEvent.type(confirmBox(dialog), 'sally.old')
    await userEvent.click(deleteButton(dialog))
    expect((await within(dialog).findByRole('alert')).textContent).toBe('Disable this person before deleting them.')
    expect(screen.getByRole('alertdialog', { name: 'Delete Sally Oldham?' })).toBe(dialog)
    expect(confirmBox(dialog).value).toBe('sally.old')
    expect(ownerBox(dialog).value).toBe('Sam Okafor')
    expect(isDisabled(deleteButton(dialog))).toBe(false)
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Cancel' }))).toBe(false)
  })
})

describe("A person's Activity", () => {
  const ZONE = Intl.DateTimeFormat().resolvedOptions().timeZone
  const asked = (api: FakeApi) => api.callsTo('GET /v1/admin/audit').map((call) => call.query)
  const audit: Routes = { 'GET /v1/admin/audit': ({ query }: { query?: Record<string, unknown> }) => auditTrail(query) }

  it('is the Audit Trail with the person fixed, in a tab beside their Overview, the tab in the address, with no export', async () => {
    const { api, router, view } = await openPerson(priyaRow.id, audit)
    const tabs = within(main()).getByRole('tablist', { name: 'Sections' })
    expect(within(tabs).getAllByRole('tab').map((tab) => [tab.textContent, tab.getAttribute('aria-selected')])).toEqual([
      ['Overview', 'true'],
      ['Activity', 'false'],
    ])
    expect(asked(api)).toEqual([])
    await userEvent.click(within(tabs).getByRole('tab', { name: 'Activity' }))
    await waitFor(() => expect(router.state.location.search).toEqual({ tab: 'activity' }))
    const panel = within(main()).getByRole('tabpanel', { name: 'Activity' })
    const list = await within(panel).findByRole('grid', { name: 'Activity of Priya Nair' })
    await waitFor(() => expect(within(list).getAllByRole('row').length).toBeGreaterThan(1))
    expect(asked(api)).toEqual([{ userId: priyaRow.id, zone: ZONE, limit: AUDIT_PAGE_SIZE }])
    const kinds = within(panel).getByRole('group', { name: 'Kind' })
    expect(within(kinds).getAllByRole('checkbox').map((box) => box.closest('label')?.textContent)).toEqual(['Sign-In', 'Document', 'Folder', 'User', 'Administration'])
    expect(within(panel).queryByRole('combobox')).toBeNull()
    expect(within(panel).queryByRole('link', { name: 'Export CSV' })).toBeNull()
    expect(within(panel).getByRole('link', { name: 'Open in the Audit Trail' }).getAttribute('href')).toBe(`/admin/audit?user=${priyaRow.id}`)
    await expectNoAxeViolations(view.container)

    await userEvent.click(within(kinds).getByRole('checkbox', { name: 'Sign-In' }))
    await waitFor(() => expect(asked(api).at(-1)).toEqual({ userId: priyaRow.id, kind: ['sign-in'], zone: ZONE, limit: AUDIT_PAGE_SIZE }))

    await userEvent.click(within(tabs).getByRole('tab', { name: 'Overview' }))
    await waitFor(() => expect(router.state.location.search).toEqual({}))
    expect(within(main()).getByRole('region', { name: 'Details' })).toBeTruthy()
  })

  it('asks the list again after a change made on the page, as the change is recorded', async () => {
    const { api } = await renderApp(`/users/${priyaRow.id}?tab=activity`, {
      ...peopleRoutes(),
      ...audit,
      'POST /v1/admin/users/7/disable': () => userOf({ ...priyaRow, status: 'disabled', devices: 0 }),
    })
    await within(main()).findByRole('grid', { name: 'Activity of Priya Nair' })
    await waitFor(() => expect(asked(api)).toHaveLength(1))
    await choose('Disable')
    await userEvent.click(within(await screen.findByRole('alertdialog', { name: 'Disable Priya Nair?' })).getByRole('button', { name: 'Disable' }))
    await waitFor(() => expect(asked(api)).toHaveLength(2))
    expect(asked(api).at(-1)).toEqual({ userId: priyaRow.id, zone: ZONE, limit: AUDIT_PAGE_SIZE })
  })

  it('asks the list again with Refresh, which holds while it reads and keeps the focus', async () => {
    const { api } = await renderApp(`/users/${priyaRow.id}?tab=activity`, { ...peopleRoutes(), ...audit })
    const panel = await within(main()).findByRole('tabpanel', { name: 'Activity' })
    await within(panel).findByRole('grid', { name: 'Activity of Priya Nair' })
    await waitFor(() => expect(asked(api)).toHaveLength(1))
    const refresh = within(panel).getByRole('button', { name: 'Refresh' })
    await userEvent.click(refresh)
    await waitFor(() => expect(asked(api)).toHaveLength(2))
    await waitFor(() => expect(refresh.hasAttribute('data-pending')).toBe(false))
    expect(document.activeElement).toBe(refresh)
  })

  it('opens at Activity when the address names it', async () => {
    await renderApp(`/users/${priyaRow.id}?tab=activity`, { ...peopleRoutes(), ...audit })
    expect(await within(main()).findByRole('grid', { name: 'Activity of Priya Nair' })).toBeTruthy()
    expect(within(main()).getByRole('tab', { name: 'Activity' }).getAttribute('aria-selected')).toBe('true')
  })

  it('opens at the Overview for a tab it doesn\'t know', async () => {
    await renderApp(`/users/${priyaRow.id}?tab=devices`, { ...peopleRoutes(), ...audit })
    await within(main()).findByRole('heading', { level: 1 })
    expect(within(main()).getByRole('tab', { name: 'Overview' }).getAttribute('aria-selected')).toBe('true')
  })

  it("keeps their groups' unsaved change through a change of tab, asking nothing", async () => {
    const { router } = await openPerson(priyaRow.id, audit)
    await userEvent.click(within(main()).getByRole('button', { name: 'Remove Trainees' }))
    expect(groupsOf('Priya Nair').map((item) => item.textContent)).toEqual(['EveryoneEveryone but a read-only account is in Everyone.'])
    await userEvent.click(within(main()).getByRole('tab', { name: 'Activity' }))
    await waitFor(() => expect(router.state.location.search).toEqual({ tab: 'activity' }))
    expect(screen.queryByRole('alertdialog')).toBeNull()
    await userEvent.click(within(main()).getByRole('tab', { name: 'Overview' }))
    expect(groupsOf('Priya Nair').map((item) => item.textContent)).toEqual(['EveryoneEveryone but a read-only account is in Everyone.'])
    expect(screen.queryByRole('alertdialog')).toBeNull()
  })
})
