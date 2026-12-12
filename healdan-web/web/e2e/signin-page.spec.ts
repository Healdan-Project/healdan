// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, apiContext, authorized, deviceToken, fileDocument, matterFolders, openThePasswordForm, signIn } from './helpers'

// Healdan's own sign-in page, /signin/ (sign-in page spec 13.1), on the smoke stack: a sign-in landing in the app and at a
// link's address (a link into the app, a doc # link and the Classic Interface's old one), a wrong password, the forced
// change of a temporary password, Sign Out's words, the Classic Interface's address followed signed out, which lands
// the stack's admin in the app (the Classic Interface's removal spec 5.1), and that Forgot Your Password? isn't offered on a stack
// with no public address and no mail server. The stack's sign-in throttle is on, so the sign-ins that fail, and the one
// for a temporary password, are for people of this run's own, made as the stack's admin through the Admin API (webuser,
// whom the other specs sign in as, is never failed or changed). Each browser runs it.
const RUN = `sgp${Date.now().toString(36)}${Math.floor(Math.random() * 36 ** 3).toString(36)}`
const NAME = `Signed In ${RUN}.txt`
/** What the person chooses where the page asks for a new password: one the default rules take (see admin-people.spec.ts) */
const CHOSEN = 'Kp9#Rv2!Tx'

let api: APIRequestContext | undefined
let token = ''
/** The run's document: its doc #, which the User app's addresses use, and its id, which the Classic Interface's old links use */
let linked = 0
let linkedId = 0
let adminContext: BrowserContext | undefined
let admin: Page
let people = 0

async function personMenu(page: Page) {
  await page.getByRole('banner').getByRole('button', { name: /web/i }).click()
}

/**
 * The Classic Interface's id of the document with the doc #, which its old links name it by. No public route gives it,
 * so the admin's page reads it from the Admin API's reindex preview, which names each document by both and changes
 * nothing, as admin-monitoring.spec.ts does.
 */
async function documentId(docNumber: number): Promise<number> {
  const preview = await admin.evaluate(async (n) => {
    const response = await fetch('/api/v1/admin/reindex/preview', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Healdan-Client': 'web' },
      body: JSON.stringify({ kind: 'documents', docNumbers: [n] }),
    })
    return { status: response.status, body: (await response.json()) as { documents: { document: { id: number } | null }[] | null } }
  }, docNumber)
  expect(preview.status, `the reindex preview of doc # ${docNumber}`).toBe(200)
  const id = preview.body.documents?.[0]?.document?.id ?? 0
  expect(id, `the id of doc # ${docNumber}`).toBeGreaterThan(0)
  return id
}

/** A person for this run only, with a temporary password it hasn't changed, made by the admin's page as it makes one */
async function newPerson(testInfo: { project: { name: string } }): Promise<{ username: string; temporary: string }> {
  const username = `e2e${testInfo.project.name.slice(0, 1)}${RUN}${(people++).toString(36)}`
  const made = await admin.evaluate(async (body) => {
    const answer = await fetch('/api/v1/admin/users', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Healdan-Client': 'web' },
      body: JSON.stringify(body),
    })
    return { status: answer.status, json: (await answer.json()) as { temporaryPassword?: string | null } }
  }, { username, firstName: 'E2E', lastName: `Sign In ${RUN}`, emailPassword: false })
  expect(made.status, 'POST /api/v1/admin/users').toBeLessThan(300)
  expect(made.json.temporaryPassword, 'the temporary password').toBeTruthy()
  return { username, temporary: made.json.temporaryPassword! }
}

