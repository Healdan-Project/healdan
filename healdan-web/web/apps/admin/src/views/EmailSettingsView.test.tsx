// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { charterAccess, emailSaved, emailSentFolder, emailSettings, emailSettingsKept, problem, reindexRoutes, settingsRoutes, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

type A = adminComponents['schemas']
type Sent = { body?: unknown }

// axe runs once for each state drawn. jsdom draws no colours, so the two themes' colours aren't checked here: every colour
// is a token, which test/colours.test.ts checks on each surface of both themes, and the phase's browser spec runs axe in
// the light theme and the dark one.

const main = () => screen.getByRole('main')
const field = (name: string) => within(main()).getByRole('textbox', { name }) as HTMLInputElement
const select = (name: string) => within(main()).getByRole('combobox', { name }) as HTMLSelectElement
const secret = (name: string) => within(main()).getByLabelText(name, { selector: 'input' }) as HTMLInputElement
const button = (name: string) => within(main()).getByRole('button', { name })
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null
const described = (element: HTMLElement) =>
  (element.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .filter(Boolean)
    .map((id) => document.getElementById(id)?.textContent)
    .join(' ')

const SET_UP = 'Outgoing email is set up. Healdan uses it for temporary passwords, Forgot Your Password? and the admin sign-in alert.'
const NOT_SET_UP = "Outgoing email isn't set up, so Healdan can't send temporary passwords, Forgot Your Password? or the admin sign-in alert. Save a mail server and a From address."

async function openEmail(routes: Routes = {}) {
  const rendered = await renderApp('/settings/email', { ...settingsRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1, name: 'Email' })
  await within(main()).findByRole('textbox', { name: 'Server' })
  return rendered
}

/** PUT /settings/email answered as the fake does, over what's stored, and what was sent */
function saving(stored: A['EmailSettings'] = emailSettings) {
  const sent: A['EmailSettingsChange'][] = []
  const route = ({ body }: Sent) => {
    const change = body as A['EmailSettingsChange']
    sent.push(change)
    return emailSaved(stored, change)
  }
  return { sent, route }
}

describe('Settings > Email', () => {
  it('opens at /admin/settings/email: set up, the mail server, its password only as set, and the From address', async () => {
    const { view } = await openEmail()
    expect(within(main()).getByText('Set Up')).toBeTruthy()
    expect(main().textContent).toContain(SET_UP)
    expect(within(main()).getAllByRole('heading', { level: 2 }).map((one) => one.textContent)).toEqual(['Mail Server', 'What People See', 'Copies of Sent Email', 'Send Test Email'])
    expect(select('Kind').value).toBe('smtp')
    expect(field('Server').value).toBe('smtp.ashcombe-reeve.example')
    expect(field('Port').value).toBe('587')
    expect(select('Security').value).toBe('starttls')
    expect(field('Username').value).toBe('healdan@ashcombe-reeve.example')
    expect(secret('Password').value).toBe('')
    expect(secret('Password').type).toBe('password')
    expect(described(secret('Password'))).toBe('Set. Leave empty to keep it.')
    expect(field('From Address').value).toBe('healdan@ashcombe-reeve.example')
    // No Microsoft 365 field for SMTP
    expect(within(main()).queryByRole('textbox', { name: 'Client ID' })).toBeNull()
    await expectNoAxeViolations(view.container)
  })

  it("says when outgoing email isn't set up, and a password that isn't", async () => {
    const { view } = await openEmail({ 'GET /v1/admin/settings/email': { ...emailSettings, host: 'localhost', hasPassword: false, setUp: false } satisfies A['EmailSettings'] })
    expect(within(main()).getByText('Not Set Up')).toBeTruthy()
    expect(main().textContent).toContain(NOT_SET_UP)
    expect(described(secret('Password'))).toBe('Not set.')
    await expectNoAxeViolations(view.container)
  })

  it('swaps the password for a client ID, client secret and tenant for Microsoft 365', async () => {
    const { view } = await openEmail()
    await userEvent.selectOptions(select('Kind'), 'microsoft365')
    expect(within(main()).queryByLabelText('Password', { selector: 'input' })).toBeNull()
    expect(field('Client ID').value).toBe('')
    expect(described(secret('Client Secret'))).toContain('Not set.')
    expect(field('Tenant').value).toBe('')
    expect(described(field('Username'))).toContain('The mailbox Healdan sends from.')
    await expectNoAxeViolations(view.container)
    await userEvent.selectOptions(select('Kind'), 'smtp')
    expect(secret('Password')).toBeTruthy()
    expect(within(main()).queryByRole('textbox', { name: 'Client ID' })).toBeNull()
  })

  it('sends the page without what it only shows, a secret only when typed, then forgets the secret', async () => {
    const put = saving()
    const { api } = await openEmail({ 'PUT /v1/admin/settings/email': put.route })
    await userEvent.clear(field('Port'))
    await userEvent.type(field('Port'), '465')
    await userEvent.selectOptions(select('Security'), 'ssl')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]).toEqual({
      kind: 'smtp',
      host: 'smtp.ashcombe-reeve.example',
      port: 465,
      security: 'ssl',
      username: 'healdan@ashcombe-reeve.example',
      sender: 'healdan@ashcombe-reeve.example',
      clientId: '',
      clientTenant: '',
      sentFolderId: 0,
      sentFoldering: 'day',
    } satisfies A['EmailSettingsChange'])
    await waitFor(() => expect(isDisabled(button('Save'))).toBe(true))
    await userEvent.type(secret('Password'), 'n3w-pa55')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(put.sent).toHaveLength(2))
    expect(put.sent[1]!.password).toBe('n3w-pa55')
    expect(put.sent[1]).not.toHaveProperty('clientSecret')
    await waitFor(() => expect(secret('Password').value).toBe(''))
    // Nothing the app asks for again carries it
    expect(JSON.stringify(api.calls.filter((call) => call.method === 'GET'))).not.toContain('n3w-pa55')
  })

  it("sends a client secret typed for Microsoft 365, and says before Save what it needs", async () => {
    const put = saving()
    await openEmail({ 'PUT /v1/admin/settings/email': put.route })
    await userEvent.selectOptions(select('Kind'), 'microsoft365')
    expect(described(field('Client ID'))).toContain('This needs a value.')
    expect(described(secret('Client Secret'))).toContain('This needs a value.')
    expect(described(field('Tenant'))).toContain('This needs a value.')
    expect(isDisabled(button('Save'))).toBe(true)
    await userEvent.type(field('Client ID'), 'app-1')
    await userEvent.type(secret('Client Secret'), 's3cret')
    await userEvent.type(field('Tenant'), 'firm.onmicrosoft.com')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]).toMatchObject({ kind: 'microsoft365', clientId: 'app-1', clientSecret: 's3cret', clientTenant: 'firm.onmicrosoft.com' })
    expect(put.sent[0]).not.toHaveProperty('password')
  })

  it('needs a From address before Save, as the server does', async () => {
    await openEmail()
    await userEvent.clear(field('From Address'))
    expect(described(field('From Address'))).toContain('This needs a value.')
    expect(isDisabled(button('Save'))).toBe(true)
  })

  it("takes a tenant of letters, digits, dots and hyphens only, as Microsoft's address carries it", async () => {
    await openEmail()
    await userEvent.selectOptions(select('Kind'), 'microsoft365')
    await userEvent.type(field('Client ID'), 'app-1')
    await userEvent.type(secret('Client Secret'), 's3cret')
    await userEvent.type(field('Tenant'), 'contoso/../common')
    expect(described(field('Tenant'))).toContain("Write the tenant's ID or its domain, such as contoso.onmicrosoft.com, with only letters, digits, dots and hyphens.")
    expect(isDisabled(button('Save'))).toBe(true)
    await userEvent.clear(field('Tenant'))
    await userEvent.type(field('Tenant'), ' contoso.onmicrosoft.com ')
    expect(described(field('Tenant'))).not.toContain('Write')
    expect(isDisabled(button('Save'))).toBe(false)
  })

  it('greys Send Test Email while a change is unsaved, and says why', async () => {
    await openEmail()
    expect(isDisabled(button('Send Test Email'))).toBe(false)
    expect(main().textContent).toContain('To your own address, alex@example.test, with the saved settings.')
    await userEvent.type(field('Server'), 'x')
    expect(isDisabled(button('Send Test Email'))).toBe(true)
    expect(described(button('Send Test Email'))).toBe('Save or discard the changes first: Send Test Email uses the saved settings.')
    await userEvent.click(button('Discard'))
    expect(isDisabled(button('Send Test Email'))).toBe(false)
  })

  it('sends a test email and says it went', async () => {
    const { api, view } = await openEmail()
    await userEvent.click(button('Send Test Email'))
    expect(await within(main()).findByText('Sent a test email to alex@example.test. Check that it arrived.')).toBeTruthy()
    expect(api.callsTo('POST /v1/admin/settings/email/test')).toHaveLength(1)
    await expectNoAxeViolations(view.container)
  })

  it('says what the mail server answered when it refused the test email', async () => {
    const { view } = await openEmail({
      'POST /v1/admin/settings/email/test': { to: 'alex@example.test', sent: false, answer: '535 5.7.8 Authentication failed for [hidden]' } satisfies A['TestEmail'],
    })
    await userEvent.click(button('Send Test Email'))
    expect(await within(main()).findByText("The test email to alex@example.test wasn't sent. What the mail server answered:")).toBeTruthy()
    expect(within(main()).getByText('535 5.7.8 Authentication failed for [hidden]')).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })

  it("says outgoing email isn't set up when the server refuses the test for it", async () => {
    await openEmail({ 'POST /v1/admin/settings/email/test': problem(409, 'email-not-set-up') })
    await userEvent.click(button('Send Test Email'))
    expect((await within(main()).findByRole('alert')).textContent).toBe("Outgoing email isn't set up yet. Save a mail server and a From address first.")
  })
})

