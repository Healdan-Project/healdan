// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type BrowserContext, type Locator, type Page, type Route } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, escaped, signIn } from './helpers'

// Healdan Admin's Sign-In end to end (Stage 2 spec 7.1, 7.2 and 14.1), on the sign-in overlay's Keycloak, as the stack's
// admin. Sign-In is under People in the left pane. Add Provider makes a provider of this run's own from the Authentik
// preset, against the overlay's realm; its first Save adds it, off, and Check finds that Keycloak answers. Its Group Map
// gets a row, Keycloak's healdan-users to a group this run makes, and Save keeps it; Turn On puts its button on the sign-in
// page. In a second browser the realm's sso-unlink signs in through that button and lands in the User app. Back as admin,
// the provider's Linked People lists them, in the mapped group; their page offers Unlink from the provider, whose question
// names them and what happens, and the unlink signs their browser out, makes theirs a password account, and the
// provider's count of linked people falls to 0 on its page and in the list.
// It leaves nothing that changes another spec: afterwards the provider is removed (nobody is linked to it by then) and
// the group deleted, and nothing global changes, not the smoke seed's provider `smoke`, its order or the sign-in options.
// sso-unlink's account stays, a password account, and the next run links it again by email, so the spec runs again, in
// either browser, on the same stack. Only this spec signs in as sso-unlink.
//
// Keycloak names itself keycloak:8080, as the app reaches it, and Healdan sends the browser there. With
// docker/tests/test-web.sh's WEB_NETWORK=bridge the browser is on the stack's network and that name answers; with
// --network host, as in CI, it doesn't, so the second browser's requests to it are sent on to KEYCLOAK_URL, Keycloak's
// port on the host, and their answers given back as Keycloak's own. Healdan's start of the sign-in, whose redirect sends
// the browser to Keycloak, is fetched the same way, as Chromium routes no request that follows a redirect.
test.describe.configure({ mode: 'serial' })

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }
/** Keycloak as the app and its own pages name it */
const KEYCLOAK = 'http://keycloak:8080'
/** Keycloak as this browser reaches it: test-web.sh's, by the network it runs on */
const KEYCLOAK_URL = process.env.KEYCLOAK_URL ?? 'http://127.0.0.1:18180'
/** The sign-in overlay's realm and client (docker/tests/compose.signin.yaml, docker/tests/keycloak/healdan-realm.json) */
const ISSUER = `${KEYCLOAK}/realms/healdan`
const CLIENT_ID = 'healdan'
const CLIENT_SECRET = 'smoke-client-secret'
/** The realm's group the run's row maps, which sso-unlink is in */
const PROVIDER_GROUP = 'healdan-users'
/** The realm's person this spec alone signs in as, with the realm's throwaway password, and the name Healdan gives them */
const PERSON = { username: 'sso-unlink', password: 'Smoke-Sso-Pw-42!x', name: 'Sso Unlink' }

/** This run's names, made in beforeAll: the provider's id and button words, its name in sentences, and the group's name */
let names = { id: '', label: '', provider: '', group: '' }
/** The run's group's id, once made */
let groupId = 0

let adminContext: BrowserContext | undefined
let admin: Page
let personContext: BrowserContext | undefined
let person: Page

const main = (page: Page) => page.getByRole('main')
const pane = (page: Page) => page.getByRole('navigation', { name: 'Navigation' })
const toast = (page: Page, text: string) => expect(page.getByText(text, { exact: true }).first()).toBeVisible()
/** A provider's row in the Sign-In list, by its button's words */
const providerRow = (page: Page, label: string) => main(page).getByRole('table', { name: 'Sign-In' }).getByRole('row').filter({ has: page.getByRole('link', { name: label, exact: true }) })
/** The text of a cell of a row of a plain table, by its column's place */
const cell = (row: Locator, index: number) => row.getByRole('cell').nth(index)
/** What a fact of the page's says, by its term (the dt and dd of a description list) */
const fact = (page: Page, term: string) => main(page).locator('dt').filter({ hasText: new RegExp(`^${escaped(term)}$`) }).locator('xpath=following-sibling::dd[1]')
/** The browser's next request of its own: what the API answers the session it holds */
const meStatus = (page: Page) => page.evaluate(() => fetch('/api/v1/me').then((answer) => answer.status))