test.beforeAll(async ({ playwright, browser }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  linked = await fileDocument(api, token, (await matterFolders(api, token)).documents, NAME, 'text/plain', Buffer.from(`signed in ${RUN}`))
  adminContext = await browser.newContext(testInfo.project.use)
  admin = await adminContext.newPage()
  await admin.goto('/signin/')
  await signIn(admin, { username: ADMIN_USERNAME, password: ADMIN_PASSWORD })
  await expect(admin).not.toHaveURL(/\/signin\//)
  // The Classic Interface's old links name the document by its id
  linkedId = await documentId(linked)
})

test.afterAll(async () => {
  await adminContext?.close()
  if (!api) return
  if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
  await api.dispose()
})

test('signs in at /signin/ and lands in the app', async ({ page }) => {
  await page.goto('/signin/')
  await expect(page.getByRole('heading', { level: 1, name: 'Sign In' })).toBeVisible()
  await signIn(page)
  await expect(page).toHaveURL(/\/app\/$/)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
})

test('a link into the app comes back after signing in', async ({ page }) => {
  await page.goto('/app/recent/folders')
  await expect(page).toHaveURL(/\/signin\//)
  await signIn(page)
  await expect(page).toHaveURL(/\/app\/recent\/folders$/)
  await expect(page.getByRole('heading', { name: 'Recent Folders' })).toBeVisible()
})

test("an old Classic Interface link, followed signed out, goes to the page and, after signing in, to that document in the app", async ({ page }) => {
  await page.goto(`/display?docId=${linkedId}`)
  await expect(page).toHaveURL(/\/signin\//)
  await signIn(page)
  await expect(page).toHaveURL(new RegExp(`/app/doc/${linked}(\\.\\d+)?$`))
  await expect(page.getByRole('region', { name: 'Details' }).getByRole('heading', { name: NAME })).toBeVisible()
})

test('a wrong password says so and keeps the username', async ({ page }, testInfo) => {
  const person = await newPerson(testInfo)
  await page.goto('/signin/')
  await signIn(page, { username: person.username, password: 'Not-the-password-1' })
  await expect(page.getByRole('alert')).toContainText('The username or password is wrong.')
  await expect(page).toHaveURL(/\/signin\//)
  await expect(page.getByLabel('Username')).toHaveValue(person.username)
  // The password is emptied and has the focus, for the next try
  await expect(page.getByLabel('Password', { exact: true })).toHaveValue('')
  await expect(page.getByLabel('Password', { exact: true })).toBeFocused()
})

test('a temporary password is changed on the page and signs in', async ({ page }, testInfo) => {
  const person = await newPerson(testInfo)
  await page.goto('/signin/')
  await signIn(page, { username: person.username, password: person.temporary })
  await expect(page.getByRole('heading', { level: 1, name: 'Choose a New Password' })).toBeVisible()
  await expect(page.getByText('Your password has to change before you can sign in.')).toBeVisible()
  await expect(page.getByText(`Signing in as ${person.username}`)).toBeVisible()
  await page.getByLabel('New Password', { exact: true }).fill(CHOSEN)
  await page.getByLabel('Confirm New Password').fill(CHOSEN)
  await page.getByRole('button', { name: 'Change Password and Sign In' }).click()
  // The change signs them in: no second sign-in
  await expect(page).toHaveURL(/\/app\/$/)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  expect(await page.evaluate(() => fetch('/api/v1/me').then((answer) => answer.status))).toBe(200)
})

test('Sign Out says so', async ({ page }) => {
  await page.goto('/signin/')
  await signIn(page)
  await expect(page).toHaveURL(/\/app\/$/)
  await personMenu(page)
  await page.getByRole('menuitem', { name: 'Sign Out' }).click()
  await expect(page).toHaveURL(/\/signin\/\?signed-out/)
  await expect(page.getByText("You've signed out.")).toBeVisible()
})

test("the Classic Interface's address comes through the page, and lands an administrator in the app", async ({ page }) => {
  await page.goto('/frontend.jsp')
  await expect(page).toHaveURL(/\/signin\//)
  await signIn(page, { username: ADMIN_USERNAME, password: ADMIN_PASSWORD })
  await expect(page).toHaveURL(/\/app\/$/)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
})

test("Forgot Your Password? isn't offered on a stack without a public address or mail", async ({ page }) => {
  await page.goto('/signin/')
  await openThePasswordForm(page)
  await expect(page.getByRole('link', { name: 'Forgot Your Password?' })).toHaveCount(0)
  // Its address, opened by hand, says the same in words
  await page.goto('/signin/forgot')
  await expect(page.getByRole('heading', { level: 1, name: 'Forgot Your Password?' })).toBeVisible()
  await expect(page.getByText('Contact an administrator to reset your password.')).toBeVisible()
})
