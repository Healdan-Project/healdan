// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, USERNAME, apiContext, authorized, call, deviceToken, escape, fileDocument, matterFolders, signIn, specsFolder } from './helpers'

// Healdan Admin's Stage 2 Phase 5 end to end (Stage 2 spec 7.10 to 7.12, 14.2 rows 8 to 10), as the stack's admin, beside
// webuser in a browser context of the spec's own. webuser checks a document of this run's own out in the User app; admin
// finds it on Checked Out, held by the browser, and releases it after the question, and it's free in the User app. Then
// webuser signs in once more, in a second context, and admin signs that one browser session out from Signed In, found by
// the key the admin API gave it, so that page lands on the sign-in page at its next load; the spec's first webuser
// session, and every other session on the stack, stay open. Last, admin deletes a workspace template of the run's own from
// its page and restores it from Workspace Templates' Deleted tab.
//
// What the run makes is its own: the document, in a folder `Checked Out Admin <run>` in E2E (inside matter 1.1's
// Documents, which the smoke fixture makes), and the template `Restored <run>`. afterAll puts back what it can whatever
// the run got to, each step tried on its own: the document's check-out is released (as admin, as the browser holds it),
// the template is deleted again if it's live (a delete only moves it to the Trash, which keeps it, as every spec's
// objects stay on the stack), and the device token the spec filed with is revoked. It runs in each browser on its own,
// serially, and counts on nothing an earlier run or spec left.
test.describe.configure({ mode: 'serial' })

const RUN = `aco${Date.now().toString(36)}`
const FILE = `Checked out by webuser ${RUN}.txt`
const TEMPLATE = `Restored ${RUN}`
const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }

let api: APIRequestContext | undefined
let token = ''
let folderId = 0
let docNumber = 0
/** webuser's and admin's accounts, as the admin API names them */
let webuser = { id: 0, name: '' }
let adminId = 0
/** The template the run made, by its id, once made */
let templateId = 0

let adminContext: BrowserContext | undefined
let userContext: BrowserContext | undefined
let admin: Page
let user: Page
let adminSignedIn = false

const main = (page: Page) => page.getByRole('main')
const toast = (page: Page, text: string) => expect(page.getByText(text, { exact: true }).first()).toBeVisible()

