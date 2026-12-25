// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, apiContext, authorized, call, deviceToken, escape, fileDocument, matterFolders, sessionApi, signIn } from './helpers'

// Finding in the User app (M6 spec section 6.3): the search box and its scopes, a matter opened by its number, My Matters
// and its tree, a document found by its words and by its #, Filters, and Copy Link. The documents are made here, through
// the API with a device token, in matter 1.1's Documents folder (which the smoke fixture makes), with names that are
// this run's own, so nothing depends on what an earlier step left. Both browser projects run this file against one
// stack, each with its own run.
//
// One test finds a document by a custom property's value (the search box property values spec, section 7). The stack's
// admin adds a Text property for it, limited to a Class of the run's own so that no other spec's form shows it, through
// the admin API, which takes a web session alone, so from a page of the admin's. afterAll takes the value and the Class
// off the document, deletes it and removes it from the Trash, then removes the property and the Class. A run that's
// killed rather than one that fails leaves them on the stack.
const RUN = `fnd${Date.now().toString(36)}`
const NAMES = { alpha: `Charterparty ${RUN} Alpha.txt`, beta: `Charterparty ${RUN} Beta.txt`, scan: `Charterparty ${RUN} Scan.png` }
// One pixel, for the Picture among the documents
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64')
/** Eight letters, so the index takes them as one word, which nothing else on the stack holds */
const letters = () => Array.from({ length: 8 }, () => String.fromCharCode(97 + Math.floor(Math.random() * 26))).join('')
// The document found by a value: neither its name nor its text holds the value, nor any of them the run's word, which
// the other tests count the documents of
const BILL = { name: `Freight Bill ${letters()}.txt`, value: `INV-${letters().toUpperCase()}` }

let api: APIRequestContext | undefined
let token = ''
let matterFolder = 0
let documentsFolder = 0
let alpha = 0
/** What the test of a property's value made, as far as it got: the Class, the property's label and internal name, and the document's doc # */
const made = { docClass: '', label: '', property: '', bill: 0 }
let adminContext: BrowserContext | undefined
let admin: Page

const file = (folderId: number, name: string, mimeType: string, buffer: Buffer) => fileDocument(api!, token, folderId, name, mimeType, buffer)

