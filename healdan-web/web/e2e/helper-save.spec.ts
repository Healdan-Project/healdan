// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type Page } from '@playwright/test'
import { PASSWORD, apiContext, authorized, call, deviceToken, handOver, matterFolders, secondMatterFolders, sessionApi, signIn, tabTo } from './helpers'
import { expectNoViolations } from './axe'

// The helper's Save page at /helper/save (the helper's Save page spec, sections 6, 7.1a, 8.2 and 9), in a browser signed in
// as the Healdan Helper signs its web view in: a device token of this run's own, then the handover's two calls. With no
// helper to talk to, the page reads its request from the address and keeps what it would send in
// window.healdanHelper.sent (the bridge's test path). The page opens in the pick-mode pane, files into matter 1.1's
// Documents folder (which the smoke fixture makes), opened from My Matters, keeps Save off for a name with a / in it, and
// sends one save message; the session it was handed is no session to the User app, and it ends once the page has
// answered. Axe checks the page with a folder open, in
// both themes, and File Format, the form's last field, comes above the foot when tabbed to at the window's size. A browser
// with no session, or with an ordinary web session, gets 401 at the page. Nothing is filed: the page only says where the
// helper should file.
// The pane's + adds matter 1.4, found by the search, to My Matters (#418), and the handed-over session may.
// It leaves the stack as it found it: matter 1.1 goes into webuser's My Matters only if it wasn't there, and comes out
// again at the end, matter 1.4 is taken out for the + and put back only if it was there, the run's token is revoked, which closes any session handed over from it, and the web session the
// 401 test signs in is ended. Both browser projects run this file against one stack, each with its own run.
const RUN = `hsv${Date.now().toString(36)}`
// The request, as the helper would send it: a name and the formats LibreOffice offers. The comma between the formats is
// written %2C: the handover's `to` takes only ReturnPath's characters, which have no comma, and a `to` with one lands on
// /helper/save with no query. URLSearchParams gives the page the comma back.
const NAME = 'Spec letter'
const SAVE_PAGE = '/helper/save?name=Spec%20letter&formats=odt%2Cdocx'

let api: APIRequestContext | undefined
let token = ''
let matterFolder = 0
let documentsFolder = 0
let addedMatter = false

