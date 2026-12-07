// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type Locator, type Page } from '@playwright/test'
import { PASSWORD, apiContext, authorized, call, deviceToken, escape, fileDocument, secondMatterFolders, signIn, specsFolder } from './helpers'

// Permissions in the User app (user app gaps spec 9.6), as webuser, who isn't an administrator but holds Full Access on
// matter 1.4's own folder (the smoke fixture's `smoke-matter-owner` step) and so the Security permission on the folders
// inside it that follow it. A folder's Permissions…, from the ⋯ beside its name: Set Own Permissions, a row lowered to Read
// Only, Save, and the dialog opened again shows it; Everyone's level is greyed out where it would grant more than the
// parent; and Follow E2E puts the folder back to following its parent. Then an exception added to a document from its
// Access tab's Change…, which the tab shows once saved.
//
// Everyone isn't the row lowered. Matter 1.4's own folder gives Everyone the Smoke template's eight permissions (Read,
// Write, Add, Download and Preview from `smoke-fixture`, Rename, Move and Delete from `smoke-organising`), which hold no
// Print or Email, so inside the matter no named level is within the parent's for Everyone: each is greyed out, "More than
// E2E allows", which is the greyed-out check. The row lowered is the matter's owner's (the administrator's own group, at
// Full Access on the parent), which an administrator's access doesn't depend on; webuser's own row stays, as lowering it
// would take away webuser's own right to change the permissions, which the server refuses.
//
// Everything changed is this run's own: a folder made for it inside the specs' E2E folder in matter 1.4's Documents
// (helpers' specsFolder), and a document filed into it, so another spec, or the other browser's run, never sees the change.
// The folder ends following its parent again; the document's exception stays with it, as the other specs leave their
// objects.
const RUN = `prm${Date.now().toString(36)}`
const FOLDER = `Permissions ${RUN}`
const DOCUMENT = `Permissions ${RUN}.txt`
// The folder the run's folder is in, which bounds its list (P1) and which Follow follows
const PARENT = 'E2E'
// The person an exception is added for: test-api.sh's apiuser, User Api, who isn't webuser, so webuser's own access to the
// document stays as the folder gives it
const PERSON = { find: 'apiuser', name: 'User Api' }

interface AccessRow {
  name: string
  owner: boolean
  person: boolean
  level: string
  permissions: string[]
}

let api: APIRequestContext | undefined
let token = ''
let folderId = 0
let docNumber = 0
// The matter's owner's row, by the name the dialog gives it
let ownerName = ''

