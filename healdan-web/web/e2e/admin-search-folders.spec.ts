// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, USERNAME, apiContext, authorized, call, deviceToken, escape, fileDocument, matterFolders, sessionApi, signIn, specsFolder } from './helpers'

// A search folder's conditions on Healdan's own properties (built-in property conditions spec, sections 4 to 7), as the
// stack's admin and webuser. webuser files two emails and a text file into a folder of the run's own. In New Search Folder
// the admin finds the properties in groups, and makes one by an email's Subject, which webuser opens and finds the one
// email in; Documents, Not Emails then asks about the condition it would drop, and Cancel keeps it. Another, by Author and
// Comments, lists the text file alone.
//
// It changes nothing firm-wide. Its names are the run's own, one set per browser per run, and its folder is in the shared
// E2E folder in matter 1.1. afterAll deletes that folder, with everything in it, and removes it from the Trash.
test.describe.configure({ mode: 'serial' })

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }

/** This run's names, made in beforeAll; the word is in its emails' subjects and the text file's Comments, and `intake` and `note` are documents' names as filed */
let names = { folder: '', word: '', intake: '', note: '', byIntake: '', byAuthor: '' }

let api: APIRequestContext | undefined
let token = ''
/** The run's folder, in the shared E2E folder */
let folderId = 0
let matterId = 0
let adminContext: BrowserContext | undefined
let admin: Page
let signedIn = false
let userContext: BrowserContext | undefined
let user: Page

const main = (page: Page) => page.getByRole('main')
const whole = (text: string) => new RegExp(`^${escape(text).source}$`)
const chosen = () => main(admin).getByRole('region', { name: 'Chosen Folder' })
const condition = (form: Locator, label: string) => form.getByRole('group', { name: `${label} Condition`, exact: true })

/** An email as an .eml file */
const email = (name: string, subject: string) =>
  Buffer.from(
    [
      'From: E2E <e2e@e2e.invalid>',
      'To: E2E <e2e@e2e.invalid>',
      `Subject: ${subject}`,
      'Date: Sun, 22 Nov 2026 10:00:00 +0000',
      `Message-ID: <${name}@e2e.invalid>`,
      'MIME-Version: 1.0',
      'Content-Type: text/plain; charset="utf-8"',
      '',
      "An email of the run's own",
      '',
    ].join('\r\n'),
  )

/** New Search Folder in the run's folder, on the matter's Workspace tab, with its name and At Any Time */
async function newSearchFolder(name: string): Promise<Locator> {
  await admin.goto(`/admin/matters/${matterId}?tab=workspace`)
  await main(admin)
    .getByRole('treegrid')
    .getByRole('row', { name: whole(names.folder) })
    .click()
  await expect(chosen().getByRole('heading', { level: 2, name: names.folder, exact: true })).toBeVisible()
  await main(admin).getByRole('button', { name: 'New Search Folder', exact: true }).click()
  const dialog = admin.getByRole('dialog', { name: `New Search Folder in ${names.folder}` })
  await dialog.getByRole('textbox', { name: 'Name' }).fill(name)
  // A radio is hidden under its label, as a person would click the words
  await dialog.getByRole('radiogroup', { name: 'Changed', exact: true }).getByText('At Any Time', { exact: true }).click()
  return dialog
}

/** Makes it, and waits for it to be chosen */
async function create(dialog: Locator, name: string) {
  await dialog.getByRole('button', { name: 'Create', exact: true }).click()
  await expect(dialog).toBeHidden()
  await expect(chosen().getByRole('heading', { level: 2, name, exact: true })).toBeVisible()
}

/** webuser opens a search folder of the run's, and finds these documents in it and no others */
async function lists(name: string, documents: string[]) {
  const inside = await call<{ items: { id: number; name: string; kind: string }[] }>(
    api!.get(`/api/v1/folders/${folderId}/children?type=folder&limit=200`, authorized(token)),
    `the folders of ${names.folder}`,
  )
  const id = inside.items.find((one) => one.kind === 'searchFolder' && one.name === name)?.id
  expect(id, `${name} is in ${names.folder}`).toBeTruthy()
  await user.goto(`/app/folders/${id}`)
  await expect(main(user).getByRole('heading', { level: 1, name })).toBeVisible()
  await expect.poll(async () => (await main(user).getByRole('grid').getByRole('rowheader').allInnerTexts()).map((one) => one.trim())).toEqual(documents)
}