describe('Settings > Email: Copies of Sent Email', () => {
  const section = () => within(main()).getByRole('region', { name: 'Copies of Sent Email' })
  const keptIn = () => within(section()).getByRole('group', { name: 'Keep a Copy In' })
  const shownFolder = () => keptIn().querySelector('[data-sent-folder]')?.textContent
  const dialog = () => screen.getByRole('dialog', { name: 'Choose a Folder for Sent Email' })
  const options = () => within(within(dialog()).getByRole('listbox')).getAllByRole('option')
  const option = (name: RegExp | string) => within(within(dialog()).getByRole('listbox')).getByRole('option', { name })
  const CHARTER = '1001.1 – Charter Dispute – MV Northern Star'
  // Who can use each folder of 1001.1's workspace, which the page reads for a folder picked and not saved yet
  const accessRoutes: Routes = {
    'GET /v1/admin/folders/*/access': ({ params }: { params: string[] }) => charterAccess[Number(params[0])] ?? problem(404, 'not-found'),
  }

  it('shows the folder copies are kept in, how they are filed, and who can open them', async () => {
    const { view } = await openEmail({ 'GET /v1/admin/settings/email': emailSettingsKept })
    expect(shownFolder()).toBe(`${CHARTER} › Correspondence`)
    expect(within(keptIn()).getByRole('button', { name: 'Choose…' })).toBeTruthy()
    expect(within(keptIn()).getByRole('button', { name: 'Stop Keeping' })).toBeTruthy()
    expect(select('File Copies By').value).toBe('month')
    expect(described(select('File Copies By'))).toBe('In a folder for each month inside it, such as 2026 › 12.')
    const readers = within(section()).getByRole('group', { name: 'Who Can Open Them' })
    expect(within(readers).getAllByRole('listitem').map((one) => one.textContent)).toEqual(['Everyone', 'Partners', 'Tom Reeve'])
    expect(within(readers).getByRole('link', { name: 'Change Who Can Open It…' }).getAttribute('href')).toBe('/admin/matters/11?tab=workspace')
    expect(section().textContent).toContain('but never a temporary password or a link to choose one.')
    // The Classic Interface's email that holds a password is kept, and the note says so
    expect(section().textContent).toContain("The Classic Interface's Notify credentials email, which holds a password, is kept")
    expect(section().textContent).not.toContain('so no copy is being kept')
    await expectNoAxeViolations(view.container)
  })

  it('says no copy is kept, offering Choose… alone, and still the note, whether or not email is set up', async () => {
    const { view } = await openEmail({ 'GET /v1/admin/settings/email': { ...emailSettings, host: 'localhost', setUp: false } satisfies A['EmailSettings'] })
    expect(shownFolder()).toBe('No copy is kept')
    expect(within(keptIn()).queryByRole('button', { name: 'Stop Keeping' })).toBeNull()
    expect(within(main()).queryByRole('combobox', { name: 'File Copies By' })).toBeNull()
    expect(within(section()).queryByRole('group', { name: 'Who Can Open Them' })).toBeNull()
    expect(section().textContent).toContain('Anyone who can open the folder can read the copies.')
    await expectNoAxeViolations(view.container)
  })

  it('says why no copy is kept when the folder is in the Trash, gone, or no longer inside a matter', async () => {
    const states: [A['SentEmailFolder'], string, string][] = [
      [emailSentFolder(111, { state: 'deleted', matter: null, readers: [] }), 'Correspondence (in the Trash)', 'Correspondence is in the Trash, so no copy is being kept. Restore it from the Trash, or choose another folder.'],
      [emailSentFolder(111, { state: 'missing', name: '', path: '', matter: null, readers: [] }), 'A folder that no longer exists', 'The folder copies were kept in no longer exists, so no copy is being kept. Choose another folder.'],
      [emailSentFolder(111, { state: 'misplaced', path: 'Correspondence', readers: [] }), `${CHARTER} › Correspondence`, 'Correspondence is no longer a folder inside a matter, so no copy is being kept. Choose another folder.'],
    ]
    for (const [folder, shown, warning] of states) {
      const { view } = await openEmail({ 'GET /v1/admin/settings/email': { ...emailSettingsKept, sentFolder: folder } })
      expect(shownFolder()).toBe(shown)
      expect(section().textContent).toContain(warning)
      // Who can open a folder no copy goes to isn't shown
      expect(within(section()).queryByRole('group', { name: 'Who Can Open Them' })).toBeNull()
      await expectNoAxeViolations(view.container)
      view.unmount()
    }
  })

  it('Choose… finds a matter, then one of its folders, says who can open it, and Save sends it', async () => {
    const put = saving()
    const { view } = await openEmail({ ...reindexRoutes(), ...accessRoutes, 'PUT /v1/admin/settings/email': put.route })
    await userEvent.click(within(keptIn()).getByRole('button', { name: 'Choose…' }))
    await waitFor(() => expect(options()).toHaveLength(3))
    const choose = within(dialog()).getByRole('button', { name: 'Choose This Folder' })
    expect(isDisabled(choose)).toBe(true)
    await userEvent.click(option(/^1001\.1/))
    await within(dialog()).findByRole('textbox', { name: 'Folder' })
    expect(within(dialog()).getByText('Copies go in the folder you pick, or in folders made inside it.')).toBeTruthy()
    // Only the folders below the matter's own, and no search folder, as copies can be filed only there
    expect(options().map((one) => one.textContent)).toEqual(['Correspondence', 'Drafts', 'Evidence', 'Pleadings', 'Privileged', "Counsel's Advice"])
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(option("Counsel's Advice"))
    await userEvent.click(within(dialog()).getByRole('button', { name: 'Choose This Folder' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(shownFolder()).toBe(`${CHARTER} › Privileged › Counsel's Advice`)
    // Who can open it is said before Save, from the folder's permissions: Counsel's Advice follows Privileged
    const readers = () => within(section()).getByRole('group', { name: 'Who Can Open Them' })
    await waitFor(() => expect(within(readers()).getAllByRole('listitem').map((one) => one.textContent)).toEqual(['Partners', 'Tom Reeve']))
    expect(select('File Copies By').value).toBe('day')
    // Nothing is sent until Save
    expect(put.sent).toHaveLength(0)
    await userEvent.click(button('Save'))
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]).toMatchObject({ sentFolderId: 116, sentFoldering: 'day' })
    // Saved, the page shows the folder as the server names it, and who can open it
    await waitFor(() => expect(within(section()).getByRole('group', { name: 'Who Can Open Them' }).textContent).toContain('Everyone'))
    expect(shownFolder()).toBe(`${CHARTER} › Privileged › Counsel's Advice`)
  })

  it("Choose… opens on the stored folder's matter, with the folder chosen, and Cancel changes nothing", async () => {
    await openEmail({ ...reindexRoutes(), 'GET /v1/admin/settings/email': emailSettingsKept })
    await userEvent.click(within(keptIn()).getByRole('button', { name: 'Choose…' }))
    expect(await within(dialog()).findByText(`Matter: ${CHARTER}`)).toBeTruthy()
    await waitFor(() => expect(options().filter((one) => one.getAttribute('aria-selected') === 'true').map((one) => one.textContent)).toEqual(['Correspondence']))
    expect(isDisabled(within(dialog()).getByRole('button', { name: 'Choose This Folder' }))).toBe(false)
    await userEvent.click(within(dialog()).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(shownFolder()).toBe(`${CHARTER} › Correspondence`)
    expect(isDisabled(button('Save'))).toBe(true)
  })

  it('Stop Keeping sends no folder', async () => {
    const put = saving(emailSettingsKept)
    await openEmail({ 'GET /v1/admin/settings/email': emailSettingsKept, 'PUT /v1/admin/settings/email': put.route })
    await userEvent.click(within(keptIn()).getByRole('button', { name: 'Stop Keeping' }))
    expect(shownFolder()).toBe('No copy is kept')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]).toMatchObject({ sentFolderId: 0, sentFoldering: 'month' })
    await waitFor(() => expect(within(keptIn()).queryByRole('button', { name: 'Stop Keeping' })).toBeNull())
  })

  it('sends File Copies By, with the folder as stored', async () => {
    const put = saving(emailSettingsKept)
    await openEmail({ 'GET /v1/admin/settings/email': emailSettingsKept, 'PUT /v1/admin/settings/email': put.route })
    await userEvent.selectOptions(select('File Copies By'), 'year')
    expect(described(select('File Copies By'))).toBe('In a folder for each year inside it, such as 2026.')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]).toMatchObject({ sentFolderId: 111, sentFoldering: 'year' })
  })

  it("says above Save the rule's sentence the server refused the folder with, what was picked kept", async () => {
    const sentence = "Copies of sent email can't go at the top of a matter. Choose one of its folders."
    await openEmail({
      ...reindexRoutes(),
      ...accessRoutes,
      'GET /v1/admin/settings/email': emailSettingsKept,
      'PUT /v1/admin/settings/email': () => problem(409, 'refused', sentence),
    })
    await userEvent.click(within(keptIn()).getByRole('button', { name: 'Stop Keeping' }))
    await userEvent.click(within(keptIn()).getByRole('button', { name: 'Choose…' }))
    await waitFor(() => expect(options()).toHaveLength(3))
    await userEvent.click(option(/^1001\.1/))
    await within(dialog()).findByRole('textbox', { name: 'Folder' })
    await userEvent.click(option('Evidence'))
    await userEvent.click(within(dialog()).getByRole('button', { name: 'Choose This Folder' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await userEvent.click(button('Save'))
    expect(await within(main()).findByText(sentence)).toBeTruthy()
    expect(shownFolder()).toBe(`${CHARTER} › Evidence`)
  })

  it("says it couldn't read who can open a folder picked, and offers no list", async () => {
    await openEmail({ ...reindexRoutes(), 'GET /v1/admin/folders/*/access': () => problem(500, 'internal') })
    await userEvent.click(within(keptIn()).getByRole('button', { name: 'Choose…' }))
    await waitFor(() => expect(options()).toHaveLength(3))
    await userEvent.click(option(/^1001\.1/))
    await within(dialog()).findByRole('textbox', { name: 'Folder' })
    await userEvent.click(option('Evidence'))
    await userEvent.click(within(dialog()).getByRole('button', { name: 'Choose This Folder' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    const readers = within(section()).getByRole('group', { name: 'Who Can Open Them' })
    await waitFor(() => expect(readers.textContent).toBe("Who can open it couldn't be read."))
    expect(within(readers).queryByRole('listitem')).toBeNull()
  })

  it('names two readers who share a name apart', async () => {
    const twins = emailSentFolder(111, { readers: [{ name: 'Jo Smith', person: true }, { name: 'Jo Smith', person: true }] })
    await openEmail({ 'GET /v1/admin/settings/email': { ...emailSettingsKept, sentFolder: twins } })
    const readers = within(section()).getByRole('group', { name: 'Who Can Open Them' })
    expect(within(readers).getAllByRole('listitem').map((one) => one.textContent)).toEqual(['Jo Smith', 'Jo Smith'])
  })
})
