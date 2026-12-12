// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, apiContext, authorized, deviceToken, fileDocument, matterFolders, signIn } from './helpers'

// The Classic Interface is gone (the Classic Interface's removal spec 5.1 to 5.3), for administrators too: the stack's
// admin has no Classic Interface in either app's person menu, is sent from /frontend.jsp to the User app, and gets a 404
// no proxy keeps from the old interface's data and services; an old link at /frontend.jsp still opens its document in the
// User app. The document is this run's own, filed through the API with webuser's device token in matter 1.1's Documents
// folder (which the smoke fixture makes); nothing else changes on the stack, so it depends on nothing an earlier step
// left. Each browser runs it.
const RUN = `clg${Date.now().toString(36)}${Math.floor(Math.random() * 36 ** 3).toString(36)}`
const NAME = `Old Link ${RUN}.txt`

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }

let api: APIRequestContext | undefined
let token = ''
/** The run's document: its doc #, which the User app's addresses use, and its id, which the old links use */
let linked = 0
let linkedId = 0
let adminContext: BrowserContext | undefined

/** Opens the person menu, the top bar's last menu button, and waits for it */
async function personMenu(page: Page) {
  await page.getByRole('banner').locator('button[aria-haspopup]').last().click()
  await expect(page.getByRole('menuitem', { name: 'Sign Out' })).toBeVisible()
}

/** Signs in as the stack's admin from the sign-in page, then opens the User app, whatever the sign-in lands on */
async function intoTheUserApp(page: Page) {
  await page.goto('/signin/')
  await signIn(page, ADMIN)
  await expect(page).not.toHaveURL(/\/signin\//)
  await page.goto('/app/')
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
}

/** What the page's own session gets for a GET of the address: the old interface asked with the same cookie */
function fetchAsThePage(page: Page, address: string) {
  return page.evaluate(async (path) => {
    const answer = await fetch(path, { credentials: 'same-origin', redirect: 'manual' })
    return { status: answer.status, cacheControl: answer.headers.get('Cache-Control') }
  }, address)
}

/**
 * The id of the document with the doc #, which the old links name it by. No public route gives it, so the admin's page
 * reads it from the Admin API's reindex preview, which names each document by both and changes nothing, as
 * signin-page.spec.ts does.
 */
async function documentId(admin: Page, docNumber: number): Promise<number> {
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

test.beforeAll(async ({ playwright, browser }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  linked = await fileDocument(api, token, (await matterFolders(api, token)).documents, NAME, 'text/plain', Buffer.from(`old link ${RUN}`))
  adminContext = await browser.newContext(testInfo.project.use)
  const admin = await adminContext.newPage()
  await admin.goto('/signin/')
  await signIn(admin, ADMIN)
  await expect(admin).not.toHaveURL(/\/signin\//)
  linkedId = await documentId(admin, linked)
})

test.afterAll(async () => {
  await adminContext?.close()
  if (!api) return
  if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
  await api.dispose()
})

test("an administrator's person menu has no Classic Interface, and its address lands in the app", async ({ page }) => {
  await intoTheUserApp(page)
  await personMenu(page)
  await expect(page.getByRole('menuitem', { name: 'Admin', exact: true })).toBeVisible()
  await expect(page.getByRole('menuitem', { name: 'Classic Interface' })).toHaveCount(0)
  await page.keyboard.press('Escape')

  // The Admin app's menu, and its left pane, which once had it at its foot
  await page.goto('/admin/')
  await expect(page.getByRole('main').getByRole('heading', { level: 1, name: 'Dashboard' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Classic Interface' })).toHaveCount(0)
  await personMenu(page)
  await expect(page.getByRole('menuitem', { name: 'Open Healdan' })).toBeVisible()
  await expect(page.getByRole('menuitem', { name: 'Classic Interface' })).toHaveCount(0)
  await page.keyboard.press('Escape')

  await page.goto('/frontend.jsp')
  await expect(page).toHaveURL(/\/app\/$/)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
})

test("the Classic Interface's services and data answer 404, for an administrator too", async ({ page }) => {
  await intoTheUserApp(page)
  // A GWT service and a data servlet, both of which the Classic Interface called with the web session's cookie
  for (const address of ['/frontend/info', '/data/folders.xml']) {
    const answer = await fetchAsThePage(page, address)
    expect(answer.status, `GET ${address}`).toBe(404)
    expect(answer.cacheControl, `GET ${address}'s Cache-Control`).toBe('no-store')
  }
})

test('an old Classic Interface link still opens its document', async ({ page }) => {
  await intoTheUserApp(page)
  await page.goto(`/frontend.jsp?docId=${linkedId}`)
  await expect(page).toHaveURL(new RegExp(`/app/doc/${linked}(\\.\\d+)?$`))
  await expect(page.getByRole('region', { name: 'Details' }).getByRole('heading', { name: NAME })).toBeVisible()
})