test.beforeAll(async ({ playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  const where = await matterFolders(api, token)
  matterFolder = where.matter
  documentsFolder = where.documents
  // The pane's tree is My Matters: the matter goes in for the run, unless webuser already has it
  const mine = await call<{ items: { folderId: number }[] }>(api.get('/api/v1/matters/mine', authorized(token)), 'My Matters')
  if (!mine.items.some((one) => one.folderId === matterFolder)) {
    await call(api.put(`/api/v1/me/matters/${matterFolder}`, authorized(token)), 'adding matter 1.1 to My Matters')
    addedMatter = true
  }
})

test.afterAll(async () => {
  if (!api) return
  try {
    if (token && addedMatter) await call(api.delete(`/api/v1/me/matters/${matterFolder}`, authorized(token)), 'taking matter 1.1 out of My Matters')
  } finally {
    // Revoking the token closes every session handed over from it, whether the matter came out or not
    if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
    await api.dispose()
  }
})

const pane = (page: Page) => page.getByRole('navigation', { name: 'Navigation' })
const foot = (page: Page) => page.getByRole('contentinfo')
const save = (page: Page) => foot(page).getByRole('button', { name: 'Save', exact: true })
/** My Matters › 1.1 – Smoke Matter › Documents, from the pane's tree */
async function openDocuments(page: Page) {
  const tree = pane(page).getByRole('treegrid', { name: 'My Matters' })
  await tree.locator(`[data-tree-key="${matterFolder}"]`).getByRole('button', { name: /expand/i }).click()
  await tree.locator(`[data-tree-key="${documentsFolder}"]`).click()
  await expect(page.getByRole('main').getByRole('heading', { level: 1, name: 'Documents' })).toBeVisible()
}
const sent = (page: Page) => page.evaluate(() => (window as unknown as { healdanHelper?: { sent?: unknown[] } }).healdanHelper?.sent ?? null)

test('opens as the helper opens it, files into the folder chosen in My Matters, and sends one save message', async ({ page, context }) => {
  await handOver(page, api!, token, SAVE_PAGE)
  // The redeem's 302 lands on the page with its request, and the page draws the window
  await expect(page).toHaveURL((url) => url.pathname === '/helper/save' && url.searchParams.get('name') === NAME)
  await expect(page.getByRole('heading', { name: 'New Document Properties' })).toBeVisible()
  await expect(page.getByRole('heading', { level: 1, name: 'Recent Folders' })).toBeVisible()

  // The pick-mode pane: places to choose from, and nothing of the User app's own
  const recent = pane(page).getByRole('region', { name: 'Recent', exact: true })
  await expect(recent.getByRole('button', { name: 'Folders', exact: true })).toBeVisible()
  await expect(recent.getByRole('button', { name: 'Clients', exact: true })).toBeVisible()
  await expect(recent.getByRole('button')).toHaveCount(2)
  await expect(pane(page).getByRole('treegrid', { name: 'My Matters' })).toBeVisible()
  await expect(pane(page).getByText('Trash', { exact: true })).toHaveCount(0)
  await expect(pane(page).getByText(/^Checked Out to Me/)).toHaveCount(0)
  await expect(pane(page).getByRole('button', { name: /^More for / })).toHaveCount(0)

  // The request from the address: the name, and the first format offered
  await expect(page.getByRole('textbox', { name: 'Name' })).toHaveValue(NAME)
  const format = page.getByRole('combobox', { name: 'File Format' })
  await expect(format).toHaveValue('odt')
  await expect(format.locator('option:checked')).toHaveText('OpenDocument Text (.odt)')
  await expect(save(page)).toBeDisabled()
  await expect(foot(page).getByRole('status')).toHaveText('Choose a folder to file the document in.')

  await openDocuments(page)
  await expect(foot(page).getByRole('status')).toHaveText('Saves into Documents')
  await expect(save(page)).toBeEnabled()

  // The helper's own name rule, which the page checks first: a / is refused in the native window's words, and the name
  // put back turns Save on again
  const name = page.getByRole('textbox', { name: 'Name' })
  await name.fill('Spec/letter')
  await expect(foot(page).getByRole('status')).toHaveText("A name can't contain / or \\.")
  await expect(save(page)).toBeDisabled()
  await name.fill(NAME)
  await expect(foot(page).getByRole('status')).toHaveText('Saves into Documents')
  await expect(save(page)).toBeEnabled()

  // The handed-over session is the device's: to the User app, in another tab of the same browser, it is no session at
  // all. Asked here, while the page holds it, as the page ends it once it has answered. The page's own calls still work.
  const app = await context.newPage()
  await app.goto('/app/')
  await expect(app).toHaveURL(/\/signin\/$/)
  await app.close()
  expect((await sessionApi(page, 'GET', '/v1/me')).status, "the page's session after the User app's refusal").toBe(200)

  await save(page).click()
  await expect.poll(() => sent(page)).toHaveLength(1)
  const [message] = (await sent(page)) as [Record<string, unknown>]
  // Nothing in the form was changed, so no property differs from the folder's own, and none is sent
  expect(message).toEqual({ type: 'save', folderId: documentsFolder, name: NAME, format: 'odt', properties: {} })
  // Then the page ends its session: the helper files with its own token
  await expect.poll(async () => (await sessionApi(page, 'GET', '/v1/me')).status).toBe(401)
})

// #418: saving into a matter that isn't in My Matters, the person adds it from the page, as the User app's + does
test('adds a matter found by the search to My Matters with the pane\'s +', async ({ page }) => {
  const second = (await secondMatterFolders(api!, token)).matter
  const mineHas = async () =>
    (await call<{ items: { folderId: number }[] }>(api!.get('/api/v1/matters/mine', authorized(token)), 'My Matters')).items.some((one) => one.folderId === second)
  const hadIt = await mineHas()
  if (hadIt) await call(api!.delete(`/api/v1/me/matters/${second}`, authorized(token)), 'taking matter 1.4 out of My Matters')
  try {
    await handOver(page, api!, token, SAVE_PAGE)
    await expect(page.getByRole('heading', { name: 'New Document Properties' })).toBeVisible()
    const add = pane(page).getByRole('button', { name: 'Add This Matter to My Matters' })
    // Recent Folders is in no matter: nothing to add, once My Matters (which holds matter 1.1 for the run) is known
    await expect(page.getByRole('main').getByRole('heading', { level: 1, name: 'Recent Folders' })).toBeVisible()
    await expect(pane(page).getByRole('treegrid', { name: 'My Matters' })).toBeVisible()
    await expect(add).toHaveCount(0)

    await page.getByRole('searchbox', { name: 'Search' }).fill('Second Matter')
    await page.keyboard.press('Enter')
    await page.getByRole('main').getByRole('row', { name: /Second Matter/ }).dblclick()
    await expect(page.getByRole('main').getByRole('heading', { level: 1, name: /Second Matter/ })).toBeVisible()
    await add.click()
    const tree = pane(page).getByRole('treegrid', { name: 'My Matters' })
    await expect(tree.locator(`[data-tree-key="${second}"]`)).toBeVisible()
    await expect(add).toHaveCount(0)
    expect(await mineHas(), 'matter 1.4 in My Matters, as the server has it').toBe(true)
    // Nothing went to the helper: the page is still the person's to save from
    expect(await sent(page)).toEqual([])
  } finally {
    if (!hadIt) await call(api!.delete(`/api/v1/me/matters/${second}`, authorized(token)), 'taking matter 1.4 out of My Matters again')
    else if (!(await mineHas())) await call(api!.put(`/api/v1/me/matters/${second}`, authorized(token)), 'putting matter 1.4 back in My Matters')
  }
})

// As the other apps' pages are checked, in the light theme and the dark one
for (const scheme of ['light', 'dark'] as const) {
  test(`has no accessibility violations with a folder open, in the ${scheme} theme`, async ({ browser }, testInfo) => {
    const context = await browser.newContext({ ...testInfo.project.use, colorScheme: scheme })
    try {
      const page = await context.newPage()
      await handOver(page, api!, token, SAVE_PAGE)
      await expect(page.getByRole('heading', { name: 'New Document Properties' })).toBeVisible()
      await openDocuments(page)
      await expect(save(page)).toBeEnabled()
      await expectNoViolations(page, `the Save page on Documents, ${scheme}`)
    } finally {
      await context.close()
    }
  })
}

// The window the helper opens is about this size: the form's last field, below the rest, is in reach of the Tab key and of
// the form's own scroll, and the foot never covers it
test('brings File Format, the last field, above the foot when tabbed to, in a window of 1100 by 700', async ({ browser }, testInfo) => {
  const context = await browser.newContext({ ...testInfo.project.use, viewport: { width: 1100, height: 700 } })
  try {
    const page = await context.newPage()
    await handOver(page, api!, token, SAVE_PAGE)
    await openDocuments(page)
    await expect(save(page)).toBeEnabled()
    const form = page.getByRole('region', { name: 'New Document Properties' })
    const format = form.getByRole('combobox', { name: 'File Format' })
    const inView = async () => {
      const [field, region, bottom] = await Promise.all([format.boundingBox(), form.boundingBox(), foot(page).boundingBox()])
      return field !== null && region !== null && bottom !== null && field.y >= region.y && field.y + field.height <= Math.min(region.y + region.height, bottom.y)
    }
    // In WebKit, whose selects are taller, the form is taller than its column here and the field starts partly under the
    // foot; in Chromium it fits
    await tabTo(page, format, { from: form.getByRole('textbox', { name: 'Name' }) })
    await expect.poll(inView, { message: 'File Format, focused, is above the foot and inside the form' }).toBe(true)
    // And the form's own scroll, taken to its end, shows the whole field, with room under it
    await form.evaluate((region) => region.scrollTo({ top: region.scrollHeight }))
    await expect.poll(inView).toBe(true)
    const [field, region] = await Promise.all([format.boundingBox(), form.boundingBox()])
    expect(region!.y + region!.height - (field!.y + field!.height), 'the room under File Format at the end of the form').toBeGreaterThanOrEqual(24)
  } finally {
    await context.close()
  }
})

test('is 401 to a browser with no session, and to an ordinary web session', async ({ browser }, testInfo) => {
  const context = await browser.newContext(testInfo.project.use)
  try {
    const page = await context.newPage()
    const none = await page.goto('/helper/save')
    expect(none?.status(), 'with no session').toBe(401)
    // Signed in at the sign-in page, as a person in a browser: still not the helper's
    await page.goto('/signin/')
    await signIn(page)
    await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
    const ordinary = await page.goto('/helper/save')
    expect(ordinary?.status(), 'with a web session that no helper handed over').toBe(401)
    await expect(page).toHaveURL(/\/helper\/save$/)
    // The web session goes with the browser, as a person signing out would end it, so the stack is left as it was
    expect((await sessionApi(page, 'DELETE', '/v1/session')).status, "ending webuser's web session").toBe(204)
  } finally {
    await context.close()
  }
})