/** The admin API, asked from the admin's page, so the browser sends it with the web session as the app does */
async function adminApi<T>(method: 'GET' | 'POST' | 'DELETE', path: string, body?: unknown): Promise<{ status: number; body: T | null }> {
  return admin.evaluate(
    async ({ method, path, body }) => {
      const headers: Record<string, string> = method === 'GET' ? {} : { 'X-Healdan-Client': 'web' }
      if (body !== undefined) headers['Content-Type'] = 'application/json'
      const answer = await fetch(`/api${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
      const text = await answer.text()
      return { status: answer.status, body: text === '' ? null : JSON.parse(text) }
    },
    { method, path, body },
  )
}

interface SessionRow {
  key: string
  through: string
}

/** The keys of webuser's browser sessions open now, as Signed In lists them */
async function webuserBrowserSessions(): Promise<string[]> {
  const answer = await adminApi<{ items: SessionRow[] }>('GET', `/v1/admin/sessions?user=${webuser.id}&through=browser&limit=200`)
  expect(answer.status, 'GET /v1/admin/sessions').toBe(200)
  return answer.body!.items.map((one) => one.key)
}

/** The run's document in the User app, its folder open and its row chosen: its details */
async function chooseDocument(page: Page) {
  await page.goto(`/app/folders/${folderId}`)
  const row = main(page).getByRole('row', { name: escape(FILE) })
  await expect(row).toBeVisible()
  await row.getByRole('rowheader').click()
  const details = page.getByRole('region', { name: 'Details' })
  await expect(details.getByRole('heading', { name: FILE })).toBeVisible()
  return details
}

test.beforeAll(async ({ browser, playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  const where = await matterFolders(api, token)
  const folder = await call<{ id: number }>(
    api.post('/api/v1/folders', { ...authorized(token), data: { parentId: await specsFolder(api, token, where.documents), name: `Checked Out Admin ${RUN}` } }),
    'making the folder',
  )
  folderId = folder.id
  docNumber = await fileDocument(api, token, folderId, FILE, 'text/plain', Buffer.from(`Checked out ${RUN}`))

  adminContext = await browser.newContext(testInfo.project.use)
  admin = await adminContext.newPage()
  await admin.goto('/admin/')
  await expect(admin).toHaveURL(/\/signin\//)
  await signIn(admin, ADMIN)
  await expect(admin).toHaveURL(/\/admin\/$/)
  adminSignedIn = true
  const account = async (username: string) => {
    const people = await adminApi<{ items: { id: number; username: string; name: string }[] }>('GET', `/v1/admin/users?q=${username}&limit=20`)
    const found = people.body?.items.find((one) => one.username === username)
    expect(found, `the smoke stack has ${username}`).toBeTruthy()
    return found!
  }
  const found = await account(USERNAME)
  webuser = { id: found.id, name: found.name }
  adminId = (await account(ADMIN_USERNAME)).id

  userContext = await browser.newContext(testInfo.project.use)
  user = await userContext.newPage()
  await user.goto('/signin/')
  await signIn(user)
  await expect(user.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
})

test.afterAll(async () => {
  // Each whatever the run got to, and each even when another fails; the first failure is thrown at the end
  let failed: unknown
  const attempt = async (step: () => Promise<void>) => {
    try {
      await step()
    } catch (failure) {
      failed ??= failure
    }
  }
  if (adminSignedIn) {
    // Already free, it answers the document as it is
    if (docNumber) await attempt(async () => expect((await adminApi('DELETE', `/v1/documents/${docNumber}/checkout`)).status, 'releasing the check-out').toBe(200))
    if (templateId)
      await attempt(async () => {
        const live = await adminApi('GET', `/v1/admin/templates/${templateId}`)
        if (live.status === 200) expect((await adminApi('DELETE', `/v1/admin/templates/${templateId}`)).status, 'deleting the template').toBe(200)
      })
  }
  if (api) {
    const context = api
    if (token) await attempt(async () => void (await context.delete('/api/v1/auth/tokens/current', authorized(token))))
    await attempt(() => context.dispose())
  }
  await attempt(async () => void (await userContext?.close()))
  await attempt(async () => void (await adminContext?.close()))
  if (failed !== undefined) throw failed
})

test("Checked Out lists webuser's check-out, held by the browser; Release… asks, frees it, and the User app finds it free", async () => {
  // webuser checks it out on the web page, so no computer holds it
  const details = await chooseDocument(user)
  await details.getByRole('button', { name: 'Check Out' }).click()
  await expect(details.getByRole('group', { name: 'Check-Out Info' })).toBeVisible()

  // Monitoring's entry, then the list filtered to webuser through the address, as the person search writes it
  await admin.getByRole('navigation', { name: 'Navigation' }).getByRole('region', { name: 'Monitoring' }).getByRole('link', { name: 'Checked Out', exact: true }).click()
  await expect(main(admin).getByRole('heading', { level: 1, name: 'Checked Out' })).toBeVisible()
  await admin.goto(`/admin/checked-out?user=${webuser.id}`)
  await expect(main(admin).getByRole('combobox', { name: 'Person' })).toHaveValue(webuser.name)
  const list = main(admin).getByRole('grid', { name: 'Checked Out' })
  const row = list.getByRole('row', { name: escape(FILE) })
  await expect(row).toBeVisible()
  await expect(row.getByRole('gridcell', { name: 'The browser', exact: true })).toBeVisible()
  await expect(row.getByRole('link', { name: webuser.name, exact: true })).toHaveAttribute('href', `/admin/users/${webuser.id}`)

  await row.getByRole('button', { name: `Release ${FILE}`, exact: true }).click()
  const question = admin.getByRole('alertdialog', { name: `Release ${FILE}?`, exact: true })
  await expect(question).toContainText(`${webuser.name}'s check-out ends. What they haven't saved to Healdan is lost.`)
  await question.getByRole('button', { name: 'Release', exact: true }).click()
  await expect(question).toBeHidden()
  await toast(admin, `Released ${FILE}`)
  await expect(row).toHaveCount(0)

  // The server has it free, and the User app offers Check Out again once it reads it afresh
  const freed = await call<{ hold: unknown }>(api!.get(`/api/v1/documents/${docNumber}`, authorized(token)), 'the document after the release')
  expect(freed.hold, 'free after the release').toBeNull()
  const again = await chooseDocument(user)
  await expect(again.getByRole('button', { name: 'Check Out' })).toBeVisible()
  await expect(again.getByRole('group', { name: 'Check-Out Info' })).toHaveCount(0)
})

test("Signed In's Sign Out ends one browser session of webuser's, whose page then lands on the sign-in page", async ({ browser }, testInfo) => {
  // A second browser session of webuser's, told from the others by the key it adds to Signed In
  const before = new Set(await webuserBrowserSessions())
  const second = await browser.newContext(testInfo.project.use)
  try {
    const page = await second.newPage()
    await page.goto('/signin/')
    await signIn(page)
    await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
    const added = (await webuserBrowserSessions()).filter((key) => !before.has(key))
    expect(added, 'the second sign-in opened one browser session').toHaveLength(1)
    const key = added[0]!

    await admin.getByRole('navigation', { name: 'Navigation' }).getByRole('region', { name: 'Monitoring' }).getByRole('link', { name: 'Signed In', exact: true }).click()
    await expect(main(admin).getByRole('heading', { level: 1, name: 'Signed In' })).toBeVisible()
    // The admin's own session, the one this page uses, is marked You and has no Sign Out. Newest first, as the list
    // breaks a tie by the sign-in, oldest first: the other specs' admin sessions stay open, and with more of them than
    // the list's first rows (as in a run of both browsers) the person order put this one out of sight
    await admin.goto(`/admin/signed-in?user=${adminId}&through=browser&sort=signedIn&order=desc`)
    const own = main(admin).getByRole('grid', { name: 'Signed In' }).getByRole('row').filter({ has: admin.getByText('You', { exact: true }) })
    await expect(own).toHaveCount(1)
    await expect(own.getByRole('button')).toHaveCount(0)

    await admin.goto(`/admin/signed-in?user=${webuser.id}&through=browser&sort=signedIn&order=desc`)
    const row = main(admin).getByRole('grid', { name: 'Signed In' }).locator(`[data-row-key="${key}"]`)
    await expect(row).toBeVisible()
    await expect(row.getByRole('gridcell', { name: 'The browser', exact: true })).toBeVisible()
    await row.getByRole('button', { name: `Sign Out ${webuser.name} in the Browser`, exact: true }).click()
    const question = admin.getByRole('alertdialog', { name: `Sign ${webuser.name} Out of the Browser?`, exact: true })
    await expect(question).toContainText('That browser goes to the sign-in page at its next request.')
    await question.getByRole('button', { name: 'Sign Out', exact: true }).click()
    await expect(question).toBeHidden()
    await toast(admin, `Signed ${webuser.name} out of the browser`)
    await expect(row).toHaveCount(0)

    // Only that session went: the spec's first webuser page is still signed in, below. Another of webuser's sessions,
    // an earlier spec's or run's, may reach its time-out meanwhile, so the list isn't compared whole
    const after = new Set(await webuserBrowserSessions())
    expect(after.has(key), 'the session signed out').toBe(false)

    // Its page, loaded again, goes to sign in; the spec's first webuser page is still signed in
    await page.reload()
    await expect(page).toHaveURL(/\/signin\//)
    await user.goto('/app/')
    await expect(user.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  } finally {
    await second.close()
  }
})

test("A template deleted from its page is on Workspace Templates' Deleted tab, and Restore puts it back", async () => {
  const made = await adminApi<{ id: number; name: string }>('POST', '/v1/admin/templates', { name: TEMPLATE })
  expect(made.status, 'making the template').toBe(201)
  templateId = made.body!.id

  await admin.goto(`/admin/templates/${templateId}`)
  await expect(main(admin).getByRole('heading', { level: 1, name: TEMPLATE })).toBeVisible()
  await main(admin).getByRole('button', { name: 'Delete', exact: true }).click()
  const remove = admin.getByRole('alertdialog', { name: `Move the Template ${TEMPLATE} to the Trash?`, exact: true })
  await expect(remove).toContainText('You can put it back, with its folders, from the Deleted tab of Workspace Templates.')
  await remove.getByRole('button', { name: 'Move to Trash', exact: true }).click()
  await expect(admin).toHaveURL(/\/admin\/templates$/)

  const tabs = main(admin).getByRole('tablist', { name: 'Workspace Templates' })
  await tabs.getByRole('tab', { name: /^Deleted \(\d+\)$/ }).click()
  await expect(admin).toHaveURL(/\/admin\/templates\?tab=deleted$/)
  const deleted = main(admin).getByRole('grid', { name: 'Deleted Templates' })
  const row = deleted.getByRole('row', { name: escape(TEMPLATE) })
  await expect(row).toBeVisible()
  await expect(row.getByRole('gridcell', { name: "While it's in the Trash", exact: true })).toBeVisible()
  await row.getByRole('button', { name: `Restore ${TEMPLATE}`, exact: true }).click()
  const restore = admin.getByRole('alertdialog', { name: `Restore ${TEMPLATE}?`, exact: true })
  await restore.getByRole('button', { name: 'Restore', exact: true }).click()
  await expect(restore).toBeHidden()
  await toast(admin, `Restored ${TEMPLATE}`)
  await expect(row).toHaveCount(0)

  await tabs.getByRole('tab', { name: /^Templates \(\d+\)$/ }).click()
  await expect(main(admin).getByRole('grid', { name: 'Workspace Templates' }).getByRole('row', { name: escape(TEMPLATE) })).toBeVisible()
  const back = await adminApi<{ id: number; name: string }>('GET', `/v1/admin/templates/${templateId}`)
  expect(back.status, 'the template, live again').toBe(200)
  expect(back.body!.name).toBe(TEMPLATE)
})
