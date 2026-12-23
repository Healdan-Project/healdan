// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, apiContext, authorized, call, deviceToken, escape, fileDocument, matterFolders, sessionApi, signIn, specsFolder } from './helpers'

// A custom property limited to a Class (properties by Class spec, sections 5.4, 5.6, 6, 7 and 9), as the stack's admin and
// webuser. The admin adds a Text property on Settings > Properties > Custom Properties that applies to one of two Classes of
// the run's own. webuser files a document with the form Upload opens with Option, which shows the property only once that
// Class is chosen, and sees the value in the details. In Edit Properties another Class takes the field off the form, and
// once saved the details no longer show the value; the first Class brings the field back empty, and once saved the kept
// value shows again. The property is then a column (section 5.5): the run's folder takes the Class, the admin ticks the
// property for it on List Columns, and webuser sees two documents' values in the folder, sorts by them both ways, and finds
// the first's cell empty and last while that document has the other Class. With a List property beside it, both narrow the
// folder's list in the Filters panel (property filters spec, section 6), and a document of the other Class that holds the
// same values, hidden, is never listed. A search for a word of the run's own offers the List property only once its Class is
// ticked, narrows by it and keeps it across a reload (property search filters spec, section 6). Another search shows the
// Text property as a column with no Class ticked, sorts by it both ways and keeps both across a reload, with the cell blank
// and last for a document of the other Class whose value is hidden, and Recent Documents shows and sorts by it too (property
// columns in mixed lists spec, section 6). The admin then ticks the other Class in place of the first, which says what it
// hides; the details show the value no more, the property can't be removed, and Clear Hidden Values… removes the value,
// after which it can be.
//
// It must leave alone the stack's own Classes, the Default Class among them, and every property but its own: each applies
// only to the run's two Classes, so no other spec's form shows it. Its names are the run's own, one set per browser per
// run, and its folder is in the shared E2E folder in matter 1.1. At the end the properties, the documents and the Classes
// are removed, and afterAll does the same whatever the run got to, with the folder, whose own Class goes first, each step on
// its own, and throws the first failure. A test can't destroy a document, so its Class is taken off it before it's deleted,
// which frees the Class.
// A run that's killed rather than one that fails leaves its Classes, its properties and its folder on the stack.
test.describe.configure({ mode: 'serial' })

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }
const VALUE = 'INV-0042'
/** The second document's, which sorts before the first's, though its name sorts after */
const SECOND_VALUE = 'INV-0007'
/** The List property's choices */
const NORTHGATE = 'Northgate Paper'
const CALDER = 'Calder Freight'
const STANDARD = ['title', 'docNumber', 'version', 'author', 'edited']

/** This run's names, made in beforeAll */
let names = { invoices: '', manuals: '', property: '', supplier: '', folder: '', file: '', second: '', freight: '', manual: '', word: '', listed: '' }

let api: APIRequestContext | undefined
let token = ''
/** The run's folder, in the shared E2E folder */
let folderId = 0
/** What the run made, as far as it got: the Classes added, the properties' internal names, the document's doc # and the folder's Class */
const made = { classes: [] as string[], property: '', supplier: '', docNumber: 0, folderClass: false }
let adminContext: BrowserContext | undefined
let admin: Page
let signedIn = false
let userContext: BrowserContext | undefined
let user: Page

const main = (page: Page) => page.getByRole('main')
/** A pattern that is the whole of a text */
const whole = (text: string) => new RegExp(`^${escape(text).source}$`)
/** A toast: a status in the Notifications region */
const said = (page: Page, text: string) => page.getByRole('region', { name: 'Notifications' }).getByRole('status').filter({ hasText: whole(text) })

/** The admin API, asked from the admin's page, so the browser sends it with the web session as the app does */
const adminApi = <T>(method: 'GET' | 'POST' | 'PUT' | 'DELETE', path: string, body?: unknown) => sessionApi<T>(admin, method, `/v1${path}`, body)

interface CustomProperty {
  name: string
  label: string
  held: boolean
  classes: string[] | null
  heldByClass: Record<string, number>
  hiddenClearable: number
}

/** The run's property, or another by its label, as the admin API answers it, or undefined when there's none */
async function stored(label = names.property): Promise<CustomProperty | undefined> {
  const answer = await adminApi<{ custom: CustomProperty[] }>('GET', '/admin/properties')
  expect(answer.status, 'GET /admin/properties').toBe(200)
  return answer.body!.custom.find((one) => one.label === label)
}

/** The property's value on the document, as the API answers it to webuser: null while it's hidden */
async function answered(): Promise<unknown> {
  const page = await call<{ items: { name: string; value: unknown }[] }>(api!.get(`/api/v1/documents/${made.docNumber}/properties`, authorized(token)), `the properties of # ${made.docNumber}`)
  const field = page.items.find((one) => one.name === made.property)
  expect(field, `# ${made.docNumber}'s properties list ${names.property}`).toBeTruthy()
  return field!.value
}

/** The document's details in the User app, on a fresh load of its folder */
async function openDetails(): Promise<Locator> {
  await user.goto(`/app/folders/${folderId}`)
  const row = main(user).getByRole('grid').getByRole('row', { name: escape(names.file) })
  await expect(row).toBeVisible()
  await row.getByRole('rowheader').click()
  const details = user.getByRole('region', { name: 'Details' })
  await expect(details.getByRole('heading', { name: names.file })).toBeVisible()
  return details
}

const term = (details: Locator, text: string) => details.getByRole('term').filter({ hasText: whole(text) })
const definition = (details: Locator, text: string) => details.getByRole('definition').filter({ hasText: whole(text) })
const classField = (form: Locator) => form.getByRole('combobox', { name: /^Class\b/ })
const propertyField = (form: Locator) => form.getByRole('textbox', { name: names.property, exact: true })