/** The admin API, asked from the admin's page, so the browser sends it with the web session as the app does */
async function adminApi<T>(method: 'GET' | 'POST' | 'DELETE', path: string, body?: unknown): Promise<{ status: number; body: T | null }> {
  return admin.evaluate(
    async ({ method, path, body }) => {
      const headers: Record<string, string> = method === 'GET' ? {} : { 'X-Healdan-Client': 'web' }
      if (body !== undefined) headers['Content-Type'] = 'application/json'
      const answer = await fetch(`/api/v1/admin${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
      const text = await answer.text()
      return { status: answer.status, body: text === '' ? null : JSON.parse(text) }
    },
    { method, path, body },
  )
}

/**
 * Fetches a routed request, from `url` when given, and gives back the answer. Its cookies stay in the browser context, as
 * route.fetch keeps them there. A redirect isn't followed: the browser follows it, so its next request is routed as a
 * request of its own, and a code in it (Keycloak's back to Healdan's callback) is used once
 */
async function relay(route: Route, url?: string) {
  const response = await route.fetch({ url, maxRedirects: 0 })
  const location = response.headers()['location']
  if (response.status() >= 300 && response.status() < 400 && location) {
    // A redirect can't be given back as it is (WebKit refuses it), so a page that goes there at once stands in for it
    const to = new URL(location, route.request().url()).toString().replace(/&/g, '&amp;').replace(/"/g, '&quot;')
    await route.fulfill({ status: 200, contentType: 'text/html', body: `<!DOCTYPE html><meta http-equiv="refresh" content="0;url=${to}">` })
    return
  }
  await route.fulfill({ response })
}

/**
 * Sends the browser's requests to keycloak:8080 on to Keycloak's address here, when that isn't it, and gives back its
 * answers. Chromium never asks a route about a request that follows a redirect, so Healdan's start of the sign-in
 * through `provider` (/api/signin/<id>), which answers with a redirect to Keycloak, is routed too: its redirect, given
 * back as a page, makes the browser's first request to Keycloak one the route sees. Its callback isn't routed.
 */
async function reachKeycloak(context: BrowserContext, provider: string) {
  if (new URL(KEYCLOAK_URL).origin === KEYCLOAK) return
  const start = `/api/signin/${provider}`
  await context.route((url) => url.pathname === start, (route) => relay(route))
  await context.route(`${KEYCLOAK}/**`, (route) => {
    const asked = new URL(route.request().url())
    return relay(route, new URL(`${asked.pathname}${asked.search}`, KEYCLOAK_URL).toString())
  })
}

test.beforeAll(async ({ browser }, testInfo) => {
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  // A time and a random part, so two runs, or the two browsers, never share a name; an id is at most 32 characters
  const stamp = `${Date.now().toString(36)}${Math.floor(Math.random() * 36 ** 4).toString(36)}`
  const run = `${testInfo.project.name.slice(0, 1)}${stamp}`
  names = { id: `e2e-${run}`, label: `Sign In with E2E ${run}`, provider: `E2E ${run}`, group: `E2E Sign-In ${testInfo.project.name}-${stamp}` }
  adminContext = await browser.newContext(testInfo.project.use)
  admin = await adminContext.newPage()
  personContext = await browser.newContext(testInfo.project.use)
  await reachKeycloak(personContext, names.id)
  person = await personContext.newPage()
})

test.afterAll(async () => {
  // What the run made, whatever it got to: nobody left linked, then the provider, then its group, which its map named
  if (admin && names.id !== '') {
    const provider = await adminApi<{ linked: number }>('GET', `/sign-in/providers/${names.id}`).catch(() => null)
    if (provider?.status === 200) {
      if ((provider.body?.linked ?? 0) > 0) await adminApi('POST', `/sign-in/providers/${names.id}/unlink-all`)
      const removed = await adminApi('DELETE', `/sign-in/providers/${names.id}`)
      expect(removed.status, 'the run removes its provider').toBe(204)
    }
    if (groupId !== 0) {
      const deleted = await adminApi('DELETE', `/groups/${groupId}`)
      expect([204, 404], 'the run deletes its group').toContain(deleted.status)
    }
  }
  await personContext?.close()
  await adminContext?.close()
})

test('Sign-In is under People in the left pane, and Add Provider opens a new Authentik provider of the run', async () => {
  await admin.goto('/admin/')
  await expect(admin).toHaveURL(/\/signin\//)
  await signIn(admin, ADMIN)
  await expect(admin).toHaveURL(/\/admin\/$/)
  const people = pane(admin).getByRole('region', { name: 'People' })
  await expect(people.getByRole('link')).toHaveText(['Users', 'Groups', 'Sign-In'])
  await people.getByRole('link', { name: 'Sign-In' }).click()
  await expect(admin).toHaveURL(/\/admin\/sign-in$/)
  await expect(main(admin).getByRole('heading', { level: 1, name: 'Sign-In' })).toBeVisible()
  await expect(people.getByRole('link', { name: 'Sign-In' })).toHaveAttribute('aria-current', 'page')
  // The smoke seed's provider is listed; the spec changes nothing of it
  await expect(main(admin).getByRole('table', { name: 'Sign-In' }).getByRole('row').nth(1)).toBeVisible()

  // The run's group, which the Group Map gives the people it signs in
  const made = await adminApi<{ id: number }>('POST', '/groups', { name: names.group, description: 'A group of an end-to-end run' })
  expect(made.status, "the run's group").toBe(201)
  groupId = made.body!.id

  await main(admin).getByRole('button', { name: 'Add Provider' }).click()
  const dialog = admin.getByRole('dialog', { name: 'Add Provider' })
  // The kind by its words, as a pointer picks it: React Aria's radio is the visually hidden input inside them
  const kinds = dialog.getByRole('radiogroup', { name: 'Kind' })
  await kinds.getByText('Authentik', { exact: true }).click()
  await expect(kinds.getByRole('radio', { name: 'Authentik' })).toBeChecked()
  await expect(dialog).toContainText("Part of the redirect address you give the provider. It can't change afterwards.")
  await dialog.getByRole('textbox', { name: 'ID' }).fill(names.id)
  await dialog.getByRole('button', { name: 'Continue' }).click()
  await expect(dialog).toBeHidden()

  // The new provider's page, filled from the preset, kept only once it's saved
  await expect(admin).toHaveURL(new RegExp(`/admin/sign-in/provider\\?id=${names.id}&new=authentik$`))
  await expect(main(admin).getByText('Not Saved Yet')).toBeVisible()
  await expect(main(admin).getByRole('textbox', { name: "Button's Words" })).toHaveValue('Sign In with Authentik')
  await expect(main(admin).getByRole('group', { name: 'Redirect Address' })).toContainText(`/api/signin/${names.id}/callback`)
})

test('the first Save adds it, off, and Check finds that the provider answers', async () => {
  const words = main(admin).getByRole('textbox', { name: "Button's Words" })
  await words.fill(names.label)
  await main(admin).getByRole('textbox', { name: 'Issuer' }).fill(ISSUER)
  await main(admin).getByRole('textbox', { name: 'Client ID' }).fill(CLIENT_ID)
  await main(admin).getByLabel(/^Client Secret/).fill(CLIENT_SECRET)
  // So the next run, in either browser, links sso-unlink's account again by its email
  const byEmail = main(admin).getByRole('checkbox', { name: 'Link to an Existing Account by Email' })
  if (!(await byEmail.isChecked())) await byEmail.check()
  const save = main(admin).getByRole('button', { name: 'Save', exact: true })
  await expect(save).toBeEnabled()
  await save.click()
  await toast(admin, `Added ${names.label}. It's off until you turn it on.`)
  await expect(admin).toHaveURL(new RegExp(`/admin/sign-in/provider\\?id=${names.id}$`))
  await expect(main(admin).getByRole('heading', { level: 1, name: names.label })).toBeVisible()
  await expect(main(admin).getByLabel(/^Client Secret/)).toHaveValue('')
  await expect(main(admin).getByText('Set. Leave empty to keep it.')).toBeVisible()

  await main(admin).getByRole('button', { name: 'Check', exact: true }).click()
  await expect(main(admin).getByRole('status').filter({ hasText: 'Checked at' })).toContainText(`${names.provider} answered, and Check found no problem.`)
})

test("its Group Map maps the realm's group to the run's, and Turn On puts its button on the sign-in page", async () => {
  await main(admin).getByRole('tab', { name: /^Group Map/ }).click()
  await expect(main(admin).getByText(`Someone in none of these ${names.provider} groups can't sign in.`, { exact: false })).toBeVisible()
  await main(admin).getByRole('button', { name: 'Add a Row' }).click()
  const row = main(admin).getByRole('group', { name: 'Row 1' })
  await row.getByRole('textbox', { name: 'Provider Group' }).fill(PROVIDER_GROUP)
  await row.getByRole('combobox', { name: 'Healdan Group' }).fill(names.group)
  await admin.getByRole('option', { name: new RegExp(`^${escaped(names.group)}`) }).click()
  const save = main(admin).getByRole('button', { name: 'Save', exact: true })
  await expect(save).toBeEnabled()
  await save.click()
  await toast(admin, `Saved ${names.label}.`)
  await expect(main(admin).getByRole('tab', { name: 'Group Map (1)' })).toBeVisible()
  // Kept: the page read again has the row
  await admin.reload()
  await expect(main(admin).getByRole('group', { name: 'Row 1' }).getByRole('textbox', { name: 'Provider Group' })).toHaveValue(PROVIDER_GROUP)

  await main(admin).getByRole('button', { name: 'Turn On', exact: true }).click()
  await toast(admin, `${names.provider} is on.`)
  await expect(main(admin).getByRole('button', { name: 'Turn Off', exact: true })).toBeVisible()

  await pane(admin).getByRole('link', { name: 'Sign-In' }).click()
  const listed = providerRow(admin, names.label)
  await expect(cell(listed, 1)).toHaveText('Authentik')
  await expect(cell(listed, 2)).toHaveText('On · Check Passed')
  await expect(cell(listed, 3)).toHaveText('0')
})

test('the realm\'s person signs in through its button in a second browser, and lands in the User app', async () => {
  await person.goto('/signin/')
  await person.getByRole('link', { name: names.label }).click()
  // Keycloak's own page, as the overlay's realm draws it
  await expect(person).toHaveURL(new RegExp(`^${escaped(ISSUER)}/`))
  await person.locator('#username').fill(PERSON.username)
  await person.locator('#password').fill(PERSON.password)
  await person.locator('#kc-login').click()
  await expect(person).toHaveURL(/\/app\/$/)
  await expect(person.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  expect(await meStatus(person)).toBe(200)
})

test("back as admin, Linked People lists them, and their page's Unlink signs them out, and the provider's count falls", async () => {
  // The list as it is now, read afresh, as the admin's page last read it before the sign-in
  await admin.goto('/admin/sign-in')
  await expect(cell(providerRow(admin, names.label), 3)).toHaveText('1')
  await providerRow(admin, names.label).getByRole('link', { name: names.label }).click()
  await expect(main(admin).getByRole('tab', { name: 'Linked People (1)' })).toBeVisible()
  await main(admin).getByRole('tab', { name: 'Linked People (1)' }).click()
  const linked = main(admin).getByRole('grid', { name: `People Linked to ${names.provider}` })
  const them = linked.getByRole('row').filter({ hasText: PERSON.username })
  await expect(them).toBeVisible()
  await expect(them).toContainText(PERSON.name)

  // Their page: a provider account, in the run's group, which Unlink replaces Reset Password for
  await them.getByRole('link', { name: PERSON.name }).click()
  await expect(admin).toHaveURL(/\/admin\/users\/\d+$/)
  await expect(main(admin).getByRole('heading', { level: 1, name: PERSON.name })).toBeVisible()
  await expect(fact(admin, 'Signs In With')).toHaveText(names.label)
  await expect(main(admin).getByRole('list', { name: `Groups of ${PERSON.name}` }).getByRole('link', { name: names.group })).toBeVisible()
  await expect(main(admin).getByRole('button', { name: 'Reset Password' })).toHaveCount(0)

  await main(admin).getByRole('button', { name: `Unlink from ${names.provider}…` }).click()
  const question = admin.getByRole('alertdialog', { name: `Unlink ${PERSON.name} from ${names.provider}?` })
  await expect(question).toContainText(`${PERSON.name} will sign in with a password from now on.`)
  await expect(question).toContainText('Healdan emails a temporary password to sso-unlink@smoke.example and signs out')
  await expect(question).toContainText('and signs out the devices they use. Their documents and groups stay as they are.')
  await question.getByRole('button', { name: 'Unlink', exact: true }).click()

  // The smoke stack may send no email: then the password is shown, once, and only Done closes it
  const shown = admin.getByRole('dialog', { name: `${PERSON.name} Is Unlinked` })
  const emailed = admin.getByText(`Unlinked ${PERSON.name}. Their temporary password was emailed to them.`, { exact: true }).first()
  await expect(shown.or(emailed)).toBeVisible()
  if (await shown.isVisible()) {
    await expect(shown.getByRole('group', { name: 'Temporary Password' })).not.toBeEmpty()
    await shown.getByRole('button', { name: 'Done' }).click()
    await expect(shown).toBeHidden()
  }

  // A password account now, with Reset Password where Unlink was, and their browser signed out
  await expect(main(admin).getByRole('button', { name: 'Reset Password' })).toBeVisible()
  await expect(main(admin).getByRole('button', { name: /^Unlink from/ })).toHaveCount(0)
  await expect(fact(admin, 'Signs In With')).toHaveText('Password, which they must change at their next sign-in')
  await expect.poll(() => meStatus(person), { message: "the person's next request" }).toBe(401)

  // The provider's count falls, on its page and in the list
  await pane(admin).getByRole('link', { name: 'Sign-In' }).click()
  await expect(cell(providerRow(admin, names.label), 3)).toHaveText('0')
  await providerRow(admin, names.label).getByRole('link', { name: names.label }).click()
  await expect(main(admin).getByRole('tab', { name: 'Linked People (0)' })).toBeVisible()
})
