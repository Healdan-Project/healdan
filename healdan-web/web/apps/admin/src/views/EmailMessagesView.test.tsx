// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { SANDBOXED_POLICY } from '@healdan/ui'
import { expectNoAxeViolations } from '../test/axe'
import { emailMessage, emailMessagePreview, emailMessageRoutes, problem, settingsFieldProblem, settingsRoutes, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { slowAnswer } from '../test/slowAnswer'

type A = adminComponents['schemas']

// axe runs once for each state drawn, as on the Email page (EmailSettingsView.test.tsx says why colours aren't checked here).

const BASE = '/v1/admin/settings/email/messages'
const RESET_BODY = '<p>Hello $user.fullName,</p>\n<p><a href="$url">Choose a new password</a></p>'

const main = () => screen.getByRole('main')
const list = () => within(main()).getByRole('navigation', { name: 'Email Messages' })
const item = (name: RegExp | string) => within(list()).getByRole('link', { name })
const field = (name: 'Subject' | 'Body') => within(main()).getByRole('textbox', { name }) as HTMLInputElement | HTMLTextAreaElement
const button = (name: string) => within(main()).getByRole('button', { name })
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null
const described = (element: HTMLElement) =>
  (element.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .filter(Boolean)
    .map((id) => document.getElementById(id)?.textContent)
    .join(' ')
const frame = () => within(main()).getByTitle('Message Preview') as HTMLIFrameElement
const previewSubject = () => main().querySelector('[data-preview-subject]')?.textContent
const previewIsStale = () => frame().closest('[data-stale]') !== null

/** Opens Messages at a message, or at the list for its first, and waits for the editor */
async function openMessages(key?: string, routes: Routes = {}) {
  const rendered = await renderApp(key === undefined ? '/settings/email/messages' : `/settings/email/messages/${key}`, { ...settingsRoutes(), ...emailMessageRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1, name: 'Messages' })
  await within(main()).findByRole('textbox', { name: 'Subject' })
  return rendered
}

describe('Settings > Email > Messages', () => {
  it('is reached from Email, whose page links to it', async () => {
    const { router } = await renderApp('/settings/email', { ...settingsRoutes(), ...emailMessageRoutes() })
    await userEvent.click(await within(main()).findByRole('link', { name: 'Messages' }))
    await within(main()).findByRole('heading', { level: 1, name: 'Messages' })
    await waitFor(() => expect(router.state.location.pathname).toBe('/settings/email/messages/temporary-password'))
    // Email stays the left pane's entry
    expect(document.querySelector('nav:not([aria-label="Breadcrumb"]) a[href="/admin/settings/email"]')?.getAttribute('aria-current')).toBe('page')
  })

  it('lists the messages as links, the edited ones marked, and shows the first, its key in the address', async () => {
    const { view, router } = await openMessages()
    expect(within(list()).getAllByRole('link').map((one) => one.textContent)).toEqual(['Temporary password', 'Reset linkEdited', 'Emergency sign-in', 'Sign-ins blocked', 'New device', 'Job report'])
    expect(item(/^Reset link/).getAttribute('href')).toBe('/admin/settings/email/messages/reset-link')
    await waitFor(() => expect(router.state.location.pathname).toBe('/settings/email/messages/temporary-password'))
    expect(item('Temporary password').getAttribute('aria-current')).toBe('page')
    expect(item(/^Reset link/).getAttribute('aria-current')).toBeNull()
    // Settings > Email > Messages, Email a link back
    const crumbs = screen.getByRole('navigation', { name: 'Breadcrumb' })
    expect(within(crumbs).getAllByRole('listitem').map((one) => one.textContent)).toEqual(['Settings', 'Email', 'Messages'])
    expect(within(crumbs).getByRole('link', { name: 'Email' }).getAttribute('href')).toBe('/admin/settings/email')
    expect(main().textContent).toContain("A message's text is HTML. It can use the values listed under it, $I18N.get('key') for one of LogicalDOC's translated phrases, and #if(...) ... #end.")
    expect(main().textContent).toContain("Anything else is refused when you save. LogicalDOC's phrases and dates are written in each person's language; your own words go as you type them, so give a message text in another language under Language.")
    // The first message's editor
    expect(within(main()).getByRole('heading', { level: 2, name: 'Temporary password' })).toBeTruthy()
    expect(main().textContent).toContain('Sent to a person when an administrator gives them a temporary password.')
    expect(field('Subject').value).toBe('Your Healdan password')
    expect(field('Body').value).toBe('<p>Hello $user.fullName,</p>\n<p>An administrator set a password for you.</p>')
    expect(described(field('Subject'))).toBe('21 of 1,000')
    expect(described(field('Body'))).toBe('76 of 4,000')
    expect(isDisabled(button('Save'))).toBe(true)
    // Not edited, so nothing to restore
    expect(within(main()).queryByRole('button', { name: 'Restore Default' })).toBeNull()
    await expectNoAxeViolations(view.container)
  })

  it('loads the message chosen from the list, and the one the address names', async () => {
    const { api, router } = await openMessages()
    await userEvent.click(item(/^Reset link/))
    await within(main()).findByRole('heading', { level: 2, name: 'Reset link' })
    expect(router.state.location.pathname).toBe('/settings/email/messages/reset-link')
    expect(api.callsTo(`GET ${BASE}/reset-link`)).toHaveLength(1)
    expect(field('Subject').value).toBe('Reset your Healdan password')
    expect(item(/^Reset link/).getAttribute('aria-current')).toBe('page')
    expect(button('Restore Default')).toBeTruthy()
  })

  it('says a key no message has is not found, the list still there', async () => {
    await renderApp('/settings/email/messages/no-such', { ...settingsRoutes(), ...emailMessageRoutes() })
    await within(main()).findByRole('navigation', { name: 'Email Messages' })
    await within(main()).findByRole('button', { name: 'Try Again' })
    expect(within(main()).queryByRole('textbox', { name: 'Subject' })).toBeNull()
    expect(within(list()).getAllByRole('link')).toHaveLength(6)
  })

  it('shows the stored preview in a frame with an empty sandbox, under a policy that loads nothing', async () => {
    const stored = emailMessage('reset-link', { body: '<p>Hello $user.fullName</p><script>alert(1)</script><img src="https://example.test/x.png">' })
    await openMessages('reset-link', { [`GET ${BASE}/reset-link`]: stored })
    expect(previewSubject()).toBe('Choose a new password')
    expect(frame().tagName).toBe('IFRAME')
    expect(frame().getAttribute('sandbox')).toBe('')
    expect(frame().hasAttribute('src')).toBe(false)
    const page = frame().getAttribute('srcdoc')!
    expect(SANDBOXED_POLICY).toBe("default-src 'none'; style-src 'unsafe-inline'")
    expect(page).toContain(`<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'">`)
    expect(page).toContain('<p>Hello Helen Ashcombe</p><script>alert(1)</script>')
    expect(page.indexOf('Content-Security-Policy')).toBeLessThan(page.indexOf('<script>'))
    // Nothing of the message is an element of the app's own page
    expect(main().querySelector('script, img')).toBeNull()
    expect(previewIsStale()).toBe(false)
  })

  it("puts a value at the body's end until a field has had the focus, then where the cursor is, the focus kept there", async () => {
    await openMessages('reset-link')
    const values = within(main()).getByRole('group', { name: 'Values This Message Can Use' })
    expect(within(values).getAllByRole('button').map((one) => one.textContent)).toEqual(['$user.fullName', '$url', '$DateTool.formatDate($date)'])
    expect(described(within(values).getByRole('button', { name: '$url' }))).toBe('The link to choose a password')
    await userEvent.click(within(values).getByRole('button', { name: '$url' }))
    expect(field('Body').value).toBe(`${RESET_BODY}$url`)
    expect(document.activeElement).toBe(field('Body'))
    expect(field('Body').selectionStart).toBe(RESET_BODY.length + 4)

    // Where the cursor is in the body, over what's selected there
    field('Body').setSelectionRange(3, 9)
    await userEvent.click(within(values).getByRole('button', { name: '$user.fullName' }))
    expect(field('Body').value).toBe(`<p>$user.fullName${RESET_BODY.slice(9)}$url`)
    expect(document.activeElement).toBe(field('Body'))
    expect(field('Body').selectionStart).toBe(3 + '$user.fullName'.length)

    // The subject, once it last had the focus
    await userEvent.click(field('Subject'))
    field('Subject').setSelectionRange(0, 0)
    await userEvent.click(within(values).getByRole('button', { name: '$user.fullName' }))
    expect(field('Subject').value).toBe('$user.fullNameReset your Healdan password')
    expect(document.activeElement).toBe(field('Subject'))
    expect(field('Subject').selectionStart).toBe('$user.fullName'.length)
  })

  it('asks for the preview once the typing stops, with the text as edited', async () => {
    const { api, view } = await openMessages('reset-link')
    expect(previewSubject()).toBe('Reset your Healdan password')
    await userEvent.type(field('Subject'), ', $user.fullName')
    // Not at each key: the last good preview stays, dimmed, until the answer
    expect(api.callsTo(`POST ${BASE}/reset-link/preview`)).toHaveLength(0)
    expect(previewIsStale()).toBe(true)
    await waitFor(() => expect(previewSubject()).toBe('Reset your Healdan password, Helen Ashcombe'))
    const calls = api.callsTo(`POST ${BASE}/reset-link/preview`)
    expect(calls).toHaveLength(1)
    expect(calls[0]!.body).toEqual({ subject: 'Reset your Healdan password, $user.fullName', body: RESET_BODY } satisfies A['EmailMessageText'])
    expect(previewIsStale()).toBe(false)
    expect(frame().getAttribute('srcdoc')).toContain('<p>Hello Helen Ashcombe,</p>')
    await expectNoAxeViolations(view.container)
    // Typed back to what's stored, the stored preview is shown again, and nothing more is asked
    await userEvent.clear(field('Subject'))
    await userEvent.type(field('Subject'), 'Reset your Healdan password')
    expect(previewSubject()).toBe('Reset your Healdan password')
    expect(previewIsStale()).toBe(false)
  })

  it('drops the answer for text since changed', async () => {
    const first = slowAnswer<A['EmailMessagePreview']>()
    let asked = 0
    const { api } = await openMessages('reset-link', {
      [`POST ${BASE}/*/preview`]: ({ body }: { body?: unknown }) => (asked++ === 0 ? first.answered : emailMessagePreview(body as { subject: string; body: string })),
    })
    await userEvent.type(field('Subject'), ' 1')
    await waitFor(() => expect(api.callsTo(`POST ${BASE}/reset-link/preview`)).toHaveLength(1))
    await userEvent.type(field('Subject'), '2')
    await waitFor(() => expect(previewSubject()).toBe('Reset your Healdan password 12'))
    first.answer({ subject: 'The answer that came late', html: '<p>late</p>' })
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(previewSubject()).toBe('Reset your Healdan password 12')
    expect(previewIsStale()).toBe(false)
  })

  it("says what a preview's 422 said under each field, and keeps the last good preview, out of date", async () => {
    const { view } = await openMessages('reset-link', {
      [`POST ${BASE}/*/preview`]: settingsFieldProblem(
        { field: 'subject', code: 'invalid', detail: 'A subject is one line.' },
        { field: 'body', code: 'invalid', detail: "A message can't use #set." },
      ),
    })
    await userEvent.type(field('Body'), '#set($x = 1)')
    await waitFor(() => expect(described(field('Body'))).toContain("A message can't use #set."))
    expect(field('Body').getAttribute('aria-invalid')).toBe('true')
    // The subject wasn't changed, but the answer is of the subject sent, which the field still holds
    expect(described(field('Subject'))).toContain('A subject is one line.')
    expect(previewSubject()).toBe('Reset your Healdan password')
    expect(previewIsStale()).toBe(true)
    expect(main().textContent).toContain("This preview is out of date. Put right what's said under the fields to see a new one.")
    // No alert for a refusal said under the fields
    expect(within(main()).queryByRole('alert')).toBeNull()
    await expectNoAxeViolations(view.container)
  })

  it('finds a blank or too long field before Save, and asks for no preview of it', async () => {
    const { api } = await openMessages('reset-link')
    await userEvent.clear(field('Subject'))
    expect(described(field('Subject'))).toBe('0 of 1,000 This needs a value.')
    expect(isDisabled(button('Save'))).toBe(true)
    expect(isDisabled(button('Send Me a Test'))).toBe(true)
    await userEvent.click(field('Body'))
    await userEvent.paste('x'.repeat(4000))
    expect(described(field('Body'))).toContain('Use 4,000 characters at most.')
    await new Promise((resolve) => setTimeout(resolve, 600))
    expect(api.callsTo(`POST ${BASE}/reset-link/preview`)).toHaveLength(0)
  })

  it('saves the subject and the body, shows the message as stored, and marks it Edited in the list', async () => {
    const { api } = await openMessages()
    expect(item(/^Temporary password/).textContent).toBe('Temporary password')
    await userEvent.type(field('Subject'), ' now ')
    expect(isDisabled(button('Save'))).toBe(false)
    await userEvent.click(button('Save'))
    expect(await screen.findByText('Saved “Temporary password”.')).toBeTruthy()
    const puts = api.callsTo(`PUT ${BASE}/temporary-password`)
    expect(puts).toHaveLength(1)
    expect(puts[0]!.body).toEqual({ subject: 'Your Healdan password now', body: '<p>Hello $user.fullName,</p>\n<p>An administrator set a password for you.</p>' } satisfies A['EmailMessageText'])
    // As stored: the subject trimmed, nothing unsaved, and now there's a default to restore
    await waitFor(() => expect(field('Subject').value).toBe('Your Healdan password now'))
    expect(isDisabled(button('Save'))).toBe(true)
    expect(previewSubject()).toBe('Your Healdan password now')
    expect(button('Restore Default')).toBeTruthy()
    await waitFor(() => expect(item(/^Temporary password/).textContent).toBe('Temporary passwordEdited'))
  })

  it('saves with Enter in the subject', async () => {
    const { api } = await openMessages()
    await userEvent.type(field('Subject'), '!{Enter}')
    await waitFor(() => expect(api.callsTo(`PUT ${BASE}/temporary-password`)).toHaveLength(1))
  })

  it("says what a save's 422 said under each field, until that field changes", async () => {
    const { view } = await openMessages('reset-link', {
      [`PUT ${BASE}/*`]: settingsFieldProblem({ field: 'body', code: 'invalid', detail: "A message can't use $user.password." }),
      // The preview would say the same; left as made, so what's under the field is the save's
      [`POST ${BASE}/*/preview`]: ({ body }: { body?: unknown }) => emailMessagePreview(body as { subject: string; body: string }),
    })
    await userEvent.type(field('Body'), '$user.password')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(described(field('Body'))).toContain("A message can't use $user.password."))
    expect(field('Body').getAttribute('aria-invalid')).toBe('true')
    expect(field('Subject').getAttribute('aria-invalid')).toBeNull()
    expect(within(main()).getByText("Nothing was saved. Put right what's said under the fields.")).toBeTruthy()
    expect(within(main()).queryByRole('alert')).toBeNull()
    // What was typed stays
    expect(field('Body').value).toBe(`${RESET_BODY}$user.password`)
    await expectNoAxeViolations(view.container)
    await userEvent.type(field('Body'), '{Backspace}')
    expect(described(field('Body'))).not.toContain("A message can't use")
    expect(within(main()).queryByText("Nothing was saved. Put right what's said under the fields.")).toBeNull()
  })

  it('says any other refusal of a save above the buttons, what was typed kept', async () => {
    await openMessages('reset-link', { [`PUT ${BASE}/*`]: problem(500, 'server-error') })
    await userEvent.type(field('Subject'), '!')
    await userEvent.click(button('Save'))
    expect(await within(main()).findByRole('alert')).toBeTruthy()
    expect(field('Subject').value).toBe('Reset your Healdan password!')
    expect(isDisabled(button('Save'))).toBe(false)
  })

  it('Discard puts back what is stored', async () => {
    await openMessages('reset-link')
    await userEvent.type(field('Subject'), '!')
    await userEvent.click(button('Discard'))
    expect(field('Subject').value).toBe('Reset your Healdan password')
    expect(within(main()).queryByRole('button', { name: 'Discard' })).toBeNull()
  })

  it('Restore Default asks first, then puts back what the message shipped with', async () => {
    const { api, view } = await openMessages('reset-link')
    await userEvent.click(button('Restore Default'))
    const question = await screen.findByRole('alertdialog', { name: 'Restore the Default Subject and Body of “Reset link”?' })
    expect(question.textContent).toContain('Your text is replaced.')
    await expectNoAxeViolations(view.baseElement)
    // Cancel restores nothing
    await userEvent.click(within(question).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: /^Restore the Default/ })).toBeNull())
    expect(api.callsTo(`POST ${BASE}/reset-link/restore`)).toHaveLength(0)

    await userEvent.click(button('Restore Default'))
    await userEvent.click(within(await screen.findByRole('alertdialog', { name: /^Restore the Default/ })).getByRole('button', { name: 'Restore Default' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: /^Restore the Default/ })).toBeNull())
    const calls = api.callsTo(`POST ${BASE}/reset-link/restore`)
    expect(calls).toHaveLength(1)
    expect(calls[0]).not.toHaveProperty('body')
    expect(field('Subject').value).toBe('Choose a new password')
    expect(previewSubject()).toBe('Choose a new password')
    expect(await screen.findByText('Restored the default text of “Reset link”.')).toBeTruthy()
    // No longer edited: nothing to restore, here or in the list, and the focus is on the message's heading
    expect(within(main()).queryByRole('button', { name: 'Restore Default' })).toBeNull()
    await waitFor(() => expect(item(/^Reset link/).textContent).toBe('Reset link'))
    await waitFor(() => expect(document.activeElement).toBe(within(main()).getByRole('heading', { level: 2, name: 'Reset link' })))
  })

  it('keeps the question open with the refusal when the restore fails', async () => {
    await openMessages('reset-link', { [`POST ${BASE}/*/restore`]: problem(500, 'server-error') })
    await userEvent.click(button('Restore Default'))
    const question = await screen.findByRole('alertdialog')
    await userEvent.click(within(question).getByRole('button', { name: 'Restore Default' }))
    expect(await within(question).findByRole('alert')).toBeTruthy()
    // The page behind the question is as it was
    expect((screen.getByRole('textbox', { name: 'Subject', hidden: true }) as HTMLInputElement).value).toBe('Reset your Healdan password')
  })

  it('Send Me a Test sends the text as edited, and says it went', async () => {
    const { api, view } = await openMessages('reset-link')
    expect(main().textContent).toContain('Send Me a Test goes to your own address, alex@example.test, with the text as it is here, saved or not.')
    await userEvent.type(field('Subject'), '!')
    await userEvent.click(button('Send Me a Test'))
    expect(await within(main()).findByText('Sent a test email to alex@example.test. Check that it arrived.')).toBeTruthy()
    const calls = api.callsTo(`POST ${BASE}/reset-link/test`)
    expect(calls).toHaveLength(1)
    expect(calls[0]!.body).toEqual({ subject: 'Reset your Healdan password!', body: RESET_BODY } satisfies A['EmailMessageText'])
    // Nothing was saved by it
    expect(api.callsTo(`PUT ${BASE}/reset-link`)).toHaveLength(0)
    expect(isDisabled(button('Save'))).toBe(false)
    await expectNoAxeViolations(view.container)
  })

  it('says what the mail server answered when it refused the test', async () => {
    await openMessages('reset-link', {
      [`POST ${BASE}/*/test`]: { to: 'alex@example.test', sent: false, answer: '535 5.7.8 Authentication failed for [hidden]' } satisfies A['TestEmail'],
    })
    await userEvent.click(button('Send Me a Test'))
    expect(await within(main()).findByText("The test email to alex@example.test wasn't sent. What the mail server answered:")).toBeTruthy()
    expect(within(main()).getByText('535 5.7.8 Authentication failed for [hidden]')).toBeTruthy()
  })

  it("says outgoing email isn't set up, or the rule's sentence, when the server refuses the test", async () => {
    const notSetUp = await openMessages('reset-link', { [`POST ${BASE}/*/test`]: problem(409, 'email-not-set-up') })
    await userEvent.click(button('Send Me a Test'))
    expect((await within(main()).findByRole('alert')).textContent).toBe("Outgoing email isn't set up yet. Save a mail server and a From address first.")
    notSetUp.view.unmount()

    await openMessages('reset-link', { [`POST ${BASE}/*/test`]: problem(409, 'refused', 'Your account has no email address. Add one on your page first.') })
    await userEvent.click(button('Send Me a Test'))
    expect((await within(main()).findByRole('alert')).textContent).toBe('Your account has no email address. Add one on your page first.')
  })

  it("says what a test's 422 said under the field, and that nothing was sent", async () => {
    await openMessages('reset-link', { [`POST ${BASE}/*/test`]: settingsFieldProblem({ field: 'subject', code: 'invalid', detail: 'A subject is one line.' }) })
    await userEvent.click(button('Send Me a Test'))
    await waitFor(() => expect(described(field('Subject'))).toContain('A subject is one line.'))
    expect(within(main()).getByText("Nothing was sent. Put right what's said under the fields.")).toBeTruthy()
    expect(within(main()).queryByRole('alert')).toBeNull()
  })

  it("shows why Healdan wouldn't keep text written elsewhere, with no preview, and that it's still sent", async () => {
    const stored = emailMessage('reset-link', {
      subject: 'Reset #set($x = 1)',
      body: '<p>$user.password</p>',
      edited: true,
      preview: null,
      subjectProblems: ["A message can't use #set."],
      bodyProblems: ["A message can't use $user.password.", "A message can't use $system."],
    })
    const { api, view } = await openMessages('reset-link', { [`GET ${BASE}/reset-link`]: stored })
    expect(described(field('Subject'))).toBe("18 of 1,000 A message can't use #set.")
    expect(described(field('Body'))).toBe("21 of 4,000 A message can't use $user.password.A message can't use $system.")
    expect(field('Subject').getAttribute('aria-invalid')).toBe('true')
    expect(field('Body').getAttribute('aria-invalid')).toBe('true')
    expect(within(main()).queryByTitle('Message Preview')).toBeNull()
    expect(main().textContent).toContain("There's no preview of this text.")
    expect(main().textContent).toContain("Healdan still sends it as it is until you save a change to it here or restore the default.")
    expect(button('Restore Default')).toBeTruthy()
    expect(api.callsTo(`POST ${BASE}/reset-link/preview`)).toHaveLength(0)
    await expectNoAxeViolations(view.container)
    // A field changed no longer holds the stored text its problems were of, and a preview is made of what's typed
    await userEvent.clear(field('Subject'))
    await userEvent.type(field('Subject'), 'Reset')
    expect(described(field('Subject'))).toBe('5 of 1,000')
    await waitFor(() => expect(previewSubject()).toBe('Reset'))
  })

  it('edits the text in another language, starting from the English one, and removes it', async () => {
    const languages = (stored: boolean) => [
      { code: 'en', name: 'English', stored: true },
      { code: 'it', name: 'Italian', stored },
    ]
    let italian: string | undefined
    const read = () => emailMessage('reset-link', { language: 'it', subject: italian ?? 'Choose a new password', edited: false, stored: italian !== undefined, languages: languages(italian !== undefined) })
    const { api, view } = await openMessages('reset-link', {
      [`GET ${BASE}/reset-link`]: ({ query }: { query?: Record<string, unknown> }) => (query?.language === 'it' ? read() : emailMessage('reset-link', { languages: languages(italian !== undefined) })),
      [`PUT ${BASE}/reset-link`]: ({ body }: { body?: unknown }) => {
        italian = (body as A['EmailMessageText']).subject!
        return read()
      },
      [`DELETE ${BASE}/reset-link`]: () => {
        italian = undefined
        return read()
      },
    })
    const language = () => within(main()).getByRole('combobox', { name: 'Language' }) as HTMLSelectElement
    expect(Array.from(language().options, (one) => one.text)).toEqual(['English (everyone else)', 'Italian (sent the English text)'])

    await userEvent.selectOptions(language(), 'it')
    await waitFor(() => expect(language().value).toBe('it'))
    expect(described(language())).toContain('Save to give them their own.')
    // It can be saved as it is, and has nothing to remove yet
    expect(isDisabled(button('Save'))).toBe(false)
    expect(within(main()).queryByRole('button', { name: 'Remove Italian' })).toBeNull()

    await userEvent.clear(field('Subject'))
    await userEvent.type(field('Subject'), 'Nuova password')
    // Held over a change, which choosing another would lose
    expect(isDisabled(language())).toBe(true)
    await userEvent.click(button('Save'))
    await screen.findByRole('button', { name: 'Remove Italian' })
    expect(api.callsTo(`PUT ${BASE}/reset-link`)[0]).toMatchObject({ query: { language: 'it' } })
    expect(field('Subject').value).toBe('Nuova password')
    expect(isDisabled(button('Save'))).toBe(true)
    await expectNoAxeViolations(view.container)

    await userEvent.click(button('Remove Italian'))
    const question = await screen.findByRole('alertdialog', { name: 'Remove the Italian Text of “Reset link”?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(field('Subject').value).toBe('Choose a new password'))
    expect(within(main()).queryByRole('button', { name: 'Remove Italian' })).toBeNull()
    await waitFor(() => expect(document.activeElement).toBe(within(main()).getByRole('heading', { level: 2, name: 'Reset link' })))
  })

  it('holds the text while another language is read, and goes back when it cannot be', async () => {
    const first = slowAnswer<A['EmailMessage']>()
    const second = slowAnswer<A['EmailMessage']>()
    const italian = emailMessage('reset-link', { language: 'it', subject: 'Nuova password', edited: false, stored: true })
    let asked = 0
    const { view } = await openMessages('reset-link', {
      [`GET ${BASE}/reset-link`]: ({ query }: { query?: Record<string, unknown> }) => (query?.language === 'it' ? (++asked === 1 ? first.answered : second.answered) : emailMessage('reset-link')),
    })
    const language = () => within(main()).getByRole('combobox', { name: 'Language' }) as HTMLSelectElement
    language().focus()
    await userEvent.selectOptions(language(), 'it')
    expect(language().value).toBe('it')
    expect(isDisabled(field('Subject'))).toBe(true)
    expect(isDisabled(button('Send Me a Test'))).toBe(true)

    first.refuse(problem(500, 'server-error'))
    await waitFor(() => expect(described(language())).toContain("That language's text couldn't be read."))
    expect(isDisabled(field('Subject'))).toBe(true)
    await expectNoAxeViolations(view.container)

    await userEvent.selectOptions(language(), 'en')
    expect(isDisabled(field('Subject'))).toBe(false)
    await userEvent.selectOptions(language(), 'it')
    second.answer(italian)
    await waitFor(() => expect(field('Subject').value).toBe('Nuova password'))
    expect(isDisabled(field('Subject'))).toBe(false)
    // The menu is the same one, so the keyboard stays on it
    expect(document.activeElement).toBe(language())
  })

  it('goes back to English, and to its heading, once a language the server offers nobody is removed', async () => {
    const english = { code: 'en', name: 'English', stored: true }
    let removed = false
    const languages = () => (removed ? [english] : [english, { code: 'de', name: 'German', stored: true }])
    await openMessages('reset-link', {
      [`GET ${BASE}/reset-link`]: ({ query }: { query?: Record<string, unknown> }) => emailMessage('reset-link', query?.language === 'de' ? { language: 'de', subject: 'Alt', edited: false, languages: languages() } : { edited: true, languages: languages() }),
      [`DELETE ${BASE}/reset-link`]: () => {
        removed = true
        return emailMessage('reset-link', { language: 'de', edited: false, stored: false, languages: languages() })
      },
    })
    const language = () => within(main()).getByRole('combobox', { name: 'Language' }) as HTMLSelectElement
    await userEvent.selectOptions(language(), 'de')
    await userEvent.click(await screen.findByRole('button', { name: 'Remove German' }))
    await userEvent.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(language().value).toBe('en'))
    await waitFor(() => expect(Array.from(language().options, (one) => one.value)).toEqual(['en']))
    await waitFor(() => expect(document.activeElement).toBe(within(main()).getByRole('heading', { level: 2, name: 'Reset link' })))
  })

  it('asks before another message is chosen over a change, and before the page is left', async () => {
    const { router } = await openMessages('reset-link')
    await userEvent.type(field('Subject'), '!')
    await userEvent.click(item('Job report'))
    let question = await screen.findByRole('alertdialog', { name: 'Leave the Changes to the “Reset link” message?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Cancel' }))
    expect(router.state.location.pathname).toBe('/settings/email/messages/reset-link')
    expect(field('Subject').value).toBe('Reset your Healdan password!')

    await userEvent.click(screen.getByRole('link', { name: 'Dashboard' }))
    question = await screen.findByRole('alertdialog', { name: 'Leave the Changes to the “Reset link” message?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Cancel' }))
    expect(router.state.location.pathname).toBe('/settings/email/messages/reset-link')

    await userEvent.click(item('Job report'))
    question = await screen.findByRole('alertdialog', { name: 'Leave the Changes to the “Reset link” message?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Discard Changes' }))
    await within(main()).findByRole('heading', { level: 2, name: 'Job report' })
    expect(router.state.location.pathname).toBe('/settings/email/messages/job-report')
    expect(field('Subject').value).toBe('A background job ended')
    // Nothing unsaved now, so the next choice asks nothing, and the change to Reset link is gone
    await userEvent.click(item(/^Reset link/))
    await within(main()).findByRole('heading', { level: 2, name: 'Reset link' })
    expect(screen.queryByRole('alertdialog')).toBeNull()
    expect(field('Subject').value).toBe('Reset your Healdan password')
  })
})
