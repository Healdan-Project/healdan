// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, apiContext, authorized, call, deviceToken, matterFolders, sessionApi, signIn, specsFolder } from './helpers'

// A Class's list columns reach its folders (list columns by Class spec, sections 6, 7 and 10), as the stack's admin and webuser.
// The admin gives a Class of the run's own a layout on Settings > Properties > List Columns (From and Sent ticked on top of
// the standard columns); webuser then sees it in a folder of that Class, and not in a folder with none, which counts as the
// Default Class and keeps the standard columns. Hiding Sent in the Class's folder is kept over a reload, in webuser's browser
// and for that Class only, and the Columns panel's Reset to Default brings the firm's layout back. It changes nothing global:
// the Class is the run's own, one per browser per run, and its two folders are in the specs' E2E folder in matter 1.1. At the
// end the layout is cleared, the folder takes no Class again, the Class is removed, and the folders are deleted and removed
// from webuser's Trash; afterAll does the same whatever the run got to, each step on its own, and throws the first failure.
// A run that's killed rather than one that fails leaves its Class and its folders on the stack.
test.describe.configure({ mode: 'serial' })

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }
const STANDARD = ['title', 'docNumber', 'version', 'author', 'edited']
const FIRMS = [...STANDARD, 'from', 'sent']

let docClass = ''
let api: APIRequestContext | undefined
let token = ''
/** The folder given the Class, and the one that isn't */
const folders = { classed: 0, plain: 0 }
/** What the run made, as far as it got: afterAll undoes each */
const made = { docClass: false, layout: false, classedFolder: false }
let adminContext: BrowserContext | undefined
let admin: Page
let signedIn = false
let userContext: BrowserContext | undefined
let user: Page