/** Saves Edit Properties, and waits until the details are read-only again and show the Class it saved */
async function saveAs(details: Locator, docClass: string) {
  await details.getByRole('button', { name: 'Save', exact: true }).click()
  await expect(details.getByRole('button', { name: 'Save', exact: true })).toBeHidden()
  await expect(definition(details, docClass)).toBeVisible()
}

/** Custom Properties, freshly loaded, and the run's property's row */
async function openCustom(): Promise<Locator> {
  await admin.goto('/admin/settings/properties?tab=custom')
  await expect(main(admin).getByRole('heading', { level: 1, name: 'Properties' })).toBeVisible()
  return main(admin)
    .getByRole('table', { name: 'Custom Properties' })
    .getByRole('row')
    .filter({ has: admin.getByRole('cell', { name: names.property, exact: true }) })
}

const grid = (page: Page) => main(page).getByRole('grid')

/** The headings' column ids in webuser's list, left to right as drawn */
async function shownColumns(): Promise<string[]> {
  return grid(user)
    .locator('[role="columnheader"]')
    .evaluateAll((all) => all.map((one) => ({ key: one.getAttribute('data-column-key') ?? '', x: one.getBoundingClientRect().x })).sort((a, b) => a.x - b.x).map((one) => one.key))
}

/** The documents in webuser's list, top to bottom as drawn: each one's name, and the text of its cell under a column's heading */
async function cellsOf(column: string): Promise<string[][]> {
  return grid(user).evaluate((list, key) => {
    const heading = list.querySelector(`[role="columnheader"][data-column-key="${key}"]`)?.getBoundingClientRect()
    if (!heading) return [[`no heading ${key}`]]
    return [...list.querySelectorAll<HTMLElement>('[role="row"]:has([role="rowheader"])')]
      .sort((a, b) => a.getBoundingClientRect().y - b.getBoundingClientRect().y)
      .map((row) => {
        const cell = [...row.querySelectorAll<HTMLElement>('[role="gridcell"]')].find((one) => {
          const box = one.getBoundingClientRect()
          const middle = box.x + box.width / 2
          return middle > heading.left && middle < heading.right
        })
        return [row.querySelector<HTMLElement>('[role="rowheader"]')!.innerText.trim(), cell ? cell.innerText.trim() : 'no cell']
      })
  }, column)
}

/** Gives the run's folder a Class, or with null has it follow the folder above again */
async function setFolderClass(docClass: string | null) {
  const answer = await adminApi('PUT', `/admin/folders/${folderId}/properties`, { values: { docclass: docClass } })
  expect(answer.status, `the folder's Class: ${docClass ?? 'none'}`).toBe(200)
}

/** Sets a document's properties through the API, as webuser */
async function patchProperties(docNumber: number, values: Record<string, string | null>) {
  const answer = await api!.patch(`/api/v1/documents/${docNumber}/properties`, { ...authorized(token), data: { values } })
  expect(answer.status(), `setting ${Object.keys(values).join()} on # ${docNumber}`).toBe(200)
}

/** A document's value and Class taken off it, and it deleted and removed from the Trash */
async function dropDocument(docNumber: number) {
  // The properties on their own and first: an empty value sent with a Class it doesn't apply to is refused, and one sent
  // for a hidden value is ignored, which removeProperty clears
  const held = [made.property, made.supplier].filter((name) => name !== '')
  if (held.length > 0) await patchProperties(docNumber, Object.fromEntries(held.map((name) => [name, null])))
  await patchProperties(docNumber, { docclass: null })
  const deleted = await call<{ id: number }>(api!.delete(`/api/v1/documents/${docNumber}`, authorized(token)), `deleting # ${docNumber}`)
  await removeFromTrash(deleted.id)
}

/** Every document in the run's folder, dropped */
async function dropDocuments() {
  const listed = await api!.get(`/api/v1/folders/${folderId}/children?limit=200`, authorized(token))
  expect(listed.ok(), `listing ${names.folder}: HTTP ${listed.status()}`).toBe(true)
  const items = ((await listed.json()) as { items: { type: string; docNumber?: number }[] }).items
  for (const { type, docNumber } of items) if (type === 'document' && docNumber !== undefined) await dropDocument(docNumber)
}

async function removeFromTrash(id: number) {
  const removed = await api!.delete(`/api/v1/trash/${id}`, authorized(token))
  expect([204, 404], `removing Trash item ${id}: HTTP ${removed.status()}`).toContain(removed.status())
}

/** One of the run's properties, with whatever hidden values are left; one gone already is fine */
async function removeProperty(which: 'property' | 'supplier') {
  if (!made[which]) return
  const name = encodeURIComponent(made[which])
  for (const path of [`/admin/properties/custom/hidden?name=${name}`, `/admin/properties/custom?name=${name}`]) {
    const answer = await adminApi('DELETE', path)
    expect([200, 404], `DELETE ${path}: HTTP ${answer.status}`).toContain(answer.status)
  }
  made[which] = ''
}

async function removeClass(docClass: string) {
  const answer = await adminApi('DELETE', `/admin/properties/classes?class=${encodeURIComponent(docClass)}`)
  expect([200, 404], `removing ${docClass}: HTTP ${answer.status}`).toContain(answer.status)
}