test.beforeAll(async ({ browser, playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  // A time and a random part, so two runs, or the two browsers, never share a name
  const stamp = `${Date.now().toString(36)}${Math.floor(Math.random() * 36 ** 4).toString(36)}`
  const run = `${testInfo.project.name}-${stamp}`
  names = {
    folder: `Search Folders ${run}`,
    word: `sfc${stamp}`,
    // Healdan names an email it files by its subject, which a colon can't be in
    intake: `Matter Intake_ sfc${stamp}.eml`,
    note: `Note ${run}.txt`,
    byIntake: `Intake Emails ${run}`,
    byAuthor: `By Author ${run}`,
  }
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, `search-folders-${run}`)
  const { matter, documents } = await matterFolders(api, token)
  matterId = (await call<{ matter: { id: number } }>(api.get(`/api/v1/folders/${matter}`, authorized(token)), "matter 1.1's own folder")).matter.id
  const e2e = await specsFolder(api, token, documents)
  folderId = (await call<{ id: number }>(api.post('/api/v1/folders', { ...authorized(token), data: { parentId: e2e, name: names.folder } }), `making ${names.folder}`)).id
  await fileDocument(api, token, folderId, `intake-${run}.eml`, 'message/rfc822', email(`intake-${run}`, `Matter Intake: ${names.word}`))
  await fileDocument(api, token, folderId, `other-${run}.eml`, 'message/rfc822', email(`other-${run}`, `Lunch ${names.word}`))
  await fileDocument(api, token, folderId, names.note, 'text/plain', Buffer.from("A note of the run's own"), { comments: `About ${names.word}` })
  adminContext = await browser.newContext(testInfo.project.use)
  admin = await adminContext.newPage()
  userContext = await browser.newContext(testInfo.project.use)
  user = await userContext.newPage()
})

test.afterAll(async () => {
  try {
    // The admin deletes it, as only an administrator may delete a search folder in it; webuser when none was made
    if (folderId && signedIn) {
      const deleted = await sessionApi<{ trashItemId: number }>(admin, 'DELETE', `/v1/admin/folders/${folderId}`)
      expect(deleted.status, `deleting ${names.folder}`).toBe(200)
      const removed = await sessionApi(admin, 'DELETE', `/v1/trash/${deleted.body!.trashItemId}`)
      expect(removed.status, `removing ${names.folder} from the Trash`).toBe(204)
    } else if (folderId && api) {
      const deleted = await call<{ id: number }>(api.delete(`/api/v1/folders/${folderId}`, authorized(token)), `deleting ${names.folder}`)
      await api.delete(`/api/v1/trash/${deleted.id}`, authorized(token))
    }
  } finally {
    await userContext?.close()
    await adminContext?.close()
    if (api) {
      if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
      await api.dispose()
    }
  }
})

test("a search folder by an email's Subject lists that email alone, and another Kind asks before it drops the condition", async () => {
  await admin.goto('/admin/')
  await expect(admin).toHaveURL(/\/signin\//)
  await signIn(admin, ADMIN)
  await expect(admin).toHaveURL(/\/admin\//)
  signedIn = true
  await user.goto('/app/')
  await expect(user).toHaveURL(/\/signin\//)
  await signIn(user)

  const dialog = await newSearchFolder(names.byIntake)
  const add = dialog.getByRole('combobox', { name: 'Add a Condition' })
  // It's drawn once the rule's properties have come, which evaluateAll doesn't wait for
  await expect(add).toBeVisible()
  // The stack has no custom property of every Class to count on, so the third group may be missing
  const groups = await add.locator('optgroup').evaluateAll((all) => all.map((one) => (one as HTMLOptGroupElement).label))
  expect(groups.slice(0, 2)).toEqual(['Built In', 'Emails Only'])
  await add.selectOption({ label: 'Subject' })
  const subject = condition(dialog, 'Subject')
  await expect(subject.getByText('Only emails can meet this condition.')).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Create', exact: true })).toBeDisabled()
  await subject.getByRole('textbox', { name: 'Subject' }).fill(`Matter Intake: ${names.word}`)
  await create(dialog, names.byIntake)
  await lists(names.byIntake, [names.intake])

  const rule = chosen().getByRole('region', { name: 'Rule', exact: true })
  const kind = rule.getByRole('combobox', { name: 'Kind', exact: true })
  await kind.selectOption({ label: 'Documents, Not Emails' })
  const question = admin.getByRole('alertdialog', { name: 'Change the Kind?' })
  await expect(question.getByText('Changing the Kind removes the conditions on Subject, which only emails have.')).toBeVisible()
  await question.getByRole('button', { name: 'Cancel', exact: true }).click()
  await expect(question).toBeHidden()
  await expect(kind).toHaveValue('all')
  await expect(condition(rule, 'Subject').getByRole('textbox', { name: 'Subject' })).toHaveValue(`Matter Intake: ${names.word}`)
})

test('a search folder by Author and Comments lists the document that meets both', async () => {
  const dialog = await newSearchFolder(names.byAuthor)
  const add = dialog.getByRole('combobox', { name: 'Add a Condition' })
  await add.selectOption({ label: 'Author' })
  const author = condition(dialog, 'Author')
  await author.getByRole('combobox', { name: 'Add a Person' }).fill(USERNAME)
  await admin.getByRole('option').filter({ hasText: new RegExp(`${USERNAME}$`) }).click()
  await expect(author.getByRole('list', { name: 'Author' }).getByRole('listitem')).toHaveCount(1)
  await add.selectOption({ label: 'Comments' })
  await condition(dialog, 'Comments').getByRole('textbox', { name: 'Comments' }).fill(names.word)
  await create(dialog, names.byAuthor)
  // webuser is the emails' Author too, but only the note has the word in its Comments
  await lists(names.byAuthor, [names.note])
})