test.beforeAll(async ({ playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  const home = await specsFolder(api, token, (await secondMatterFolders(api, token)).documents)
  folderId = (await call<{ id: number }>(api.post('/api/v1/folders', { ...authorized(token), data: { parentId: home, name: FOLDER } }), `making ${FOLDER}`)).id
  docNumber = await fileDocument(api, token, folderId, DOCUMENT, 'text/plain', Buffer.from(`Permissions ${RUN}`))
  // A new folder follows the folders above it, so it lists the matter's rows, the owner's among them
  const access = await call<{ rows: AccessRow[]; parentRows: AccessRow[]; canChange: boolean }>(
    api.get(`/api/v1/folders/${folderId}/access`, authorized(token)),
    `who can use ${FOLDER}`,
  )
  expect(access.canChange, 'webuser holds Security in matter 1.4 (smoke-matter-owner)').toBe(true)
  const owner = access.rows.find((row) => row.owner)
  expect(owner, "matter 1.4's owner is on its list").toBeTruthy()
  ownerName = owner!.name
  expect(access.rows.map((row) => row.name), "Everyone is on matter 1.4's list (the Smoke template's)").toContain('Everyone')
  // The greyed-out check counts on Everyone's row on E2E being the fixture's: Custom, without Print or Email
  const everyone = access.parentRows.find((row) => !row.person && row.name === 'Everyone')
  expect(everyone, `Everyone is on ${PARENT}'s list`).toBeTruthy()
  expect(everyone!.level, "Everyone is at Custom on matter 1.4 (smoke-fixture's EVERYONE_GETS and smoke-organising's Rename, Move and Delete)").toBe('custom')
  expect(everyone!.permissions, "Everyone's row on matter 1.4 holds no Print or Email (smoke-fixture's EVERYONE_GETS)").not.toContain('print')
  expect(everyone!.permissions, "Everyone's row on matter 1.4 holds no Print or Email (smoke-fixture's EVERYONE_GETS)").not.toContain('email')
  // The person the exception is added for, as the finder will name them
  const people = await call<{ items: { id: number; username: string; name: string }[] }>(api.get(`/api/v1/users?q=${PERSON.find}`, authorized(token)), `finding ${PERSON.find}`)
  expect(
    people.items.find((one) => one.username === PERSON.find)?.name,
    `the smoke fixture's ${PERSON.find} (smoke-api-user) is found by GET /v1/users and named ${PERSON.name}`,
  ).toBe(PERSON.name)
})

test.afterAll(async () => {
  if (!api) return
  if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
  await api.dispose()
})

const main = (page: Page) => page.getByRole('main')

async function signedIn(page: Page, address: string) {
  await page.goto('/signin/')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  await page.goto(address)
}

/** Permissions… from the ⋯ beside the open folder's name, and the dialog, once its own read of the rows has answered */
async function openFolderPermissions(page: Page): Promise<Locator> {
  await main(page).getByRole('button', { name: `More for ${FOLDER}` }).click()
  await page.getByRole('menuitem', { name: 'Permissions…' }).click()
  const dialog = page.getByRole('dialog', { name: `Who Can Use ${FOLDER}` })
  await expect(dialog.getByRole('table', { name: `Who Can Use ${FOLDER}` })).toBeVisible()
  return dialog
}

/**
 * Saves, and waits for the dialog to close with its toast. An earlier save's toast, which goes after 5 seconds, is waited
 * out first, so the toast seen is this save's.
 */
async function save(page: Page, dialog: Locator, name: string) {
  const saved = page.getByText(`Saved who can use ${name}`, { exact: true })
  await expect(saved).toHaveCount(0)
  await dialog.getByRole('button', { name: 'Save' }).click()
  // The dialog closes only once the server has taken the change; a refusal keeps it open, saying why
  await expect(dialog).toBeHidden()
  await expect(saved).toBeVisible()
}

test("sets a folder's own permissions, lowers a row to Read Only, sees it again, and has it follow its parent once more", async ({ page }) => {
  await signedIn(page, `/app/folders/${folderId}`)
  await expect(main(page).getByRole('heading', { level: 1, name: FOLDER })).toBeVisible()

  // A new folder follows the folders above it: their rows, nothing to change until it has its own
  let dialog = await openFolderPermissions(page)
  await expect(dialog.getByText(/^This folder follows the permissions of .+\.$/)).toBeVisible()
  await expect(dialog.getByRole('combobox')).toHaveCount(0)
  await dialog.getByRole('button', { name: 'Set Own Permissions' }).click()
  await expect(dialog.getByText('This folder has its own permissions.')).toBeVisible()
  await expect(dialog.getByText('A folder inside can narrow this list, never widen it.')).toBeVisible()

  // Everyone's eight permissions hold no Print or Email, so every named level would grant more than E2E does
  const everyone = dialog.getByRole('combobox', { name: 'Access for Everyone', exact: true })
  await expect(everyone).toHaveValue('custom')
  for (const level of ['Read Only', 'Read/Write', 'Full Access'])
    await expect(everyone.locator('option', { hasText: `${level} (More than ${PARENT} allows)` })).toBeDisabled()
  // The owner has Full Access on E2E, so nothing is greyed out for that row
  const owner = dialog.getByRole('combobox', { name: `Access for ${ownerName}`, exact: true })
  await expect(owner).toHaveValue('full-access')
  await expect(owner.locator('option:disabled')).toHaveCount(0)

  await owner.selectOption('read-only')
  await save(page, dialog, FOLDER)

  // Opened again, the dialog asks the server again, and shows what was saved
  dialog = await openFolderPermissions(page)
  await expect(dialog.getByText('This folder has its own permissions.')).toBeVisible()
  await expect(dialog.getByRole('combobox', { name: `Access for ${ownerName}`, exact: true })).toHaveValue('read-only')
  await expect(dialog.getByRole('combobox', { name: 'Access for Everyone', exact: true })).toHaveValue('custom')

  // Follow E2E takes effect on Save, and the folder follows its parent again
  await dialog.getByRole('button', { name: `Follow ${PARENT}` }).click()
  await expect(dialog.getByText(`Once saved, this folder follows the permissions of ${PARENT}.`)).toBeVisible()
  await expect(dialog.getByRole('combobox')).toHaveCount(0)
  await save(page, dialog, FOLDER)
  dialog = await openFolderPermissions(page)
  await expect(dialog.getByText(/^This folder follows the permissions of .+\.$/)).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Set Own Permissions' })).toBeVisible()
  await dialog.getByRole('button', { name: 'Cancel' }).click()
  await expect(dialog).toBeHidden()
})

test("adds an exception to a document from its Access tab's Change…, and the tab shows it", async ({ page }) => {
  await signedIn(page, `/app/folders/${folderId}?sel=${docNumber}`)
  const details = page.getByRole('region', { name: 'Details' })
  await expect(details.getByRole('heading', { name: DOCUMENT })).toBeVisible()
  await details.getByRole('tab', { name: 'Access' }).click()
  const tab = details.getByRole('tabpanel', { name: 'Access' })
  await expect(tab.getByRole('table', { name: /^From the Folder / })).toBeVisible()
  await expect(tab.getByRole('heading', { name: 'Exceptions for This Document' })).toBeVisible()
  await expect(tab.getByText('None', { exact: true })).toBeVisible()

  await tab.getByRole('button', { name: 'Change…' }).click()
  const dialog = page.getByRole('dialog', { name: `Who Can Use ${DOCUMENT}` })
  await expect(dialog.getByRole('table', { name: /^From the Folder / })).toBeVisible()
  await expect(
    dialog.getByText(
      "An exception changes one group's or person's access to this document. It can't keep out anyone the folder lets in: to do that, move the document to a folder they can't use.",
    ),
  ).toBeVisible()
  await dialog.getByRole('button', { name: 'Add Person or Group' }).click()
  const finder = page.getByRole('dialog', { name: 'Add Person or Group' })
  await finder.getByRole('combobox', { name: 'Find a Person or Group' }).fill(PERSON.find)
  await page.getByRole('option', { name: escape(PERSON.name) }).click()
  await expect(finder).toBeHidden()
  // A new exception starts at Read Only
  await expect(dialog.getByRole('table', { name: 'Exceptions for This Document' }).getByRole('combobox', { name: `Access for ${PERSON.name}` })).toHaveValue('read-only')
  await save(page, dialog, DOCUMENT)

  // The tab shows what was saved, with nothing to change in it
  const exceptions = tab.getByRole('table', { name: 'Exceptions for This Document' })
  await expect(exceptions.getByRole('row', { name: escape(PERSON.name) })).toContainText('Read Only')
  await expect(tab.getByText('None', { exact: true })).toBeHidden()
  await expect(tab.getByRole('combobox')).toHaveCount(0)
})
