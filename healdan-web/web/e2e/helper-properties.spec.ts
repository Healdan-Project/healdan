// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type Page } from '@playwright/test'
import { PASSWORD, apiContext, authorized, call, deviceToken, fileDocument, handOver, matterFolders, specsFolder } from './helpers'
import { expectNoViolations } from './axe'

// The helper's Properties page at /helper/properties (the helper pages' spec, sections 5 and 8), in a browser signed in as the
// Healdan Helper signs its web view in: a device token of this run's own, then the handover's two calls. With no helper to
// talk to, the page reads its request from the address (`docNumber`) and keeps what it would send in window.healdanHelper.sent
// (the bridge's test path, which sends no `ready`). The spec files a document of its own into the E2E folder of matter 1.1's
// Documents, which holds its filer, webuser, as Author; it empties Author, saves, and asks the API with the token for the
// stored value, which must be gone, and then puts the Author back as it was. Axe checks the page with the form drawn, in both
// themes. The document stays on the stack, one per browser per run, as other specs' do; the run's token is revoked at the end,
// which closes every session handed over from it. Both browser projects run this file against one stack, each with its own run.
const RUN = `hpr${Date.now().toString(36)}`
const NAME = `Properties page ${RUN}.docx`

let api: APIRequestContext | undefined
let token = ''
let docNumber = 0

interface Person {
  id: number
}

test.beforeAll(async ({ playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  const where = await matterFolders(api, token)
  const folder = await specsFolder(api, token, where.documents)
  docNumber = await fileDocument(api, token, folder, NAME, 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', Buffer.from(`properties ${RUN}`))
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

const sent = (page: Page) => page.evaluate(() => (window as unknown as { healdanHelper?: { sent?: unknown[] } }).healdanHelper?.sent ?? null)
const address = () => `/helper/properties?docNumber=${docNumber}`

/** The person the document's Author holds, or null, as the API tells it */
async function authorOf(): Promise<Person | null> {
  const fields = await call<{ items: { name: string; value: unknown }[] }>(api!.get(`/api/v1/documents/${docNumber}/properties`, authorized(token)), `the properties of # ${docNumber}`)
  const value = fields.items.find((field) => field.name === 'author')?.value
  return value !== null && typeof value === 'object' && value !== undefined && 'id' in value ? { id: Number((value as Person).id) } : null
}

test('shows the document, saves a changed Author through the API and sends one saved message', async ({ page }) => {
  const before = await authorOf()
  expect(before, 'a filed document holds its filer as Author').not.toBeNull()
  try {
    await handOver(page, api!, token, address())
    await expect(page).toHaveURL((url) => url.pathname === '/helper/properties' && url.searchParams.get('docNumber') === String(docNumber))
    await expect(page.getByRole('heading', { level: 1, name: NAME })).toBeVisible()
    await expect(page.getByText(new RegExp(`^#${docNumber} · v`))).toBeVisible()

    // Save is off until a value changes: emptying Author (the box left by Tab picks nothing) is the change
    const save = page.getByRole('button', { name: 'Save', exact: true })
    await expect(save).toBeDisabled()
    const author = page.getByRole('combobox', { name: 'Author', exact: true })
    await author.fill('')
    await page.keyboard.press('Tab')
    await expect(author).toHaveValue('')
    await expect(save).toBeEnabled()
    await save.click()

    // One message, and nothing was sent before it; the value is stored
    await expect.poll(() => sent(page)).toHaveLength(1)
    expect(await sent(page)).toEqual([{ type: 'saved' }])
    expect(await authorOf(), 'Author, as the API now has it').toBeNull()
  } finally {
    // The Author as it was found
    await call(api!.patch(`/api/v1/documents/${docNumber}/properties`, { ...authorized(token), data: { values: { author: { id: before!.id } } } }), 'putting the Author back')
  }
  expect(await authorOf(), 'Author, put back').toEqual(before)
})

// As the other apps' pages are checked, in the light theme and the dark one
for (const scheme of ['light', 'dark'] as const) {
  test(`has no accessibility violations with the form drawn, in the ${scheme} theme`, async ({ browser }, testInfo) => {
    const context = await browser.newContext({ ...testInfo.project.use, colorScheme: scheme })
    try {
      const page = await context.newPage()
      await handOver(page, api!, token, address())
      await expect(page.getByRole('heading', { level: 1, name: NAME })).toBeVisible()
      await expect(page.getByRole('combobox', { name: 'Author', exact: true })).toBeVisible()
      await expectNoViolations(page, `the Properties page, ${scheme}`)
    } finally {
      await context.close()
    }
  })
}
