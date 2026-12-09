// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, apiContext, authorized, deviceToken, escape, matterFolders, signIn, specsFolder } from './helpers'

// Healdan Admin's Settings > Properties end to end (Stage 2 spec 6.1, 7.7 and 14.1), as the stack's admin, with webuser
// filing in the User app. Properties is the Settings group's fifth entry, after Documents, and opens the page on its
// three tabs. A Class of the run's own gets three Subclasses, which Move Up and Move Down put in a new order by keyboard,
// the focus kept on the button pressed and each move said in a status in the Notifications region, and a drag of one row
// onto another too. webuser files a document under the Class and a Subclass with the form Upload opens with Option. A
// search folder by the Class and that Subclass, made through the admin API in the run's folder, finds it. The Subclass,
// renamed, carries the document (its Subclass in the User app's details and in the API) and the search folder's rule, which
// still finds it, and Remove is offered for neither the Class nor the Subclass while they're held. A custom Date property
// added on Custom Properties is set on the document in the User app's Edit Properties, shown in its details, and counted
// on the page, whose Edit then offers no Remove Property…. Last, once the document holds none of the run's words (its Class and Subclass follow
// the folder again and its date is cleared) and it's deleted and removed from the Trash, and the search folder's rule
// names no Class and it's deleted too, Remove is offered for the renamed Subclass, and takes the property, a Subclass and
// the Class with the rest.
//
// A document can't be destroyed for good from a test: only the nightly job does, a day or more after its removal from
// the Trash. So the run takes its words off the document first, which is what frees them, as the earlier versions it
// leaves keep their words without holding them. Everything the run adds has names of its own run, one set per browser per
// run, so a second run on the same stack and the other browser never meet it; afterAll does the same again, each step
// tried on its own whatever the run got to, and throws the first failure once everything is closed. It finds what a
// failure may have left between the server's write and the page's word of it: the Class is counted as made before Add is
// pressed, the property is looked up by its label, and every document in the run's folder is cleared and deleted before
// the Class is removed. A run that's killed,
// rather than one that fails, leaves its Class, its property and its folder on the stack. It changes nothing global: the
// Default Class, the smoke stack's Classes and webuser are only read, and the run's folder is in the shared E2E folder.
test.describe.configure({ mode: 'serial' })

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }

/** This run's names, made in beforeAll */
let names = { docClass: '', letter: '', memo: '', note: '', renamed: '', property: '', folder: '', file: '', searchFolder: '' }

let api: APIRequestContext | undefined
let token = ''
/** The run's folder, in the shared E2E folder */
let folderId = 0
/** What the run made, as far as it got: afterAll undoes each */
const made = { docClass: false, property: '', docNumber: 0, searchFolder: 0 }
let adminContext: BrowserContext | undefined
let admin: Page
let signedIn = false
let userContext: BrowserContext | undefined
let user: Page

const main = (page: Page) => page.getByRole('main')
const pane = (page: Page) => page.getByRole('navigation', { name: 'Navigation' })
const settingsGroup = (page: Page) => pane(page).getByRole('region', { name: 'Settings' })
/** A toast: a status, which a screen reader reads out when it comes, in the Notifications region */
const said = (page: Page, text: string) => page.getByRole('region', { name: 'Notifications' }).getByRole('status').filter({ hasText: new RegExp(`^${escape(text).source}$`) })
const classesTable = () => main(admin).getByRole('table', { name: 'Classes', exact: true })
const subclassesTable = () => main(admin).getByRole('table', { name: `Subclasses of ${names.docClass}`, exact: true })
/** The Subclasses' names, as the table lists them: each row's first cell, the heading's row having none */
async function subclassNames(): Promise<string[]> {
  const listed: string[] = []
  for (const row of await subclassesTable().getByRole('row').all()) {
    const cells = row.getByRole('cell')
    if ((await cells.count()) > 0) listed.push(await cells.first().innerText())
  }
  return listed
}
const subclassRow = (name: string) => subclassesTable().getByRole('row').filter({ has: admin.getByRole('cell', { name, exact: true }) })

