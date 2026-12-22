// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, apiContext, authorized, call, deviceToken, escape, matterFolders, sessionApi, signIn, specsFolder } from './helpers'

// A custom property limited to a Class (properties by Class spec, sections 5.4, 5.6, 6, 7 and 9), as the stack's admin and
// webuser. The admin adds a Text property on Settings > Properties > Custom Properties that applies to one of two Classes of
// the run's own. webuser files a document with the form Upload opens with Option, which shows the property only once that
// Class is chosen, and sees the value in the details. In Edit Properties another Class takes the field off the form, and
// once saved the details no longer show the value; the first Class brings the field back empty, and once saved the kept
// value shows again. The admin then ticks the other Class in place of the first, which says what it hides; the details show
// the value no more, the property can't be removed, and Clear Hidden Values… removes the value, after which it can be.
//
// It must leave alone the stack's own Classes, the Default Class among them, and every property but its own: the property
// applies only to the run's two Classes, so no other spec's form shows it. Its names are the run's own, one set per browser
// per run, and its folder is in the shared E2E folder in matter 1.1. At the end the property, the document and the Classes
// are removed, and afterAll does the same whatever the run got to, with the folder, each step on its own, and throws the
// first failure. A test can't destroy a document, so its Class is taken off it before it's deleted, which frees the Class.
// A run that's killed rather than one that fails leaves its Classes, its property and its folder on the stack.
test.describe.configure({ mode: 'serial' })

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }
const VALUE = 'INV-0042'

/** This run's names, made in beforeAll */
let names = { invoices: '', manuals: '', property: '', folder: '', file: '' }

let api: APIRequestContext | undefined
let token = ''
/** The run's folder, in the shared E2E folder */
let folderId = 0
/** What the run made, as far as it got: the Classes added, the property's internal name and the document's doc # */
const made = { classes: [] as string[], property: '', docNumber: 0 }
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
const adminApi = <T>(method: 'GET' | 'POST' | 'DELETE', path: string, body?: unknown) => sessionApi<T>(admin, method, `/v1${path}`, body)

interface CustomProperty {
  name: string
  label: string
  held: boolean
  classes: string[] | null
  heldByClass: Record<string, number>
  hiddenClearable: number
}

/** The run's property as the admin API answers it, or undefined when there's none */
async function stored(): Promise<CustomProperty | undefined> {
  const answer = await adminApi<{ custom: CustomProperty[] }>('GET', '/admin/properties')
  expect(answer.status, 'GET /admin/properties').toBe(200)
  return answer.body!.custom.find((one) => one.label === names.property)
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

/** Every document in the run's folder, its value and Class taken off it, deleted and removed from the Trash */
async function dropDocuments() {
  const listed = await api!.get(`/api/v1/folders/${folderId}/children?limit=200`, authorized(token))
  expect(listed.ok(), `listing ${names.folder}: HTTP ${listed.status()}`).toBe(true)
  const items = ((await listed.json()) as { items: { type: string; docNumber?: number }[] }).items
  for (const { type, docNumber } of items) {
    if (type !== 'document' || docNumber === undefined) continue
    // The property on its own and first: an empty value sent with a Class it doesn't apply to is refused, and one sent
    // for a hidden value is ignored, which removeProperty clears
    for (const values of [...(made.property ? [{ [made.property]: null }] : []), { docclass: null }]) {
      const cleared = await api!.patch(`/api/v1/documents/${docNumber}/properties`, { ...authorized(token), data: { values } })
      expect(cleared.status(), `clearing ${Object.keys(values).join()} on # ${docNumber}`).toBe(200)
    }
    const deleted = await call<{ id: number }>(api!.delete(`/api/v1/documents/${docNumber}`, authorized(token)), `deleting # ${docNumber}`)
    await removeFromTrash(deleted.id)
  }
}

async function removeFromTrash(id: number) {
  const removed = await api!.delete(`/api/v1/trash/${id}`, authorized(token))
  expect([204, 404], `removing Trash item ${id}: HTTP ${removed.status()}`).toContain(removed.status())
}

/** The property, with whatever hidden values are left; one gone already is fine */
async function removeProperty() {
  if (!made.property) return
  const name = encodeURIComponent(made.property)
  for (const path of [`/admin/properties/custom/hidden?name=${name}`, `/admin/properties/custom?name=${name}`]) {
    const answer = await adminApi('DELETE', path)
    expect([200, 404], `DELETE ${path}: HTTP ${answer.status}`).toContain(answer.status)
  }
  made.property = ''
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
    folder: `Property Classes ${run}`,
    file: `Invoice ${run}.txt`,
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
  // The property by its label, as an add that failed after the server's write leaves made.property empty
  if (signedIn && !made.property)
    await attempt(async () => {
      made.property = (await stored())?.name ?? ''
    })
  if (api && token && folderId) await attempt(dropDocuments)
  if (signedIn) {
    await attempt(removeProperty)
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