test.beforeAll(async ({ browser, playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  // A time and a random part, so two runs, or the two browsers, never share a name
  const stamp = `${Date.now().toString(36)}${Math.floor(Math.random() * 36 ** 4).toString(36)}`
  const run = `${testInfo.project.name}-${stamp}`
  const tag = `${testInfo.project.name.slice(0, 1)}${stamp}`
  names = {
    invoices: `Spec Invoices ${tag}`,
    manuals: `Spec Manuals ${tag}`,
    property: `Spec Invoice No ${tag}`,
    supplier: `Spec Supplier ${tag}`,
    folder: `Property Classes ${run}`,
    file: `Invoice ${run}.txt`,
    second: `Second ${run}.txt`,
    freight: `Freight ${run}.txt`,
    manual: `Manual ${run}.txt`,
    // Letters and digits alone, so the index takes it as one word
    word: `pcs${stamp}`,
    // Another, for the search whose columns are looked at
    listed: `pcl${stamp}`,
  }
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, `property-classes-${run}`)
  const { documents } = await matterFolders(api, token)
  const e2e = await specsFolder(api, token, documents)
  folderId = (await call<{ id: number }>(api.post('/api/v1/folders', { ...authorized(token), data: { parentId: e2e, name: names.folder } }), `making ${names.folder}`)).id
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
  // Each property by its label, as an add that failed after the server's write leaves its name in `made` empty
  for (const which of ['property', 'supplier'] as const)
    if (signedIn && !made[which])
      await attempt(async () => {
        made[which] = (await stored(names[which]))?.name ?? ''
      })
  // Before the documents, which would inherit it once their own is taken off
  if (signedIn && made.folderClass) await attempt(() => setFolderClass(null))
  if (api && token && folderId) await attempt(dropDocuments)
  if (signedIn) {
    for (const which of ['property', 'supplier'] as const) await attempt(() => removeProperty(which))
    for (const docClass of made.classes) await attempt(() => removeClass(docClass))
  }
  if (api && token && folderId)
    await attempt(async () => {
      const deleted = await call<{ id: number }>(api!.delete(`/api/v1/folders/${folderId}`, authorized(token)), `deleting ${names.folder}`)
      await removeFromTrash(deleted.id)
    })
  await userContext?.close()
  await adminContext?.close()
  if (api) {
    if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
    await api.dispose()
  }
  if (failed !== undefined) throw failed
})