const main = (page: Page) => page.getByRole('main')
const grid = (page: Page) => main(page).getByRole('grid')
const adminApi = <T>(method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE', path: string, body?: unknown) => sessionApi<T>(admin, method, `/v1${path}`, body)

/** The headings' column ids, left to right as drawn */
async function shown(page: Page): Promise<string[]> {
  return grid(page)
    .locator('[role="columnheader"]')
    .evaluateAll((all) => all.map((one) => ({ key: one.getAttribute('data-column-key') ?? '', x: one.getBoundingClientRect().x })).sort((a, b) => a.x - b.x).map((one) => one.key))
}

/** A folder opened in webuser's browser, with its list drawn */
async function openFolder(id: number) {
  await user.goto(`/app/folders/${id}`)
  await expect(grid(user)).toBeVisible()
  await expect(grid(user).getByRole('columnheader', { name: 'Title', exact: true })).toBeVisible()
}

const columnsButton = () => main(user).getByRole('button', { name: 'Columns', exact: true })

test.beforeAll(async ({ browser, playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  // A time and a random part, so two runs, or the two browsers, never share a name
  const stamp = `${Date.now().toString(36)}${Math.floor(Math.random() * 36 ** 4).toString(36)}`
  const run = `${testInfo.project.name}-${stamp}`
  docClass = `E2E Columns ${testInfo.project.name.slice(0, 1)}${stamp}`
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, `list-columns-${run}`)
  const { documents } = await matterFolders(api, token)
  const e2e = await specsFolder(api, token, documents)
  folders.classed = (await call<{ id: number }>(api.post('/api/v1/folders', { ...authorized(token), data: { parentId: e2e, name: `Classed ${run}` } }), 'making the classed folder')).id
  folders.plain = (await call<{ id: number }>(api.post('/api/v1/folders', { ...authorized(token), data: { parentId: e2e, name: `Plain ${run}` } }), 'making the plain folder')).id
  adminContext = await browser.newContext(testInfo.project.use)
  admin = await adminContext.newPage()
  userContext = await browser.newContext(testInfo.project.use)
  user = await userContext.newPage()
})

test.afterAll(async () => {
  let failed: unknown
  const attempt = async (step: () => Promise<void>) => {
    try {
      await step()
    } catch (failure) {
      failed ??= failure
    }
  }
  if (signedIn) {
    // The folder takes no Class again (an equal-to-inherited value inherits), which frees the Class to be removed
    if (made.classedFolder)
      await attempt(async () => {
        const answer = await adminApi('PUT', `/admin/folders/${folders.classed}/properties`, { values: { docclass: null } })
        expect([200, 404], `clearing the folder's Class: HTTP ${answer.status}`).toContain(answer.status)
      })
    if (made.layout)
      await attempt(async () => {
        const answer = await adminApi('DELETE', `/admin/properties/classes/columns?class=${encodeURIComponent(docClass)}`)
        expect([200, 404], `clearing ${docClass}'s layout: HTTP ${answer.status}`).toContain(answer.status)
      })
    if (made.docClass)
      await attempt(async () => {
        const answer = await adminApi('DELETE', `/admin/properties/classes?class=${encodeURIComponent(docClass)}`)
        expect([200, 404], `removing ${docClass}: HTTP ${answer.status}`).toContain(answer.status)
      })
  }
  if (api && token) {
    for (const id of [folders.classed, folders.plain]) {
      if (!id) continue
      await attempt(async () => {
        const deleted = await api!.delete(`/api/v1/folders/${id}`, authorized(token))
        expect([200, 404], `deleting folder ${id}: HTTP ${deleted.status()}`).toContain(deleted.status())
        if (deleted.status() === 200) {
          const removed = await api!.delete(`/api/v1/trash/${((await deleted.json()) as { id: number }).id}`, authorized(token))
          expect([204, 404], `removing folder ${id} from the Trash: HTTP ${removed.status()}`).toContain(removed.status())
        }
      })
    }
  }
  await userContext?.close()
  await adminContext?.close()
  if (api) {
    if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
    await api.dispose()
  }
  if (failed !== undefined) throw failed
})

test("a Class's list columns reach its folders, and a person's own change stays with that Class until Reset to Default", async () => {
  await test.step('the admin adds the Class, gives one folder it, and ticks From and Sent on List Columns', async () => {
    await admin.goto('/admin/settings/properties?tab=columns')
    await expect(admin).toHaveURL(/\/signin\//)
    await signIn(admin, ADMIN)
    await expect(admin).toHaveURL(/\/admin\/settings\/properties\?tab=columns$/)
    signedIn = true

    // Counted as made before the call, so afterAll removes it whatever happens after the server's write (404 is fine)
    made.docClass = true
    const added = await adminApi('POST', '/admin/properties/classes', { name: docClass })
    expect(added.status, `adding ${docClass}`).toBe(200)
    made.classedFolder = true
    const given = await adminApi('PUT', `/admin/folders/${folders.classed}/properties`, { values: { docclass: docClass } })
    expect(given.status, 'giving the folder its Class').toBe(200)

    await admin.reload()
    const panel = main(admin).getByRole('tabpanel', { name: 'List Columns' })
    await expect(panel).toBeVisible()
    await panel.getByRole('button', { name: docClass, exact: true }).click()
    await expect(panel.getByRole('heading', { level: 2, name: docClass })).toBeVisible()
    // On Standard, which the chooser shows ticked, and Use Standard has nothing to clear
    await expect(panel.getByRole('button', { name: 'Use Standard' })).toBeDisabled()
    const shownGroup = panel.getByRole('group', { name: 'Shown, in This Order' })
    await expect(shownGroup.getByRole('checkbox', { name: 'Title' })).toBeChecked()
    // Each tick is drawn at once and sends the whole list, a tick made while one is on its way going after it, so the
    // one request that holds Sent holds From too. webuser opens the folder only once the server has answered it.
    made.layout = true
    const saved = admin.waitForResponse(
      (response) =>
        new URL(response.url()).pathname === '/api/v1/admin/properties/classes/columns' &&
        response.request().method() === 'PUT' &&
        (response.request().postData() ?? '').includes('"sent"'),
    )
    for (const name of ['From', 'Sent']) {
      await panel.getByRole('group', { name: 'Available' }).getByText(name, { exact: true }).click()
      await expect(shownGroup.getByRole('checkbox', { name })).toBeChecked()
    }
    expect((await saved).status(), "saving the Class's layout").toBe(200)
    await expect(panel.getByRole('button', { name: 'Use Standard' })).toBeEnabled()
    await expect(panel.getByRole('table', { name: 'Preview' }).getByRole('columnheader')).toHaveText(['Title', 'Doc #', 'Version', 'Author', 'Edit Date', 'From', 'Sent'])
    await expect(panel.getByRole('table', { name: 'Class' }).getByRole('row').filter({ hasText: docClass })).toContainText('7 columns')
  })

  await test.step("webuser sees the layout in the Class's folder, and the standard columns in the other", async () => {
    await user.goto('/signin/')
    await signIn(user)
    await expect(user.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
    await openFolder(folders.classed)
    await expect.poll(() => shown(user)).toEqual(FIRMS)
    for (const name of ['Title', 'Doc #', 'Version', 'Author', 'Edit Date', 'From', 'Sent']) await expect(grid(user).getByRole('columnheader', { name, exact: true })).toBeVisible()
    await columnsButton().click()
    await expect(user.getByRole('dialog', { name: 'Columns' }).getByText(`For Folders of Class ${docClass}`)).toBeVisible()
    await user.keyboard.press('Escape')

    await openFolder(folders.plain)
    await expect.poll(() => shown(user)).toEqual(STANDARD)
    await expect(grid(user).getByRole('columnheader', { name: 'From', exact: true })).toHaveCount(0)
  })

  await test.step('hiding Sent in the Class\'s folder is kept over a reload, for that Class only', async () => {
    await openFolder(folders.classed)
    await columnsButton().click()
    const panel = user.getByRole('dialog', { name: 'Columns' })
    // Only a shown column's tick box hides it (#434), a click on its name choosing it: the box's label is clicked, as a
    // person clicks the box drawn in it, as the input itself is hidden under the box
    await panel.getByRole('group', { name: 'Shown' }).getByRole('checkbox', { name: 'Sent' }).locator('xpath=ancestor::label[1]').click()
    await expect(panel.getByRole('group', { name: 'More Columns' }).getByRole('checkbox', { name: 'Sent' })).toBeVisible()
    await expect(panel.getByRole('group', { name: 'Shown' }).getByRole('checkbox', { name: 'Sent' })).toHaveCount(0)
    await user.keyboard.press('Escape')
    await expect(panel).toBeHidden()
    const own = [...STANDARD, 'from']
    await expect.poll(() => shown(user)).toEqual(own)
    await user.reload()
    await expect(grid(user).getByRole('columnheader', { name: 'Title', exact: true })).toBeVisible()
    await expect.poll(() => shown(user)).toEqual(own)

    // The other folder keeps its standard columns: the change is the Class's
    await openFolder(folders.plain)
    await expect.poll(() => shown(user)).toEqual(STANDARD)
  })

  await test.step("Reset to Default brings the firm's layout back", async () => {
    await openFolder(folders.classed)
    await expect.poll(() => shown(user)).toEqual([...STANDARD, 'from'])
    await columnsButton().click()
    const panel = user.getByRole('dialog', { name: 'Columns' })
    await panel.getByRole('button', { name: 'Reset to Default' }).click()
    await expect.poll(() => shown(user)).toEqual(FIRMS)
    await user.keyboard.press('Escape')
    await user.reload()
    await expect(grid(user).getByRole('columnheader', { name: 'Title', exact: true })).toBeVisible()
    await expect.poll(() => shown(user)).toEqual(FIRMS)
  })

  await test.step('the layout cleared, the folder takes no Class and the Class is removed', async () => {
    const cleared = await adminApi('DELETE', `/admin/properties/classes/columns?class=${encodeURIComponent(docClass)}`)
    expect(cleared.status, "clearing the Class's layout").toBe(200)
    made.layout = false
    await openFolder(folders.classed)
    await expect.poll(() => shown(user)).toEqual(STANDARD)
    const freed = await adminApi('PUT', `/admin/folders/${folders.classed}/properties`, { values: { docclass: null } })
    expect(freed.status, "taking the folder's Class off").toBe(200)
    made.classedFolder = false
    const removed = await adminApi('DELETE', `/admin/properties/classes?class=${encodeURIComponent(docClass)}`)
    expect(removed.status, `removing ${docClass}`).toBe(200)
    made.docClass = false
  })
})
