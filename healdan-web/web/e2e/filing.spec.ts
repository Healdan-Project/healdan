// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type Locator, type Page } from '@playwright/test'
import { PASSWORD, apiContext, authorized, call, deviceToken, fileDocument, matterFolders, signIn } from './helpers'

// Filing by drag and drop (M6 spec section 6.5): three files dropped on a folder's list, one of them an email that is already
// in the matter, and one file dropped on a document's row as its next version. Playwright can't drag real files, so each
// drop is the events a browser makes (dragenter, dragover, drop) on the page's element, with a DataTransfer built in the page
// that holds Files. The documents are this run's own, in matter 1.1's Documents folder, which the smoke fixture makes.
const RUN = `fil${Date.now().toString(36)}`
const FIRST = `Dropped one ${RUN}.txt`
const SECOND = `Dropped two ${RUN}.txt`
const EMAIL = `Already filed ${RUN}.eml`
const VERSIONED = `Versioned ${RUN}.txt`

const email = Buffer.from(
  [
    'From: Dunmere Pryce <dunmere@pryce.example>',
    'To: Priya Nair <priya@example.test>',
    `Subject: Already filed ${RUN}`,
    'Date: Tue, 03 Nov 2026 10:00:00 +0000',
    `Message-ID: <filing-${RUN}@pryce.example>`,
    'MIME-Version: 1.0',
    'Content-Type: text/plain; charset="utf-8"',
    '',
    `Filed twice? ${RUN}`,
    '',
  ].join('\r\n'),
  'utf-8',
)

let api: APIRequestContext | undefined
let token = ''
let documentsFolder = 0
let matterFolder = 0
let emailNumber = 0
let versionedNumber = 0