test.beforeAll(async ({ playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  const folders = await matterFolders(api, token)
  matterFolder = folders.matter
  documentsFolder = folders.documents
  const documents = { id: folders.documents }
  // The contents don't hold the run's word, so a hit is the title's: the search looks in both
  alpha = await file(documents.id, NAMES.alpha, 'text/plain', Buffer.from('Quarterly note, first'))
  await file(documents.id, NAMES.beta, 'text/plain', Buffer.from('Quarterly note, second'))
  await file(documents.id, NAMES.scan, 'image/png', PNG)
  // The matter starts out of My Matters, whatever the other browser's run left
  await api.delete(`/api/v1/me/matters/${matterFolder}`, authorized(token))
})

test.afterAll(async () => {
  // beforeAll may have failed before there was anything to clean up
  if (!api) return
  // Each step even when one before it fails; the first failure is thrown at the end
  let failed: unknown
  const attempt = async (step: () => Promise<void>) => {
    try {
      await step()
    } catch (failure) {
      failed ??= failure
    }
  }
  // By its label, as an add that failed after the server's write leaves no internal name in `made`
  if (made.label && !made.property)
    await attempt(async () => {
      const answer = await sessionApi<{ custom: CustomProperty[] }>(admin, 'GET', '/v1/admin/properties')
      expect(answer.status, 'GET /admin/properties').toBe(200)
      made.property = named(answer.body!.custom, made.label)
    })
  // The document first, as only what holds nothing can be removed: the value, then the Class, taken off it. The value on
  // its own, as one sent with a Class its property doesn't apply to is refused. Then it's deleted, even when they failed
  if (made.bill) {
    for (const name of [made.property, 'docclass']) await attempt(() => takeOffBill(name))
    let trashed = 0
    await attempt(async () => {
      trashed = (await call<{ id: number }>(api!.delete(`/api/v1/documents/${made.bill}`, authorized(token)), `deleting # ${made.bill}`)).id
    })
    if (trashed) await attempt(() => call(api!.delete(`/api/v1/trash/${trashed}`, authorized(token)), `removing # ${made.bill} from the Trash`))
  }
  if (made.property) await attempt(() => removed(`/admin/properties/custom?name=${encodeURIComponent(made.property)}`))
  if (made.docClass) await attempt(() => removed(`/admin/properties/classes?class=${encodeURIComponent(made.docClass)}`))
  await adminContext?.close()
  if (token) {
    if (matterFolder) await api.delete(`/api/v1/me/matters/${matterFolder}`, authorized(token))
    await api.delete('/api/v1/auth/tokens/current', authorized(token))
  }
  await api.dispose()
  if (failed !== undefined) throw failed
})

interface CustomProperty {
  name: string
  label: string
}

/** The internal name of the property with a label, or '' when there's none */
const named = (custom: CustomProperty[], label: string) => custom.find((one) => one.label === label)?.name ?? ''

/** Removes one of the admin's lists' entries; one that isn't there is fine */
async function removed(path: string) {
  const answer = await sessionApi(admin, 'DELETE', `/v1${path}`)
  expect([200, 404], `DELETE ${path}: HTTP ${answer.status}`).toContain(answer.status)
}

/** Takes one of the document's own values off it, by the property's name */
async function takeOffBill(name: string) {
  await call(api!.patch(`/api/v1/documents/${made.bill}/properties`, { ...authorized(token), data: { values: { [name]: null } } }), `taking ${name} off # ${made.bill}`)
}

const box = (page: Page) => page.getByRole('combobox', { name: 'Search' })
const main = (page: Page) => page.getByRole('main')

async function start(page: Page) {
  await page.goto('/signin/')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
}

// Search is full text, which the index fills a moment after a document is filed: the search is asked again until the
// document shows.
async function searchUntilFound(page: Page, words: string, name: string) {
  const row = main(page).getByRole('row', { name: new RegExp(name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')) })
  await expect(async () => {
    await page.goto(`/app/search?scope=documents&q=${encodeURIComponent(words)}`)
    await expect(row).toBeVisible({ timeout: 4_000 })
  }).toPass({ timeout: 80_000, intervals: [1_000, 2_000, 3_000] })
  return row
}

test('opens matter 1.1 through the Matters scope, adds it to My Matters and opens it from the tree', async ({ page }) => {
  await start(page)
  await page.getByRole('button', { name: /Search In/ }).click()
  await page.getByRole('menuitem', { name: 'Matters' }).click()
  await expect(page.getByRole('button', { name: /Search In.*Matters/ })).toBeVisible()
  await box(page).fill('1.1')
  await box(page).press('Enter')
  await expect(page).toHaveURL(new RegExp(`/app/folders/${matterFolder}$`))
  await expect(main(page).getByRole('heading', { level: 1 })).toContainText('Smoke Matter')

  const nav = page.getByRole('navigation', { name: 'Navigation' })
  await page.getByRole('button', { name: 'Add This Matter to My Matters' }).click()
  const tree = nav.getByRole('treegrid', { name: 'My Matters' })
  await expect(tree.getByRole('row', { name: /Smoke Matter/ })).toBeVisible()

  // Away, and back by the tree
  await page.getByRole('link', { name: 'Healdan' }).click()
  await expect(page).toHaveURL(/\/app\/$/)
  await tree.getByRole('row', { name: /Smoke Matter/ }).click()
  await expect(page).toHaveURL(new RegExp(`/app/folders/${matterFolder}$`))
  await expect(main(page).getByRole('heading', { level: 1 })).toContainText('Smoke Matter')
})

test('finds a document by its title, and by its #', async ({ page }) => {
  await start(page)
  await box(page).fill(RUN)
  await box(page).press('Enter')
  await expect(page).toHaveURL(/\/app\/search\?scope=documents&q=/)
  await expect(main(page).getByRole('heading', { level: 1, name: `"${RUN}"` })).toBeVisible()
  // The suggestions and the first search may come before the index has the documents
  await searchUntilFound(page, RUN, NAMES.alpha)
  // The Indexer may have reached one of the two and not yet the other, so the second is waited for in the same way
  await searchUntilFound(page, RUN, NAMES.beta)
  // The Matter column says where each is
  await expect(main(page).getByRole('row', { name: new RegExp(NAMES.alpha.replace('.', '\\.')) })).toContainText('Smoke Matter')

  await box(page).fill(`#${alpha}`)
  await box(page).press('Enter')
  await expect(page).toHaveURL(new RegExp(`/app/doc/${alpha}$`))
  await expect(main(page).getByRole('heading', { level: 1, name: `Document # ${alpha}` })).toBeVisible()
  const details = page.getByRole('region', { name: 'Details' })
  await expect(details.getByRole('heading', { name: NAMES.alpha })).toBeVisible()
  await expect(details.getByText('Location')).toBeVisible()
})

test("the search box finds a document by a property's value", async ({ page, browser }, testInfo) => {
  await test.step('a document of a Class of its own, with a value in a Text property', async () => {
    expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
    adminContext = await browser.newContext(testInfo.project.use)
    admin = await adminContext.newPage()
    await admin.goto('/signin/')
    await signIn(admin, { username: ADMIN_USERNAME, password: ADMIN_PASSWORD })
    await expect(admin).toHaveURL(/\/app\/$/)
    // Counted as made before the call, so afterAll removes it whatever happens after the server's write
    made.docClass = `Spec Bills ${letters()}`
    const classes = await sessionApi(admin, 'POST', '/v1/admin/properties/classes', { name: made.docClass })
    expect(classes.status, `adding ${made.docClass}`).toBe(200)
    made.label = `Spec Bill No ${letters()}`
    const added = await sessionApi<{ custom: CustomProperty[] }>(admin, 'POST', '/v1/admin/properties/custom', { label: made.label, kind: 'TEXT', classes: [made.docClass] })
    expect(added.status, `adding ${made.label}`).toBe(200)
    made.property = named(added.body!.custom, made.label)
    expect(made.property, `${made.label}'s internal name`).not.toBe('')
    made.bill = await fileDocument(api!, token, documentsFolder, BILL.name, 'text/plain', Buffer.from('Carriage to the northern depot'), {
      docclass: made.docClass,
      [made.property]: BILL.value,
    })
  })

  await start(page)
  // In small letters, as the case doesn't matter. The database finds it, so it's there at once, whatever the index has
  const typed = BILL.value.toLowerCase()
  await box(page).fill(typed)
  await box(page).press('Enter')
  await expect(page).toHaveURL(/\/app\/search\?scope=documents&q=/)
  await expect(main(page).getByRole('heading', { level: 1, name: `"${typed}"` })).toBeVisible()
  const row = main(page).getByRole('row', { name: escape(BILL.name) })
  await expect(row).toBeVisible()

  await row.getByRole('rowheader').click()
  const details = page.getByRole('region', { name: 'Details' })
  await expect(details.getByRole('heading', { name: BILL.name })).toBeVisible()
  await expect(details.getByRole('definition').filter({ hasText: BILL.value })).toBeVisible()
})

test('filters the results by file type', async ({ page }) => {
  await start(page)
  await searchUntilFound(page, RUN, NAMES.scan)
  const results = main(page)
  await page.getByRole('button', { name: /^Filters/ }).click()
  const filters = page.getByRole('region', { name: 'Filters' })
  // The counts are the server's, over what the search found: the picture, and the two text files under Other
  await expect(filters.getByRole('checkbox', { name: 'Picture, 1' })).toHaveCount(1)
  await expect(filters.getByRole('checkbox', { name: 'Other, 2' })).toHaveCount(1)
  // The checkbox itself is hidden under its label, as a person would click the words
  await filters.getByText(/^Picture/).click()
  await expect(filters.getByRole('checkbox', { name: /^Picture/ })).toBeChecked()
  await expect(page).toHaveURL(/type=picture/)
  await expect(results.getByRole('row', { name: new RegExp(NAMES.scan.replace('.', '\\.')) })).toBeVisible()
  await expect(results.getByRole('row', { name: new RegExp(NAMES.alpha.replace('.', '\\.')) })).toHaveCount(0)
  await expect(results.getByRole('group', { name: 'Filters in Use' })).toContainText('Picture')
  await expect(results.getByText('1 document', { exact: true })).toBeVisible()
})

test('copies a document link and follows it', async ({ page, context, browserName }) => {
  // Chromium lets a test read the real clipboard once it's allowed. WebKit has no such permission, so, as the page
  // writes through navigator.clipboard.writeText, what it writes is also kept on window, and the link is read from there.
  if (browserName === 'chromium') await context.grantPermissions(['clipboard-read', 'clipboard-write'])
  await page.addInitScript(() => {
    const clipboard = navigator.clipboard
    const write = clipboard.writeText.bind(clipboard)
    clipboard.writeText = async (text: string) => {
      ;(window as unknown as { copied?: string }).copied = text
      await write(text).catch(() => {})
    }
  })
  await start(page)
  await searchUntilFound(page, RUN, NAMES.alpha)
  await main(page).getByRole('row', { name: new RegExp(NAMES.alpha.replace('.', '\\.')) }).getByRole('rowheader').click()
  const details = page.getByRole('region', { name: 'Details' })
  await expect(details.getByRole('heading', { name: NAMES.alpha })).toBeVisible()
  await details.getByRole('button', { name: 'Copy Link' }).click()
  await expect(page.getByText('Link copied')).toBeVisible()

  const link = await page.evaluate(() => (window as unknown as { copied?: string }).copied)
  expect(link).toMatch(new RegExp(`/app/doc/${alpha}$`))
  if (browserName === 'chromium') expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(link)

  await page.goto(link!)
  await expect(page).toHaveURL(new RegExp(`/app/doc/${alpha}$`))
  await expect(main(page).getByRole('heading', { level: 1, name: `Document # ${alpha}` })).toBeVisible()
  await expect(page.getByRole('region', { name: 'Details' }).getByRole('heading', { name: NAMES.alpha })).toBeVisible()
})
