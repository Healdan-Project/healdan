// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type Page } from '@playwright/test'
import { PASSWORD, apiContext, authorized, deviceToken, fileDocument, handOver, matterFolders, specsFolder } from './helpers'
import { expectNoViolations } from './axe'

// The helper's Open page at /helper/open (the helper pages' spec, sections 4 and 8), in a browser signed in as the Healdan
// Helper signs its web view in: a device token of this run's own, then the handover's two calls. With no helper to talk to,
// the page reads its request from the address (`fromApp` and `editable`) and keeps what it would send in
// window.healdanHelper.sent (the bridge's test path, which sends no `ready`). The spec files two documents of its own into
// the E2E folder of matter 1.1's Documents, an office one and a text one, finds each by typing its doc # in the search box
// (the jump), and checks what Open sends: a document of an editable kind opens for editing, a text file read-only, and
// neither names a version. Axe checks the page with a document chosen, in both themes. Nothing is opened: the page only says
// what the helper should open.
// The two documents stay on the stack, one pair per browser per run, as other specs' do; the run's token is revoked at the end,
// which closes every session handed over from it. Both browser projects run this file against one stack, each with its own run.
const RUN = `hop${Date.now().toString(36)}`
const OFFICE = `Open page ${RUN}.docx`
const TEXT = `Open page ${RUN}.txt`
// What the helper sends for the app it opens from: a comma between the extensions is written %2C, as the Save page's formats are
const OPEN_PAGE = '/helper/open?fromApp=1&editable=.docx%2C.odt'

let api: APIRequestContext | undefined
let token = ''
let office = 0
let text = 0

test.beforeAll(async ({ playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  const where = await matterFolders(api, token)
  const folder = await specsFolder(api, token, where.documents)
  office = await fileDocument(api, token, folder, OFFICE, 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', Buffer.from(`office ${RUN}`))
  text = await fileDocument(api, token, folder, TEXT, 'text/plain', Buffer.from(`text ${RUN}`))
})

test.afterAll(async () => {
  if (!api) return
  try {
    // Revoking the token closes every session handed over from it
    if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
  } finally {
    await api.dispose()
  }
})

const foot = (page: Page) => page.getByRole('contentinfo')
const open = (page: Page) => foot(page).getByRole('button', { name: 'Open', exact: true })
const sent = (page: Page) => page.evaluate(() => (window as unknown as { healdanHelper?: { sent?: unknown[] } }).healdanHelper?.sent ?? null)

/** Types the doc # in the search box and presses Enter: the page shows that document, alone and chosen */
async function jumpTo(page: Page, docNumber: number) {
  await page.getByLabel('Search', { exact: true }).fill(`#${docNumber}`)
  await page.keyboard.press('Enter')
  await expect(page.getByRole('main').getByRole('heading', { level: 1, name: `Document # ${docNumber}` })).toBeVisible()
  await expect(open(page)).toBeEnabled()
}

test('opens as the helper opens it, takes a doc # and Enter to the document, and sends one open for it', async ({ page }) => {
  await handOver(page, api!, token, OPEN_PAGE)
  await expect(page).toHaveURL((url) => url.pathname === '/helper/open' && url.searchParams.get('fromApp') === '1')
  // The window's parts: the pick-mode pane with Documents among the places, the middle's list, the Details on the right and the foot
  await expect(page.getByRole('heading', { level: 1, name: 'Recent Documents' })).toBeVisible()
  await expect(page.getByRole('complementary', { name: 'Details' })).toBeVisible()
  await expect(page.getByText('Choose a document to see its properties and versions.')).toBeVisible()
  await expect(open(page)).toBeDisabled()
  // fromApp: the helper was asked from an office app, so it can open from the computer instead
  await expect(foot(page).getByRole('button', { name: 'Open from Local Computer…' })).toBeVisible()
  await expect(page.getByRole('checkbox', { name: 'Open Read-Only' })).not.toBeChecked()

  await jumpTo(page, office)
  // The header's line under the name, as the Properties page writes it: #doc · vversion · size
  await expect(page.getByRole('complementary', { name: 'Details' }).getByText(new RegExp(`^#${office} · v`))).toBeVisible()
  await expect(page.getByRole('checkbox', { name: 'Open Read-Only' })).not.toBeChecked()

  await open(page).click()
  await expect.poll(() => sent(page)).toHaveLength(1)
  // The document's own file, for editing: no version, not read-only
  expect(await sent(page)).toEqual([{ type: 'open', docNumber: office, version: null, readOnly: false }])
})

test('opens a document of a kind the app cannot edit read-only, saying so', async ({ page }) => {
  await handOver(page, api!, token, OPEN_PAGE)
  await jumpTo(page, text)
  const readOnly = page.getByRole('checkbox', { name: 'Open Read-Only' })
  await expect(readOnly).toBeChecked()
  await expect(readOnly).toBeDisabled()
  await expect(page.getByText('Only office documents can be edited from here: this one opens read-only.')).toBeVisible()
  await open(page).click()
  await expect.poll(() => sent(page)).toHaveLength(1)
  expect(await sent(page)).toEqual([{ type: 'open', docNumber: text, version: null, readOnly: true }])
})

// As the other apps' pages are checked, in the light theme and the dark one
for (const scheme of ['light', 'dark'] as const) {
  test(`has no accessibility violations with a document chosen, in the ${scheme} theme`, async ({ browser }, testInfo) => {
    const context = await browser.newContext({ ...testInfo.project.use, colorScheme: scheme })
    try {
      const page = await context.newPage()
      await handOver(page, api!, token, OPEN_PAGE)
      await expect(page.getByRole('heading', { level: 1, name: 'Recent Documents' })).toBeVisible()
      await jumpTo(page, office)
      await expectNoViolations(page, `the Open page with a document chosen, ${scheme}`)
    } finally {
      await context.close()
    }
  })
}