/** The admin API, asked from the admin's page, so the browser sends it with the web session as the app does */
async function adminApi<T>(method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE', path: string, body?: unknown): Promise<{ status: number; body: T | null }> {
  return admin.evaluate(
    async ({ method, path, body }) => {
      const headers: Record<string, string> = method === 'GET' ? {} : { 'X-Healdan-Client': 'web' }
      if (body !== undefined) headers['Content-Type'] = 'application/json'
      const answer = await fetch(`/api/v1${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
      const text = await answer.text()
      return { status: answer.status, body: text === '' ? null : JSON.parse(text) }
    },
    { method, path, body },
  )
}

interface PropertiesPage {
  classes: { name: string; documents: number; isDefault: boolean; held: boolean; subclasses: { name: string; held: boolean }[] }[]
  custom: { name: string; label: string; kind: string; documents: number; held: boolean }[]
}

/** The page as the admin API answers it */
async function properties(): Promise<PropertiesPage> {
  const answer = await adminApi<PropertiesPage>('GET', '/admin/properties')
  expect(answer.status, 'GET /admin/properties').toBe(200)
  return answer.body!
}

/** A document's stored value of a property, through webuser's token */
async function valueOf(docNumber: number, property: string): Promise<unknown> {
  const answer = await api!.get(`/api/v1/documents/${docNumber}/properties`, authorized(token))
  expect(answer.ok(), `the properties of # ${docNumber}: HTTP ${answer.status()}`).toBe(true)
  const fields = ((await answer.json()) as { items: { name: string; value: unknown }[] }).items
  return fields.find((field) => field.name === property)?.value ?? null
}

/** Opens Properties on its Class and Subclass tab, with the run's Class chosen when it's there */
async function openClasses() {
  await admin.goto('/admin/settings/properties')
  await expect(main(admin).getByRole('heading', { level: 1, name: 'Properties' })).toBeVisible()
  await expect(classesTable()).toBeVisible()
  if (made.docClass) {
    await classesTable().getByRole('button', { name: names.docClass, exact: true }).click()
    await expect(main(admin).getByRole('heading', { level: 2, name: `Subclasses of ${names.docClass}` })).toBeVisible()
  }
}

/** A new name in an Add or Rename dialog, sent, and the toast that says it's done */
async function nameIt(dialog: Locator, field: 'Name' | 'New Name', name: string, button: 'Add' | 'Rename', toast: string) {
  await expect(dialog).toBeVisible()
  await dialog.getByRole('textbox', { name: field }).fill(name)
  await dialog.getByRole('button', { name: button, exact: true }).click()
  await expect(dialog).toBeHidden()
  await expect(said(admin, toast)).toBeVisible()
}

/** Puts a page into a document's or folder's row's details, in the User app */
async function openDetails(page: Page, folder: number, file: string): Promise<Locator> {
  await page.goto(`/app/folders/${folder}`)
  const row = main(page).getByRole('grid').getByRole('row', { name: escape(file) })
  await expect(row).toBeVisible()
  await row.getByRole('rowheader').click()
  const details = page.getByRole('region', { name: 'Details' })
  await expect(details.getByRole('heading', { name: file })).toBeVisible()
  return details
}

/** Removes a Trash item through the Trash's own route, as its owner's Remove does; one gone already is fine */
async function removeFromTrash(id: number, owner: 'webuser' | 'admin') {
  const status = owner === 'webuser' ? (await api!.delete(`/api/v1/trash/${id}`, authorized(token))).status() : (await adminApi('DELETE', `/trash/${id}`)).status
  expect([204, 404], `removing Trash item ${id}: HTTP ${status}`).toContain(status)
}

/** A document holding none of the run's words, deleted and removed from the Trash, through webuser's token */
async function dropDocument(docNumber = made.docNumber, property = made.property) {
  if (!docNumber) return
  const values: Record<string, null> = { docclass: null, docsubclass: null }
  if (property) values[property] = null
  const cleared = await api!.patch(`/api/v1/documents/${docNumber}/properties`, { ...authorized(token), data: { values } })
  expect([200, 404], `clearing the run's words from # ${docNumber}: HTTP ${cleared.status()}`).toContain(cleared.status())
  const deleted = await api!.delete(`/api/v1/documents/${docNumber}`, authorized(token))
  expect([200, 404], `deleting # ${docNumber}: HTTP ${deleted.status()}`).toContain(deleted.status())
  if (deleted.status() === 200) await removeFromTrash(((await deleted.json()) as { id: number }).id, 'webuser')
  if (docNumber === made.docNumber) made.docNumber = 0
}

/** The doc #s of the documents in the run's folder, which a filing that failed before its Filed as # may have left */
async function documentsInFolder(): Promise<number[]> {
  const listed = await api!.get(`/api/v1/folders/${folderId}/children?limit=200`, authorized(token))
  if (listed.status() === 404) return []
  expect(listed.ok(), `listing ${names.folder}: HTTP ${listed.status()}`).toBe(true)
  const items = ((await listed.json()) as { items: { type: string; docNumber?: number }[] }).items
  return items.filter((item) => item.type === 'document' && item.docNumber !== undefined).map((item) => item.docNumber!)
}

/** The search folder's rule naming no Class, then the folder deleted and removed from the admin's Trash */
async function dropSearchFolder() {
  if (!made.searchFolder) return
  const rule = { days: 30, onlyMine: false, kind: 'all', docClass: null, docSubclass: null }
  const changed = await adminApi('PATCH', `/admin/search-folders/${made.searchFolder}`, { rule })
  expect([200, 404], `the search folder's rule naming nothing: HTTP ${changed.status}`).toContain(changed.status)
  const deleted = await adminApi<{ trashItemId: number }>('DELETE', `/admin/folders/${made.searchFolder}`)
  expect([200, 404], `deleting the search folder: HTTP ${deleted.status}`).toContain(deleted.status)
  if (deleted.status === 200) await removeFromTrash(deleted.body!.trashItemId, 'admin')
  made.searchFolder = 0
}

test.beforeAll(async ({ browser, playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  // A time and a random part, so two runs, or the two browsers, never share a name. A Subclass's name is unique among
  // every Class's Subclasses, so each carries the run's tag too
  const stamp = `${Date.now().toString(36)}${Math.floor(Math.random() * 36 ** 4).toString(36)}`
  const run = `${testInfo.project.name}-${stamp}`
  const tag = `${testInfo.project.name.slice(0, 1)}${stamp}`
  names = {
    docClass: `E2E Class ${tag}`,
    letter: `Letter ${tag}`,
    memo: `Memo ${tag}`,
    note: `Note ${tag}`,
    renamed: `Minute ${tag}`,
    property: `Hearing ${tag}`,
    folder: `Properties ${run}`,
    file: `Filed under a Class ${run}.txt`,
    searchFolder: `By Class ${tag}`,
  }
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, `properties-${run}`)
  const { documents } = await matterFolders(api, token)
  const e2e = await specsFolder(api, token, documents)
  const folder = await api.post('/api/v1/folders', { ...authorized(token), data: { parentId: e2e, name: names.folder } })
  expect(folder.ok(), `making ${names.folder}: HTTP ${folder.status()}`).toBe(true)
  folderId = ((await folder.json()) as { id: number }).id
  adminContext = await browser.newContext(testInfo.project.use)
  admin = await adminContext.newPage()
  userContext = await browser.newContext(testInfo.project.use)
  user = await userContext.newPage()
})

test.afterAll(async () => {
  // Each step whatever the run got to, and each even when one before it fails; the first failure is thrown at the end
  let failed: unknown
  const attempt = async (step: () => Promise<void>) => {
    try {
      await step()
    } catch (failure) {
      failed ??= failure
    }
  }
  // The property by its label, as an add that failed after the server's write leaves made.property empty
  if (signedIn && !made.property)
    await attempt(async () => {
      made.property = (await properties()).custom.find((one) => one.label === names.property)?.name ?? ''
    })
  if (api && token) {
    await attempt(dropDocument)
    // Any other document in the run's folder, as one whose filing failed before the page said its doc #
    if (folderId) {
      let left: number[] = []
      await attempt(async () => {
        left = await documentsInFolder()
      })
      // Each on its own, so one that fails doesn't keep the rest
      for (const docNumber of left) await attempt(() => dropDocument(docNumber))
    }
  }
  if (signedIn) {
    await attempt(dropSearchFolder)
    if (made.property) {
      await attempt(async () => {
        const removed = await adminApi('DELETE', `/admin/properties/custom?name=${encodeURIComponent(made.property)}`)
        expect([200, 404], `removing ${names.property}: HTTP ${removed.status}`).toContain(removed.status)
      })
    }
    if (made.docClass) {
      // With its Subclasses
      await attempt(async () => {
        const removed = await adminApi('DELETE', `/admin/properties/classes?class=${encodeURIComponent(names.docClass)}`)
        expect([200, 404], `removing ${names.docClass}: HTTP ${removed.status}`).toContain(removed.status)
      })
    }
  }
  if (api && token && folderId) {
    await attempt(async () => {
      const deleted = await api!.delete(`/api/v1/folders/${folderId}`, authorized(token))
      expect([200, 404], `deleting ${names.folder}: HTTP ${deleted.status()}`).toContain(deleted.status())
      if (deleted.status() === 200) await removeFromTrash(((await deleted.json()) as { id: number }).id, 'webuser')
    })
  }
  await userContext?.close()
  await adminContext?.close()
  if (api) {
    if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
    await api.dispose()
  }
  if (failed !== undefined) throw failed
})

test('Properties is in the Settings group after Documents, and opens its page on three tabs', async () => {
  await admin.goto('/admin/settings/properties')
  await expect(admin).toHaveURL(/\/signin\//)
  await signIn(admin, ADMIN)
  await expect(admin).toHaveURL(/\/admin\/settings\/properties$/)
  signedIn = true

  await expect(settingsGroup(admin).getByRole('link')).toHaveText(['Firm', 'Passwords and Sessions', 'Email', 'Documents', 'Properties', 'Indexing', 'About'])
  await expect(settingsGroup(admin).getByRole('link', { name: 'Properties', exact: true })).toHaveAttribute('aria-current', 'page')
  await expect(main(admin).getByRole('heading', { level: 1, name: 'Properties' })).toBeVisible()
  const tabs = main(admin).getByRole('tablist', { name: 'Property Lists' })
  await expect(tabs.getByRole('tab')).toHaveText(['Class and Subclass', /^Custom Properties \(\d+\)$/, 'Built In'])
  await expect(tabs.getByRole('tab', { name: 'Class and Subclass' })).toHaveAttribute('aria-selected', 'true')

  // The Default Class can't be removed, and the page says where it's chosen
  const page = await properties()
  const defaultClass = page.classes.find((one) => one.isDefault)
  expect(defaultClass, 'the stack has a Default Class').toBeTruthy()
  await classesTable().getByRole('button', { name: defaultClass!.name, exact: true }).click()
  await expect(main(admin).getByText(`${defaultClass!.name} is the Default Class, which a document gets when its folder sets none, so it can't be removed.`)).toBeVisible()
  await expect(main(admin).getByRole('link', { name: 'Change the Default Class on Firm Settings' })).toHaveAttribute('href', '/admin/settings/firm')
  await expect(classesTable().getByRole('button', { name: `Remove ${defaultClass!.name}`, exact: true })).toHaveCount(0)

  // Each tab in the address, so a reload keeps it
  await tabs.getByRole('tab', { name: /^Custom Properties/ }).click()
  await expect(admin).toHaveURL(/\/admin\/settings\/properties\?tab=custom$/)
  await expect(main(admin).getByRole('button', { name: 'Add Property' })).toBeVisible()
  await tabs.getByRole('tab', { name: 'Built In' }).click()
  await expect(admin).toHaveURL(/\/admin\/settings\/properties\?tab=built-in$/)
  const builtIn = main(admin).getByRole('table', { name: 'Built In' })
  await expect(builtIn.getByRole('cell', { name: 'Comments', exact: true })).toBeVisible()
  // Read only: nothing to press or type in
  const panel = main(admin).getByRole('tabpanel', { name: 'Built In' })
  await expect(panel.getByRole('button')).toHaveCount(0)
  await expect(panel.getByRole('textbox')).toHaveCount(0)
  await admin.reload()
  await expect(main(admin).getByRole('tab', { name: 'Built In' })).toHaveAttribute('aria-selected', 'true')
})

test('Add Class and Add Subclass make the run\'s own, and Move Up, Move Down and a drag put the Subclasses in order, each move said', async () => {
  await openClasses()
  await main(admin).getByRole('button', { name: 'Add Class', exact: true }).click()
  // Counted as made before Add is pressed, so afterAll removes it whatever happens after the server's write (404 is fine)
  made.docClass = true
  await nameIt(admin.getByRole('dialog', { name: 'Add Class' }), 'Name', names.docClass, 'Add', `Added ${names.docClass}.`)
  // The new Class is chosen, with no Subclasses yet, and nothing holds it, so it can be removed
  await expect(main(admin).getByRole('heading', { level: 2, name: `Subclasses of ${names.docClass}` })).toBeVisible()
  await expect(main(admin).getByText(`${names.docClass} has no Subclasses.`)).toBeVisible()
  await expect(classesTable().getByRole('button', { name: `Remove ${names.docClass}`, exact: true })).toBeVisible()

  for (const name of [names.letter, names.memo, names.note]) {
    await main(admin).getByRole('button', { name: 'Add Subclass', exact: true }).click()
    await nameIt(admin.getByRole('dialog', { name: `Add a Subclass to ${names.docClass}` }), 'Name', name, 'Add', `Added ${name}.`)
  }
  await expect.poll(subclassNames).toEqual([names.letter, names.memo, names.note])

  await test.step('Move Up by keyboard, twice: the focus stays on the button, and each move is said in a status', async () => {
    const up = subclassesTable().getByRole('button', { name: `Move ${names.note} Up`, exact: true })
    await up.focus()
    await admin.keyboard.press('Enter')
    await expect(said(admin, `${names.note} is now 2 of 3.`)).toBeVisible()
    await expect.poll(subclassNames).toEqual([names.letter, names.note, names.memo])
    await expect(up).toBeFocused()
    await admin.keyboard.press('Enter')
    await expect(said(admin, `${names.note} is now 1 of 3.`)).toBeVisible()
    await expect.poll(subclassNames).toEqual([names.note, names.letter, names.memo])
    // At the top its Move Up is greyed, so the focus goes to its Move Down
    await expect(up).toBeDisabled()
    await expect(subclassesTable().getByRole('button', { name: `Move ${names.note} Down`, exact: true })).toBeFocused()
  })

  await test.step('a row dragged onto the first goes first', async () => {
    await subclassRow(names.memo).getByRole('cell', { name: names.memo, exact: true }).dragTo(subclassRow(names.note).getByRole('cell', { name: names.note, exact: true }))
    await expect(said(admin, `${names.memo} is now 1 of 3.`)).toBeVisible()
    await expect.poll(subclassNames).toEqual([names.memo, names.note, names.letter])
  })

  // Kept: the server has the new order
  const stored = (await properties()).classes.find((one) => one.name === names.docClass)
  expect(stored?.subclasses.map((one) => one.name)).toEqual([names.memo, names.note, names.letter])
})

test('webuser files a document under the Class and a Subclass in the User app, with the form Upload opens with Option', async () => {
  await user.goto('/signin/')
  await signIn(user)
  await expect(user).toHaveURL(/\/app\/$/)
  await user.goto(`/app/folders/${folderId}`)
  await expect(main(user).getByRole('heading', { level: 1, name: names.folder })).toBeVisible()
  const [picker] = await Promise.all([user.waitForEvent('filechooser'), main(user).getByRole('button', { name: 'Upload' }).click({ modifiers: ['Alt'] })])
  await picker.setFiles({ name: names.file, mimeType: 'text/plain', buffer: Buffer.from(`Filed under a Class of its own, ${names.file}`) })
  const form = user.getByRole('dialog', { name: 'File Documents' })
  await expect(form).toBeVisible()
  // The lists the form offers are the page's: the run's Class, and then its Subclasses only
  await form.getByRole('combobox', { name: /^Class\b/ }).selectOption({ label: names.docClass })
  await form.getByRole('combobox', { name: /^Subclass\b/ }).selectOption({ label: names.memo })
  await form.getByRole('button', { name: /^File/ }).click()
  await expect(form).toBeHidden()
  const filed = user.getByRole('region', { name: 'Filing' }).getByText(/^Filed as # \d+$/)
  await expect(filed).toBeVisible()
  made.docNumber = Number((await filed.innerText()).replace(/\D/g, ''))
  expect(await valueOf(made.docNumber, 'docclass')).toBe(names.docClass)
  expect(await valueOf(made.docNumber, 'docsubclass')).toBe(names.memo)
})

test('a Subclass renamed carries the document and a search folder by Class and Subclass, which still finds it, and neither word can be removed', async () => {
  expect(made.docNumber, 'the document the last test filed').toBeGreaterThan(0)
  // The search folder in the run's folder, by the Class and the Subclass the document holds, which finds it at once
  const rule = { days: 30, onlyMine: false, kind: 'all', docClass: names.docClass, docSubclass: names.memo }
  const searchFolder = await adminApi<{ id: number }>('POST', `/admin/folders/${folderId}/search-folders`, { name: names.searchFolder, rule })
  expect(searchFolder.status, 'the search folder').toBe(201)
  made.searchFolder = searchFolder.body!.id
  const listed = () => main(user).getByRole('grid').getByRole('row', { name: escape(names.file) })
  await user.goto(`/app/folders/${made.searchFolder}`)
  await expect(main(user).getByRole('heading', { level: 1, name: names.searchFolder })).toBeVisible()
  await expect(listed()).toBeVisible()

  await openClasses()
  // Held by the document and the search folder: no Remove for either word, nor for the Class
  await expect(classesTable().getByRole('button', { name: `Remove ${names.docClass}`, exact: true })).toHaveCount(0)
  await expect(subclassesTable().getByRole('button', { name: `Remove ${names.memo}`, exact: true })).toHaveCount(0)
  await expect(subclassesTable().getByRole('button', { name: `Remove ${names.letter}`, exact: true })).toBeVisible()
  await expect(subclassRow(names.memo).getByRole('cell', { name: '1', exact: true })).toBeVisible()

  await subclassesTable().getByRole('button', { name: `Rename ${names.memo}`, exact: true }).click()
  const rename = admin.getByRole('dialog', { name: `Rename Subclass ${names.memo}` })
  await expect(rename.getByText('The document that holds it follows the new name, and is indexed again.')).toBeVisible()
  await expect(rename.getByRole('textbox', { name: 'New Name' })).toHaveValue(names.memo)
  await nameIt(rename, 'New Name', names.renamed, 'Rename', `Renamed ${names.memo} to ${names.renamed}.`)
  await expect.poll(subclassNames).toEqual([names.renamed, names.note, names.letter])
  await expect(subclassesTable().getByRole('button', { name: `Remove ${names.renamed}`, exact: true })).toHaveCount(0)

  await test.step("the document's details say the new word, as its stored value does", async () => {
    const details = await openDetails(user, folderId, names.file)
    await expect(details.getByText(names.renamed, { exact: true })).toBeVisible()
    expect(await valueOf(made.docNumber, 'docsubclass')).toBe(names.renamed)
  })

  await test.step("the search folder's rule followed the rename, and it still finds the document", async () => {
    const stored = await adminApi<{ rule: { docClass: string; docSubclass: string } }>('GET', `/admin/search-folders/${made.searchFolder}`)
    expect(stored.body?.rule).toMatchObject({ docClass: names.docClass, docSubclass: names.renamed })
    await user.goto(`/app/folders/${made.searchFolder}`)
    await expect(listed()).toBeVisible()
  })
})

test('a custom Date property added on Custom Properties is set on the document in the User app, and counted', async () => {
  expect(made.docNumber, 'the document filed before').toBeGreaterThan(0)
  await admin.goto('/admin/settings/properties?tab=custom')
  await expect(main(admin).getByRole('heading', { level: 1, name: 'Properties' })).toBeVisible()
  await main(admin).getByRole('button', { name: 'Add Property', exact: true }).click()
  const dialog = admin.getByRole('dialog', { name: 'Add Property' })
  await dialog.getByRole('textbox', { name: 'Name' }).fill(names.property)
  await dialog.getByRole('combobox', { name: 'Kind' }).selectOption({ label: 'Date' })
  await dialog.getByRole('button', { name: 'Add Property', exact: true }).click()
  await expect(dialog).toBeHidden()
  await expect(said(admin, `Added ${names.property}.`)).toBeVisible()
  const property = (await properties()).custom.find((one) => one.label === names.property)
  expect(property, 'the property, as stored').toMatchObject({ kind: 'DATE', documents: 0, held: false })
  made.property = property!.name
  const row = main(admin).getByRole('table', { name: 'Custom Properties' }).getByRole('row').filter({ has: admin.getByRole('cell', { name: names.property, exact: true }) })
  await expect(row.getByRole('cell', { name: 'Date', exact: true })).toBeVisible()

  await test.step("webuser sets it in Edit Properties: a day typed into the field's parts, saved", async () => {
    const details = await openDetails(user, folderId, names.file)
    await details.getByRole('button', { name: 'Edit Properties' }).click()
    const field = details.getByRole('group', { name: names.property })
    await expect(field).toBeVisible()
    // The parts go on to the next as each is filled: 14 March 2026, in the browser's month, day, year
    await field.getByRole('spinbutton', { name: new RegExp(`^month, ${escape(names.property).source}`) }).click()
    await user.keyboard.type('03142026')
    await details.getByRole('button', { name: 'Save', exact: true }).click()
    await expect(details.getByRole('button', { name: 'Save', exact: true })).toBeHidden()
    expect(String(await valueOf(made.docNumber, made.property))).toMatch(/^2026-03-14/)
    // The details show it, after the built-in ones, as the day in the browser's words
    const day = await user.evaluate(() => new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', year: 'numeric' }).format(new Date(2026, 2, 14)))
    await expect(details.getByRole('term').filter({ hasText: new RegExp(`^${escape(names.property).source}$`) })).toBeVisible()
    await expect(details.getByRole('definition').filter({ hasText: new RegExp(`^${escape(day).source}$`) })).toBeVisible()
  })

  await test.step("the page counts the document, and the property's Edit offers no Remove while it's held", async () => {
    await admin.reload()
    await expect(row.getByRole('cell', { name: '1', exact: true })).toBeVisible()
    await row.getByRole('button', { name: `Edit ${names.property}`, exact: true }).click()
    const edit = admin.getByRole('dialog', { name: `Edit ${names.property}` })
    await expect(edit.getByText("Kind: Date. The kind can't change once the property exists.")).toBeVisible()
    await expect(edit.getByRole('combobox', { name: 'Kind' })).toHaveCount(0)
    await expect(edit.getByRole('button', { name: 'Remove Property…' })).toHaveCount(0)
    await edit.getByRole('button', { name: 'Cancel' }).click()
    await expect(edit).toBeHidden()
  })
})

test('once nothing holds them, Remove is offered and takes the property, a Subclass and the Class with the rest', async () => {
  // The document's words taken off it, and it deleted and removed from the Trash; the search folder's rule emptied, and it
  // deleted too (the header says why the document isn't destroyed)
  await dropDocument()
  await dropSearchFolder()

  await test.step('Remove Property…, in its Edit', async () => {
    await admin.goto('/admin/settings/properties?tab=custom')
    await main(admin).getByRole('button', { name: `Edit ${names.property}`, exact: true }).click()
    await admin.getByRole('dialog', { name: `Edit ${names.property}` }).getByRole('button', { name: 'Remove Property…' }).click()
    const question = admin.getByRole('alertdialog', { name: `Remove ${names.property}?` })
    await question.getByRole('button', { name: 'Remove', exact: true }).click()
    await expect(question).toBeHidden()
    await expect(said(admin, `Removed ${names.property}.`)).toBeVisible()
    await expect(main(admin).getByRole('button', { name: `Edit ${names.property}`, exact: true })).toHaveCount(0)
    made.property = ''
  })

  await test.step('a Subclass, then the Class, whose Subclasses go with it', async () => {
    await openClasses()
    // Freed: the renamed Subclass, held until now, can be removed
    await expect(subclassesTable().getByRole('button', { name: `Remove ${names.renamed}`, exact: true })).toBeVisible()
    await subclassesTable().getByRole('button', { name: `Remove ${names.letter}`, exact: true }).click()
    const subclass = admin.getByRole('alertdialog', { name: `Remove Subclass ${names.letter}?` })
    await subclass.getByRole('button', { name: 'Remove', exact: true }).click()
    await expect(subclass).toBeHidden()
    await expect(said(admin, `Removed ${names.letter}.`)).toBeVisible()
    await expect.poll(subclassNames).toEqual([names.renamed, names.note])

    await classesTable().getByRole('button', { name: `Remove ${names.docClass}`, exact: true }).click()
    const docClass = admin.getByRole('alertdialog', { name: `Remove Class ${names.docClass}?` })
    await expect(docClass.getByText('Nothing holds it, so nothing else changes. Its Subclasses go with it.')).toBeVisible()
    await docClass.getByRole('button', { name: 'Remove', exact: true }).click()
    await expect(docClass).toBeHidden()
    await expect(said(admin, `Removed ${names.docClass}.`)).toBeVisible()
    await expect(classesTable().getByRole('button', { name: names.docClass, exact: true })).toHaveCount(0)
    made.docClass = false
  })
  expect((await properties()).classes.map((one) => one.name)).not.toContain(names.docClass)
})