test.beforeAll(async ({ playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  const folders = await matterFolders(api, token)
  documentsFolder = folders.documents
  matterFolder = folders.matter
  emailNumber = await fileDocument(api, token, documentsFolder, EMAIL, 'message/rfc822', email)
  versionedNumber = await fileDocument(api, token, documentsFolder, VERSIONED, 'text/plain', Buffer.from(`First draft ${RUN}`))
})

test.afterAll(async () => {
  if (!api) return
  if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
  await api.dispose()
})

const main = (page: Page) => page.getByRole('main')
// Newest first: the folder holds more than a page of documents by now, so the ones just filed are found by sorting
const folderPath = () => `/app/folders/${documentsFolder}?sort=edited&order=desc`

interface Dropped {
  name: string
  type: string
  text: string
}

/** What a browser does when files are dropped on `target`: dragenter, dragover and drop with a DataTransfer of Files */
async function dropFiles(target: Locator, files: Dropped[]) {
  await target.evaluate((element, dropped) => {
    const transfer = new DataTransfer()
    for (const one of dropped) transfer.items.add(new File([one.text], one.name, { type: one.type }))
    for (const type of ['dragenter', 'dragover', 'drop']) element.dispatchEvent(new DragEvent(type, { bubbles: true, cancelable: true, dataTransfer: transfer }))
  }, files)
}

test('files three dropped files, says an email already in the matter is, and saves a file dropped on a row as its next version', async ({ page }) => {
  await page.goto('/signin/')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  await page.goto(folderPath())
  const list = main(page).getByRole('grid')
  await expect(list.getByRole('row', { name: new RegExp(VERSIONED.replace('.', '\\.')) })).toBeVisible()

  // Three files on the list: two new ones, and the email the matter already holds
  await dropFiles(list, [
    { name: FIRST, type: 'text/plain', text: `The first of ${RUN}` },
    { name: SECOND, type: 'text/plain', text: `The second of ${RUN}` },
    { name: EMAIL, type: 'message/rfc822', text: email.toString('utf-8') },
  ])
  const tray = page.getByRole('region', { name: 'Filing' })
  await expect(tray.getByText(`Already in this matter as # ${emailNumber}`)).toBeVisible()
  await expect(tray.getByText(/^Filed as # \d+$/)).toHaveCount(2)
  await expect(tray.getByRole('button', { name: `Show ${EMAIL}` })).toBeVisible()

  // The new rows are in the list, filed by this person
  for (const name of [FIRST, SECOND]) await expect(list.getByRole('row', { name: new RegExp(name.replace('.', '\\.')) })).toBeVisible()
  // The email wasn't filed again
  const copies = await call<{ items: { copies: { document: { docNumber: number } }[] }[] }>(api!.get(`/api/v1/emails?messageId=${encodeURIComponent(`filing-${RUN}@pryce.example`)}`, authorized(token)), 'the email\'s copies')
  expect(copies.items.flatMap((one) => one.copies.map((copy) => copy.document.docNumber))).toEqual([emailNumber])

  // One file on a document's row asks, and Save as Version 2 saves it through POST /versions
  const row = list.getByRole('row', { name: new RegExp(VERSIONED.replace('.', '\\.')) })
  await dropFiles(row, [{ name: `Draft ${RUN}.txt`, type: 'text/plain', text: `Second draft ${RUN}` }])
  const question = page.getByRole('dialog', { name: `Save as Version 2 of # ${versionedNumber}, or File as a New Document?` })
  await expect(question).toBeVisible()
  await question.getByRole('button', { name: 'Save as Version 2' }).click()
  await expect(tray.getByText(`Saved as Version 2 of # ${versionedNumber}`)).toBeVisible()
  const saved = await call<{ version: string; name: string }>(api!.get(`/api/v1/documents/${versionedNumber}`, authorized(token)), 'the saved document')
  expect(saved).toMatchObject({ version: '2.0', name: VERSIONED })
})

test('a file dropped on the Documents row of the matter\'s top level is filed into Documents, and one on the top level itself is refused', async ({ page }) => {
  const NAME = `Row drop ${RUN}.txt`
  await page.goto('/signin/')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  await page.goto(`/app/folders/${matterFolder}`)
  const list = main(page).getByRole('grid')
  const row = list.getByRole('row', { name: /^Documents/ })
  await expect(row).toBeVisible()

  await dropFiles(list, [{ name: `Top ${RUN}.txt`, type: 'text/plain', text: 'refused' }])
  await expect(page.getByText('Choose a folder inside the matter')).toBeVisible()

  await dropFiles(row, [{ name: NAME, type: 'text/plain', text: `Into Documents ${RUN}` }])
  const tray = page.getByRole('region', { name: 'Filing' })
  await expect(tray.getByText(/^Filed as # \d+$/)).toBeVisible()
  await expect(tray.getByText('In Documents')).toBeVisible()
  const inside = await call<{ items: { name: string }[] }>(api!.get(`/api/v1/folders/${documentsFolder}/children?sort=edited&order=desc&limit=20`, authorized(token)), 'Documents')
  expect(inside.items.map((one) => one.name)).toContain(NAME)
})

// Links Between Documents (user app gaps spec 6.3): an email filed with its attachment links the two, and each one's
// Properties tab ends with a Links section naming the other, which opens it
test('an email filed with its attachment shows the link on both documents, and each opens the other', async ({ page }) => {
  const ATTACHED = `Attached ${RUN}.txt`
  const message = Buffer.from(
    [
      'From: Dunmere Pryce <dunmere@pryce.example>',
      'To: Priya Nair <priya@example.test>',
      `Subject: With an attachment ${RUN}`,
      'Date: Tue, 03 Nov 2026 11:00:00 +0000',
      `Message-ID: <links-${RUN}@pryce.example>`,
      'MIME-Version: 1.0',
      `Content-Type: multipart/mixed; boundary="links-${RUN}"`,
      '',
      `--links-${RUN}`,
      'Content-Type: text/plain; charset="utf-8"',
      '',
      `See the attachment, ${RUN}.`,
      `--links-${RUN}`,
      `Content-Type: text/plain; charset="utf-8"; name="${ATTACHED}"`,
      `Content-Disposition: attachment; filename="${ATTACHED}"`,
      '',
      `The attachment of ${RUN}`,
      `--links-${RUN}--`,
      '',
    ].join('\r\n'),
    'utf-8',
  )
  const file = { name: `With an attachment ${RUN}.eml`, mimeType: 'message/rfc822', buffer: message }
  // The attachment's index, as the Save window takes it from inspectEmail
  const inspected = await call<{ attachments: { index: number; name: string }[] }>(
    api!.post('/api/v1/emails/inspect', { ...authorized(token), multipart: { file } }),
    'the email inspected',
  )
  const index = inspected.attachments.find((one) => one.name === ATTACHED)?.index
  expect(index, `${ATTACHED} among the email's attachments`).toBeDefined()
  const filed = await call<{ email: { docNumber: number; name: string }; attachments: { docNumber: number; name: string }[] }>(
    api!.post('/api/v1/emails', {
      ...authorized(token),
      multipart: {
        email: { name: 'email.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ folderId: documentsFolder, attachments: [index] })) },
        file,
      },
    }),
    'the email filed with its attachment',
  )
  const mail = filed.email
  const attached = filed.attachments[0]!
  expect(attached.name).toBe(ATTACHED)

  await page.goto('/signin/')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  await page.goto(`/app/doc/${mail.docNumber}`)
  const details = page.getByRole('region', { name: 'Details' })
  const fromEmail = details.getByRole('group', { name: 'Links (1)' })
  await expect(fromEmail.getByText(`# ${attached.docNumber} · Attachment`)).toBeVisible()
  // webuser may change the email, so each link can be removed
  await expect(fromEmail.getByRole('button', { name: `Remove link to ${ATTACHED} (# ${attached.docNumber})` })).toBeVisible()

  await fromEmail.getByRole('link', { name: ATTACHED }).click()
  await expect(page).toHaveURL(new RegExp(`/app/doc/${attached.docNumber}$`))
  await expect(main(page).getByRole('heading', { level: 1, name: `Document # ${attached.docNumber}` })).toBeVisible()
  const fromAttachment = details.getByRole('group', { name: 'Links (1)' })
  await expect(fromAttachment.getByText(`# ${mail.docNumber} · Attached to`)).toBeVisible()

  await fromAttachment.getByRole('link', { name: mail.name }).click()
  await expect(page).toHaveURL(new RegExp(`/app/doc/${mail.docNumber}$`))
  await expect(details.getByRole('heading', { level: 2, name: mail.name })).toBeVisible()
})