test('the admin adds a property that applies to one Class, which Applies To shows', async () => {
  await admin.goto('/admin/settings/properties?tab=custom')
  await expect(admin).toHaveURL(/\/signin\//)
  await signIn(admin, ADMIN)
  await expect(admin).toHaveURL(/\/admin\/settings\/properties\?tab=custom$/)
  signedIn = true
  for (const docClass of [names.invoices, names.manuals]) {
    // Counted as made before the call, so afterAll removes it whatever happens after the server's write (404 is fine)
    made.classes.push(docClass)
    const added = await adminApi('POST', '/admin/properties/classes', { name: docClass })
    expect(added.status, `adding ${docClass}`).toBe(200)
  }

  const row = await openCustom()
  await main(admin).getByRole('button', { name: 'Add Property', exact: true }).click()
  const dialog = admin.getByRole('dialog', { name: 'Add Property' })
  await dialog.getByRole('textbox', { name: 'Name' }).fill(names.property)
  const applies = dialog.getByRole('radiogroup', { name: 'Applies To' })
  await expect(applies.getByRole('radio', { name: 'Every Class' })).toBeChecked()
  // A radio and a checkbox are hidden under their labels, as a person would click the words
  await applies.getByText('Only These Classes', { exact: true }).click()
  await expect(applies.getByRole('radio', { name: 'Only These Classes' })).toBeChecked()
  // With none ticked it can't be added, and says why
  await expect(dialog.getByText('Tick at least one Class.')).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Add Property', exact: true })).toBeDisabled()
  const classes = dialog.getByRole('group', { name: 'Classes' })
  await classes.getByText(names.invoices, { exact: true }).click()
  await expect(classes.getByRole('checkbox', { name: names.invoices })).toBeChecked()
  await dialog.getByRole('button', { name: 'Add Property', exact: true }).click()
  await expect(dialog).toBeHidden()
  await expect(said(admin, `Added ${names.property}.`)).toBeVisible()
  await expect(row.getByRole('cell', { name: names.invoices, exact: true })).toBeVisible()

  const property = await stored()
  expect(property, 'the property, as stored').toMatchObject({ classes: [names.invoices], held: false, heldByClass: {}, hiddenClearable: 0 })
  made.property = property!.name
})

test('webuser files a document of the Class with a value, which the form asks for only once that Class is chosen', async () => {
  await user.goto('/signin/')
  await signIn(user)
  await expect(user).toHaveURL(/\/app\/$/)
  await user.goto(`/app/folders/${folderId}`)
  await expect(main(user).getByRole('heading', { level: 1, name: names.folder })).toBeVisible()
  const [picker] = await Promise.all([user.waitForEvent('filechooser'), main(user).getByRole('button', { name: 'Upload' }).click({ modifiers: ['Alt'] })])
  await picker.setFiles({ name: names.file, mimeType: 'text/plain', buffer: Buffer.from(`An invoice of the run's own, ${names.file}`) })
  const form = user.getByRole('dialog', { name: 'File Documents' })
  await expect(classField(form)).toBeVisible()
  await expect(propertyField(form)).toHaveCount(0)
  await classField(form).selectOption({ label: names.invoices })
  await propertyField(form).fill(VALUE)
  await form.getByRole('button', { name: /^File/ }).click()
  await expect(form).toBeHidden()
  const filed = user.getByRole('region', { name: 'Filing' }).getByText(/^Filed as # \d+$/)
  await expect(filed).toBeVisible()
  made.docNumber = Number((await filed.innerText()).replace(/\D/g, ''))

  const details = await openDetails()
  await expect(term(details, names.property)).toBeVisible()
  await expect(definition(details, VALUE)).toBeVisible()
  expect(await answered()).toBe(VALUE)
})

test('Edit Properties follows the Class: another Class hides the value, and the first shows it again', async () => {
  expect(made.docNumber, 'the document the last test filed').toBeGreaterThan(0)
  const details = await openDetails()

  await test.step('another Class takes the field off the form, and the value out of the details', async () => {
    await details.getByRole('button', { name: 'Edit Properties' }).click()
    await expect(propertyField(details)).toHaveValue(VALUE)
    await classField(details).selectOption({ label: names.manuals })
    await expect(propertyField(details)).toHaveCount(0)
    await saveAs(details, names.manuals)
    await expect(term(details, names.property)).toHaveCount(0)
    await expect(definition(details, VALUE)).toHaveCount(0)
    expect(await answered()).toBeNull()
  })

  await test.step('the first Class brings the field back empty, and the kept value once saved', async () => {
    await details.getByRole('button', { name: 'Edit Properties' }).click()
    await expect(classField(details)).toBeVisible()
    await expect(propertyField(details)).toHaveCount(0)
    await classField(details).selectOption({ label: names.invoices })
    await expect(propertyField(details)).toHaveValue('')
    await saveAs(details, names.invoices)
    await expect(term(details, names.property)).toBeVisible()
    await expect(definition(details, VALUE)).toBeVisible()
    expect(await answered()).toBe(VALUE)
  })
})

test("the property is a column of the Class's folders, sorted by, and empty and last for a document of another Class", async () => {
  expect(made.docNumber, 'the document filed before').toBeGreaterThan(0)
  const column = `p.${made.property}`
  const first = [names.file, VALUE]
  const second = [names.second, SECOND_VALUE]
  let secondNumber = 0

  await test.step('the folder takes the Class, and a second document in it has a value', async () => {
    // Counted as made before the call, so afterAll takes it off whatever happens after the server's write
    made.folderClass = true
    await setFolderClass(names.invoices)
    secondNumber = await fileDocument(api!, token, folderId, names.second, 'text/plain', Buffer.from(`The run's second invoice, ${names.second}`), {
      docclass: names.invoices,
      [made.property]: SECOND_VALUE,
    })
  })

  await test.step("the admin ticks it on List Columns, among the Class's own properties", async () => {
    await admin.goto('/admin/settings/properties?tab=columns')
    const panel = main(admin).getByRole('tabpanel', { name: 'List Columns' })
    // Another Class isn't offered it
    await panel.getByRole('button', { name: names.manuals, exact: true }).click()
    await expect(panel.getByRole('heading', { level: 2, name: names.manuals })).toBeVisible()
    await expect(panel.getByRole('checkbox', { name: names.property, exact: true })).toHaveCount(0)
    await panel.getByRole('button', { name: names.invoices, exact: true }).click()
    await expect(panel.getByRole('heading', { level: 2, name: names.invoices, exact: true })).toBeVisible()
    // webuser opens the folder only once the server has answered the change
    const saved = admin.waitForResponse((response) => new URL(response.url()).pathname === '/api/v1/admin/properties/classes/columns' && response.request().method() === 'PUT')
    await panel.getByRole('group', { name: `Properties of ${names.invoices}`, exact: true }).getByText(names.property, { exact: true }).click()
    expect((await saved).status(), "saving the Class's layout").toBe(200)
    await expect(panel.getByRole('group', { name: 'Shown' }).getByRole('checkbox', { name: names.property, exact: true })).toBeChecked()
    await expect(panel.getByText(`Title | Doc # | Version | Author | Edit Date | ${names.property}`)).toBeVisible()
  })

  const heading = grid(user).getByRole('columnheader', { name: names.property, exact: true })
  const sortedBy = (order: 'asc' | 'desc') => (url: URL) => url.searchParams.get('sort') === column && url.searchParams.get('order') === order

  await test.step("webuser sees it in the folder, with each document's value", async () => {
    await user.goto(`/app/folders/${folderId}`)
    await expect(heading).toBeVisible()
    await expect.poll(shownColumns).toEqual([...STANDARD, column])
    // The folder's own order, by title
    await expect.poll(() => cellsOf(column)).toEqual([first, second])
  })

  await test.step('a click on its heading sorts by it, and another the other way', async () => {
    await heading.getByText(names.property, { exact: true }).click()
    await expect(heading).toHaveAttribute('aria-sort', 'ascending')
    await expect(user).toHaveURL(sortedBy('asc'))
    await expect.poll(() => cellsOf(column)).toEqual([second, first])
    await heading.getByText(names.property, { exact: true }).click()
    await expect(heading).toHaveAttribute('aria-sort', 'descending')
    await expect(user).toHaveURL(sortedBy('desc'))
    await expect.poll(() => cellsOf(column)).toEqual([first, second])
  })

  /** Gives the first document a Class in Edit Properties */
  const setClass = async (docClass: string) => {
    const details = await openDetails()
    await details.getByRole('button', { name: 'Edit Properties' }).click()
    await classField(details).selectOption({ label: docClass })
    await saveAs(details, docClass)
  }
  /** The folder opened by an address that sorts by the property */
  const openSorted = (order: 'asc' | 'desc') => user.goto(`/app/folders/${folderId}?sort=${column}&order=${order}`)

  await test.step("another Class empties the first document's cell, which goes last either way", async () => {
    await setClass(names.manuals)
    for (const order of ['asc', 'desc'] as const) {
      await openSorted(order)
      await expect(heading).toHaveAttribute('aria-sort', order === 'asc' ? 'ascending' : 'descending')
      await expect.poll(() => cellsOf(column), `sorted ${order}`).toEqual([second, [names.file, '']])
    }
  })

  await test.step('the first Class brings the value back to its cell and its place', async () => {
    await setClass(names.invoices)
    await openSorted('desc')
    await expect.poll(() => cellsOf(column)).toEqual([first, second])
  })

  await test.step('the layout cleared, the second document gone and the folder with no Class of its own', async () => {
    const cleared = await adminApi('DELETE', `/admin/properties/classes/columns?class=${encodeURIComponent(names.invoices)}`)
    expect(cleared.status, "clearing the Class's layout").toBe(200)
    // Its value while its Class still has the property: a hidden one isn't cleared by an empty value
    await patchProperties(secondNumber, { [made.property]: null })
    await setFolderClass(null)
    made.folderClass = false
    await dropDocument(secondNumber)
    // The first document's Class, once the same as its folder's, follows the folder: it takes one of its own again
    await patchProperties(made.docNumber, { docclass: names.invoices })
    expect(await answered()).toBe(VALUE)
    expect(await stored()).toMatchObject({ classes: [names.invoices], heldByClass: { [names.invoices]: 1 }, hiddenClearable: 0 })
  })
})

test("a Class's folder filters by a List property and by a text, keeps the filter across a reload, and leaves out a document of another Class", async () => {
  expect(made.docNumber, 'the document filed before').toBeGreaterThan(0)
  const others = { second: 0, freight: 0, manual: 0 }
  const everything = [names.file, names.second, names.freight, names.manual]

  await test.step('a List property of the Class, and four documents in its folder, one of them of another Class by now', async () => {
    const added = await adminApi('POST', '/admin/properties/custom', { label: names.supplier, kind: 'LIST', choices: [NORTHGATE, CALDER], classes: [names.invoices] })
    expect(added.status, `adding ${names.supplier}`).toBe(200)
    made.supplier = (await stored(names.supplier))!.name
    // Counted as made before the call, so afterAll takes it off whatever happens after the server's write
    made.folderClass = true
    await setFolderClass(names.invoices)
    await patchProperties(made.docNumber, { [made.supplier]: NORTHGATE })
    const file = (name: string, supplier: string, value: string) =>
      fileDocument(api!, token, folderId, name, 'text/plain', Buffer.from(`Another document of the run's own, ${name}`), {
        docclass: names.invoices,
        [made.supplier]: supplier,
        [made.property]: value,
      })
    others.second = await file(names.second, NORTHGATE, SECOND_VALUE)
    others.freight = await file(names.freight, CALDER, 'INV-0100')
    // The same values as the first document's, which its new Class hides
    others.manual = await file(names.manual, NORTHGATE, VALUE)
    await patchProperties(others.manual, { docclass: names.manuals })
  })

  const supplier = `p.${made.supplier}`
  const text = `p.${made.property}`
  const funnel = user.getByRole('button', { name: /^Filters/ })
  const filters = user.getByRole('region', { name: 'Filters' })
  const chips = main(user).getByRole('group', { name: 'Filters in Use' })
  const row = (label: string) => filters.getByRole('button', { name: label, exact: true })
  const ticks = filters.getByRole('group', { name: names.supplier, exact: true })
  const addressed = (held: Record<string, string | null>) => (url: URL) => Object.entries(held).every(([key, value]) => url.searchParams.get(key) === value)
  /** The list holds these documents and no others, in whatever order */
  const lists = async (expected: string[]) => {
    await expect
      .poll(async () => (await grid(user).getByRole('rowheader').allInnerTexts()).map((name) => name.trim()).sort())
      .toEqual([...expected].sort())
  }

  await test.step('the panel offers both under Properties, and counts a hidden value as none', async () => {
    await user.goto(`/app/folders/${folderId}`)
    await lists(everything)
    await funnel.click()
    await expect(filters.getByRole('heading', { name: 'Properties', exact: true })).toBeVisible()
    await expect(row(names.property)).toHaveAttribute('aria-expanded', 'false')
    await row(names.supplier).click()
    await expect(ticks.getByRole('checkbox', { name: `${NORTHGATE}, 2`, exact: true })).toHaveCount(1)
    await expect(ticks.getByRole('checkbox', { name: `${CALDER}, 1`, exact: true })).toHaveCount(1)
    await expect(ticks.getByRole('checkbox', { name: 'None, 1', exact: true })).toHaveCount(1)
  })

  await test.step('a ticked option narrows the list to its documents, with a chip', async () => {
    // The checkbox itself is hidden under its label, as a person would click the words
    await ticks.getByText(NORTHGATE, { exact: true }).click()
    await expect(ticks.getByRole('checkbox', { name: `${NORTHGATE}, 2`, exact: true })).toBeChecked()
    await expect(user).toHaveURL(addressed({ [supplier]: NORTHGATE }))
    await expect(chips).toContainText(`${names.supplier}: ${NORTHGATE}`)
    await lists([names.file, names.second])
    await expect(main(user).getByText('2 of 4 documents', { exact: true })).toBeVisible()
  })

  await test.step('a reload keeps it, and its row starts open with the tick', async () => {
    await user.reload()
    await expect(chips).toContainText(`${names.supplier}: ${NORTHGATE}`)
    await lists([names.file, names.second])
    await expect(user).toHaveURL(addressed({ [supplier]: NORTHGATE }))
    await funnel.click()
    await expect(row(names.supplier)).toHaveAttribute('aria-expanded', 'true')
    await expect(ticks.getByRole('checkbox', { name: `${NORTHGATE}, 2`, exact: true })).toBeChecked()
  })

  await test.step('part of a value typed in the Text row, in any case, narrows it further', async () => {
    await row(names.property).click()
    await propertyField(filters).fill('inv-0042')
    await expect(user).toHaveURL(addressed({ [supplier]: NORTHGATE, [text]: 'inv-0042' }))
    await expect(chips).toContainText(`${names.property}: inv-0042`)
    await lists([names.file])
  })

  await test.step("the text alone doesn't find the other Class's document, whose value is the same but hidden", async () => {
    await chips.getByRole('button', { name: `Remove ${names.supplier} Filter`, exact: true }).click()
    await expect(user).toHaveURL(addressed({ [supplier]: null, [text]: 'inv-0042' }))
    await expect(main(user).getByText('1 of 4 documents', { exact: true })).toBeVisible()
    await lists([names.file])
  })

  await test.step('Clear All brings every document back', async () => {
    await chips.getByRole('button', { name: 'Clear All', exact: true }).click()
    await expect(chips).toHaveCount(0)
    await expect(user).toHaveURL(addressed({ [supplier]: null, [text]: null }))
    await lists(everything)
  })

  await test.step("the List property, the other documents and the folder's Class gone again", async () => {
    // Its values while its Class has the properties: a hidden one isn't cleared by an empty value
    await patchProperties(others.manual, { docclass: names.invoices })
    for (const docNumber of Object.values(others)) await patchProperties(docNumber, { [made.property]: null, [made.supplier]: null })
    await patchProperties(made.docNumber, { [made.supplier]: null })
    await setFolderClass(null)
    made.folderClass = false
    for (const docNumber of Object.values(others)) await dropDocument(docNumber)
    // As in the test before: it takes its Class again, now that its folder has none
    await patchProperties(made.docNumber, { docclass: names.invoices })
    await removeProperty('supplier')
    expect(await stored(names.supplier)).toBeUndefined()
    expect(await answered()).toBe(VALUE)
    expect(await stored()).toMatchObject({ classes: [names.invoices], heldByClass: { [names.invoices]: 1 }, hiddenClearable: 0 })
  })
})

test("a search offers a ticked Class's properties, filters by one and keeps the filter across a reload", async () => {
  // The index can take over a minute to have the documents
  test.setTimeout(150_000)
  expect(made.docNumber, 'the document filed before').toBeGreaterThan(0)
  // Its word is in their names alone, with spaces round it
  const paper = `Paper ${names.word} Invoice.txt`
  const freight = `Freight ${names.word} Invoice.txt`
  const guide = `Press ${names.word} Guide.txt`
  const filed: number[] = []

  await test.step('a List property of the first Class, two documents of that Class and one of the other, all indexed', async () => {
    const added = await adminApi('POST', '/admin/properties/custom', { label: names.supplier, kind: 'LIST', choices: [NORTHGATE, CALDER], classes: [names.invoices] })
    expect(added.status, `adding ${names.supplier}`).toBe(200)
    made.supplier = (await stored(names.supplier))!.name
    const file = async (name: string, properties: Record<string, string>) =>
      filed.push(await fileDocument(api!, token, folderId, name, 'text/plain', Buffer.from('A document to search for'), properties))
    await file(paper, { docclass: names.invoices, [made.supplier]: NORTHGATE })
    await file(freight, { docclass: names.invoices, [made.supplier]: CALDER })
    await file(guide, { docclass: names.manuals })
    await expect
      .poll(
        async () => {
          const hits = await call<{ items: { docNumber?: number }[] }>(api!.get(`/api/v1/search?scope=documents&q=${names.word}`, authorized(token)), `searching for ${names.word}`)
          return hits.items.map((hit) => hit.docNumber).sort()
        },
        { message: 'the search finds all three', timeout: 80_000, intervals: [1_000, 2_000, 3_000] },
      )
      .toEqual([...filed].sort())
  })

  const supplier = `p.${made.supplier}`
  const funnel = user.getByRole('button', { name: /^Filters/ })
  const filters = user.getByRole('region', { name: 'Filters' })
  const chips = main(user).getByRole('group', { name: 'Filters in Use' })
  const row = filters.getByRole('button', { name: names.supplier, exact: true })
  const ticks = filters.getByRole('group', { name: names.supplier, exact: true })
  const classes = filters.getByRole('group', { name: 'Class', exact: true })
  const line = filters.getByText('Tick a Class to filter by its properties.', { exact: true })
  const addressed = (docClass: string | null, value: string | null) => (url: URL) => url.searchParams.get('class') === docClass && url.searchParams.get(supplier) === value
  /** The results are these documents and no others, in whatever order */
  const finds = async (expected: string[]) => {
    await expect
      .poll(async () => (await grid(user).getByRole('rowheader').allInnerTexts()).map((name) => name.trim()).sort())
      .toEqual([...expected].sort())
  }

  await test.step("with no Class ticked the panel leaves the Class's property out, and says to tick one", async () => {
    await user.goto(`/app/search?scope=documents&q=${names.word}`)
    await finds([paper, freight, guide])
    await funnel.click()
    await expect(line).toBeVisible()
    await expect(row).toHaveCount(0)
  })

  await test.step('the Class ticked keeps its documents and offers its property', async () => {
    await expect(classes.getByRole('checkbox', { name: `${names.manuals}, 1`, exact: true })).toHaveCount(1)
    // The checkbox itself is hidden under its label, as a person would click the words
    await classes.getByText(names.invoices, { exact: true }).click()
    await expect(classes.getByRole('checkbox', { name: `${names.invoices}, 2`, exact: true })).toBeChecked()
    await expect(user).toHaveURL(addressed(names.invoices, null))
    await finds([paper, freight])
    await expect(row).toHaveAttribute('aria-expanded', 'false')
    await expect(line).toHaveCount(0)
  })

  await test.step('a ticked option of the property narrows the results, with a chip', async () => {
    await row.click()
    await expect(ticks.getByRole('checkbox', { name: `${CALDER}, 1`, exact: true })).toHaveCount(1)
    await ticks.getByText(NORTHGATE, { exact: true }).click()
    await expect(ticks.getByRole('checkbox', { name: `${NORTHGATE}, 1`, exact: true })).toBeChecked()
    await expect(user).toHaveURL(addressed(names.invoices, NORTHGATE))
    await expect(chips).toContainText(`${names.supplier}: ${NORTHGATE}`)
    await finds([paper])
    await expect(main(user).getByText('1 document', { exact: true })).toBeVisible()
  })

  await test.step('a reload keeps both, and the row starts open with the tick', async () => {
    await user.reload()
    await expect(chips).toContainText(`${names.supplier}: ${NORTHGATE}`)
    await finds([paper])
    await expect(user).toHaveURL(addressed(names.invoices, NORTHGATE))
    await funnel.click()
    await expect(row).toHaveAttribute('aria-expanded', 'true')
    await expect(ticks.getByRole('checkbox', { name: `${NORTHGATE}, 1`, exact: true })).toBeChecked()
  })

  await test.step("the Class taken off leaves its property's filter out, and brings every document back", async () => {
    await chips.getByRole('button', { name: 'Remove Class Filter', exact: true }).click()
    await expect(chips).toHaveCount(0)
    await finds([paper, freight, guide])
    await expect(line).toBeVisible()
    await expect(row).toHaveCount(0)
  })

  await test.step('the documents and the List property gone again', async () => {
    for (const docNumber of filed) await dropDocument(docNumber)
    await removeProperty('supplier')
    expect(await stored(names.supplier)).toBeUndefined()
    expect(await stored()).toMatchObject({ classes: [names.invoices], heldByClass: { [names.invoices]: 1 }, hiddenClearable: 0 })
  })
})

test("a search shows a Class's property as a column, sorts by it, leaves another Class's row blank, and Recent shows the column too", async () => {
  // The index can take over a minute to have the documents
  test.setTimeout(150_000)
  expect(made.docNumber, 'the document filed before').toBeGreaterThan(0)
  const column = `p.${made.property}`
  // A word that is in these documents' names alone
  const word = names.listed
  // Filed in this order, so Recent's own order has Anvil before Zinc, and so has Title's: only the values put Zinc first
  const zinc = [`Zinc ${word} Invoice.txt`, 'INV-0100']
  const anvil = [`Anvil ${word} Invoice.txt`, 'INV-0200']
  const guide = [`Press ${word} Guide.txt`, '']
  const filed = { zinc: 0, anvil: 0, guide: 0 }

  await test.step('two documents of the first Class and one of the other, whose value is hidden, all indexed', async () => {
    const file = (name: string, value: string) =>
      fileDocument(api!, token, folderId, name, 'text/plain', Buffer.from('A document to list'), { docclass: names.invoices, [made.property]: value })
    filed.zinc = await file(zinc[0]!, zinc[1]!)
    filed.anvil = await file(anvil[0]!, anvil[1]!)
    // Between the others' values, so it would show and sort if it weren't hidden
    filed.guide = await file(guide[0]!, 'INV-0150')
    await patchProperties(filed.guide, { docclass: names.manuals })
    await expect
      .poll(
        async () => {
          const hits = await call<{ items: { docNumber?: number }[] }>(api!.get(`/api/v1/search?scope=documents&q=${word}`, authorized(token)), `searching for ${word}`)
          return hits.items.map((hit) => hit.docNumber).sort()
        },
        { message: 'the search finds all three', timeout: 80_000, intervals: [1_000, 2_000, 3_000] },
      )
      .toEqual(Object.values(filed).sort())
  })

  const heading = grid(user).getByRole('columnheader', { name: names.property, exact: true })
  /**
   * Clicks the heading at the start of its name, not at the name's middle: this column is the list's last, whose 24-pixel
   * edge, which resizes it, lies inside it before the Columns button, over the end of the name. The heading before has its
   * edge over this one's first 12 pixels, so 14 is clear of both, even at a column's least width, 75.
   */
  const clickHeading = () => heading.click({ position: { x: 14, y: 17 } })
  const row = (name: string) => grid(user).getByRole('row', { name: escape(name) })
  const sortedBy = (order: 'asc' | 'desc') => (url: URL) => url.searchParams.get('sort') === column && url.searchParams.get('order') === order
  const panel = user.getByRole('dialog', { name: 'Columns' })
  const openPanel = async (list: string) => {
    await main(user).getByRole('button', { name: 'Columns', exact: true }).click()
    await expect(panel.getByText(`For ${list}`, { exact: true })).toBeVisible()
  }
  const closePanel = async () => {
    await user.keyboard.press('Escape')
    await expect(panel).toBeHidden()
  }
  /** Ticks the property in the list's Columns panel, where it stands under Properties with its Class beside it */
  const addColumn = async (list: string) => {
    await expect(heading).toHaveCount(0)
    await openPanel(list)
    const offered = panel.getByRole('group', { name: 'More Columns' }).getByRole('group', { name: 'Properties', exact: true }).locator(`[data-column="${column}"]`)
    await expect(offered).toContainText(names.invoices)
    // A click anywhere on the row shows its column
    await offered.click()
    await expect(panel.getByRole('group', { name: 'Shown' }).getByRole('checkbox', { name: names.property, exact: true })).toBeChecked()
    await closePanel()
    await expect(heading).toBeVisible()
  }
  /** The list's usual columns back, as its layout is kept in the browser for whatever opens the list next */
  const resetColumns = async (list: string) => {
    await openPanel(list)
    await panel.getByRole('button', { name: 'Reset to Default', exact: true }).click()
    await closePanel()
    await expect(heading).toHaveCount(0)
  }

  await test.step('the column added to the search, with no Class ticked, shows each value and a blank for the other Class', async () => {
    await user.goto(`/app/search?scope=documents&q=${word}`)
    await expect(row(anvil[0]!)).toBeVisible()
    await addColumn('Documents Search')
    // By relevance, which puts them in no order to count on
    await expect.poll(async () => (await cellsOf(column)).sort()).toEqual([anvil, zinc, guide].sort())
  })

  await test.step('a click on its heading sorts by it, and another the other way, the blank last in both', async () => {
    await clickHeading()
    await expect(heading).toHaveAttribute('aria-sort', 'ascending')
    await expect(user).toHaveURL(sortedBy('asc'))
    await expect.poll(() => cellsOf(column)).toEqual([zinc, anvil, guide])
    await clickHeading()
    await expect(heading).toHaveAttribute('aria-sort', 'descending')
    await expect(user).toHaveURL(sortedBy('desc'))
    await expect.poll(() => cellsOf(column)).toEqual([anvil, zinc, guide])
  })

  await test.step('a reload keeps the column and the sort', async () => {
    await user.reload()
    await expect(heading).toHaveAttribute('aria-sort', 'descending')
    await expect(user).toHaveURL(sortedBy('desc'))
    await expect.poll(() => cellsOf(column)).toEqual([anvil, zinc, guide])
    await resetColumns('Documents Search')
  })

  await test.step('Recent Documents, whose layout is its own, takes the column and sorts by it too', async () => {
    // It lists what webuser filed lately, whatever the spec: only these three rows are looked at
    const ours = async (titles: string[]) => (await cellsOf(column)).filter(([title]) => titles.includes(title!))
    await user.goto('/app/recent/documents')
    await expect(row(anvil[0]!)).toBeVisible()
    await addColumn('Recent Documents')
    await expect.poll(async () => (await ours([zinc[0]!, anvil[0]!, guide[0]!])).sort()).toEqual([anvil, zinc, guide].sort())
    await clickHeading()
    await expect(heading).toHaveAttribute('aria-sort', 'ascending')
    await expect(user).toHaveURL(sortedBy('asc'))
    // The guide's row is now below every value's, perhaps out of sight, where a long list draws no rows
    await expect.poll(() => ours([zinc[0]!, anvil[0]!])).toEqual([zinc, anvil])
    await resetColumns('Recent Documents')
  })

  await test.step('the documents gone again', async () => {
    // Its value while its Class has the property: a hidden one isn't cleared by an empty value
    await patchProperties(filed.guide, { docclass: names.invoices })
    for (const docNumber of Object.values(filed)) await dropDocument(docNumber)
    expect(await stored()).toMatchObject({ classes: [names.invoices], heldByClass: { [names.invoices]: 1 }, hiddenClearable: 0 })
  })
})

test('the Class unticked hides the value, Clear Hidden Values… removes it, and the property can then be removed', async () => {
  expect(made.docNumber, 'the document filed before').toBeGreaterThan(0)
  const row = await openCustom()
  const editButton = row.getByRole('button', { name: `Edit ${names.property}`, exact: true })
  const edit = admin.getByRole('dialog', { name: `Edit ${names.property}` })
  const hidden = edit.getByText("1 document or folder holds a value that's hidden, as this property doesn't apply to it.", { exact: true })

  await test.step('the other Class ticked and the first unticked, which says what it hides', async () => {
    await editButton.click()
    const classes = edit.getByRole('group', { name: 'Classes' })
    await expect(classes.getByRole('checkbox', { name: names.invoices })).toBeChecked()
    await expect(hidden).toHaveCount(0)
    await classes.getByText(names.manuals, { exact: true }).click()
    await expect(classes.getByRole('checkbox', { name: names.manuals })).toBeChecked()
    await classes.getByText(names.invoices, { exact: true }).click()
    await expect(classes.getByRole('checkbox', { name: names.invoices })).not.toBeChecked()
    await expect(edit.getByText('1 document or folder of the Classes you unticked has a value. The value stays, hidden.')).toBeVisible()
    await edit.getByRole('button', { name: 'Save', exact: true }).click()
    await expect(edit).toBeHidden()
    await expect(said(admin, `Saved ${names.property}.`)).toBeVisible()
    await expect(row.getByRole('cell', { name: names.manuals, exact: true })).toBeVisible()
    expect(await stored()).toMatchObject({ classes: [names.manuals], held: true, heldByClass: { [names.invoices]: 1 }, hiddenClearable: 1 })
  })

  await test.step("the document's details show it no more", async () => {
    const details = await openDetails()
    await expect(definition(details, names.invoices)).toBeVisible()
    await expect(term(details, names.property)).toHaveCount(0)
    expect(await answered()).toBeNull()
  })

  await test.step('Clear Hidden Values… asks first, and frees the property', async () => {
    await editButton.click()
    await expect(hidden).toBeVisible()
    await expect(edit.getByRole('button', { name: 'Remove Property…' })).toHaveCount(0)
    await edit.getByRole('button', { name: 'Clear Hidden Values…', exact: true }).click()
    const question = admin.getByRole('alertdialog', { name: 'Clear Hidden Values' })
    await expect(question.getByText(`This removes ${names.property} from 1 document or folder it doesn't apply to.`)).toBeVisible()
    await question.getByRole('button', { name: 'Clear Values', exact: true }).click()
    await expect(question).toBeHidden()
    await expect(hidden).toHaveCount(0)
    expect(await stored()).toMatchObject({ held: false, heldByClass: {}, hiddenClearable: 0 })
  })

  await test.step('Remove Property… then removes it', async () => {
    await edit.getByRole('button', { name: 'Remove Property…' }).click()
    const question = admin.getByRole('alertdialog', { name: `Remove ${names.property}?` })
    await question.getByRole('button', { name: 'Remove', exact: true }).click()
    await expect(question).toBeHidden()
    await expect(said(admin, `Removed ${names.property}.`)).toBeVisible()
    expect(await stored()).toBeUndefined()
    made.property = ''
  })

  await test.step('the document deleted, nothing holds the Classes, which are removed', async () => {
    await dropDocuments()
    for (const docClass of [...made.classes]) {
      const removed = await adminApi('DELETE', `/admin/properties/classes?class=${encodeURIComponent(docClass)}`)
      expect(removed.status, `removing ${docClass}`).toBe(200)
      made.classes = made.classes.filter((one) => one !== docClass)
    }
  })
})
