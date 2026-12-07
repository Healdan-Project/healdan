// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { readFile } from 'node:fs/promises'
import { expect, test, type APIRequestContext, type Page, type Request } from '@playwright/test'
import { PASSWORD, apiContext, authorized, call, deviceToken, downloadBy, escape, escaped, fileDocument, matterFolders, minimalPdf, signIn } from './helpers'

// Working in the User app (M6 spec sections 6.4 to 6.6): Quick Look, reading an email, opening, downloading and checking out;
// filing, organising and the keys have specs of their own. The documents are made here, through the API with a device token, in matter 1.1's
// Documents folder (which the smoke fixture makes), with names that are this run's own, so nothing depends on what an
// earlier step left. Both browser projects run this file against one stack, each with its own run.
const RUN = `wrk${Date.now().toString(36)}`
const PDF_NAME = `Quick Look ${RUN}.pdf`
const SUBJECT = `Quick Look email ${RUN}`
const ATTACHMENT_NAME = `Report ${RUN}.pdf`
// No spaces: WebKit suggests underscores for them
const TEXT_NAME = `Schedule-${RUN}.txt`
// Hosts under .invalid never resolve: the test answers for them, and counts what reaches them
const TRACKER = 'https://tracker.invalid/pixel.gif'
const LINK = `https://link.invalid/report-${RUN}`
// Working with a document: downloaded, checked out and released, and its Comments edited. A text file, so the download's
// bytes can be compared with what was filed
const WORK_NAME = `Working-${RUN}.txt`
const WORK_TEXT = `The text of ${RUN}`
// Checked out and saved to through the API, as the helper does after Open in App, while the page shows it
const RETURN_NAME = `Returning-${RUN}.txt`
// Saved twice, versions 1 and 2, then version 1's file restored as version 3 (user app gaps spec 5)
const RESTORE_NAME = `Restoring-${RUN}.txt`
// Downloaded together as one ZIP (user app gaps spec 8): filed here for that alone, so no other test's change reaches them
const ZIP_NAMES = [`Zipped-one-${RUN}.txt`, `Zipped-two-${RUN}.txt`]

/** An email with an HTML body, a tracking picture and a link, and a PDF attached, as an .eml */
function trackingEmail(): Buffer {
  const pdf = minimalPdf(`Report ${RUN}`).toString('base64').replace(/(.{76})/g, '$1\r\n')
  const lines = [
    'From: Dunmere Pryce <dunmere@pryce.example>',
    'To: Priya Nair <priya@example.test>',
    `Subject: ${SUBJECT}`,
    'Date: Tue, 03 Nov 2026 10:00:00 +0000',
    `Message-ID: <tracker-${RUN}@pryce.example>`,
    'MIME-Version: 1.0',
    'Content-Type: multipart/mixed; boundary="=_mixed"',
    '',
    '--=_mixed',
    'Content-Type: text/html; charset="utf-8"',
    '',
    `<html><body><p style="color: #036">Hello from the run ${RUN}</p><p><a href="${LINK}">Open the report</a></p>`,
    `<img src="${TRACKER}?run=${RUN}" width="40" height="40" alt="Tracking pixel"></body></html>`,
    '',
    '--=_mixed',
    'Content-Type: application/pdf',
    'Content-Transfer-Encoding: base64',
    `Content-Disposition: attachment; filename="${ATTACHMENT_NAME}"`,
    '',
    pdf,
    '',
    '--=_mixed',
    'Content-Type: text/plain; charset="utf-8"',
    `Content-Disposition: attachment; filename="${TEXT_NAME}"`,
    '',
    `The schedule of ${RUN}`,
    '',
    '--=_mixed--',
    '',
  ]
  return Buffer.from(lines.join('\r\n'), 'utf-8')
}

let api: APIRequestContext | undefined
let token = ''
let documentsFolder = 0
let returning = 0

test.beforeAll(async ({ playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  documentsFolder = (await matterFolders(api, token)).documents
  await fileDocument(api, token, documentsFolder, PDF_NAME, 'application/pdf', minimalPdf(`Quick Look ${RUN}`))
  await fileDocument(api, token, documentsFolder, `${SUBJECT}.eml`, 'message/rfc822', trackingEmail())
  await fileDocument(api, token, documentsFolder, WORK_NAME, 'text/plain', Buffer.from(WORK_TEXT))
  for (const name of ZIP_NAMES) await fileDocument(api, token, documentsFolder, name, 'text/plain', Buffer.from(`The text of ${name}`))
  returning = await fileDocument(api, token, documentsFolder, RETURN_NAME, 'text/plain', Buffer.from(`The first text of ${RUN}`))
  const restoring = await fileDocument(api, token, documentsFolder, RESTORE_NAME, 'text/plain', Buffer.from(`Version 1 of ${RUN}`))
  await call(
    api.post(`/api/v1/documents/${restoring}/versions`, {
      ...authorized(token),
      multipart: {
        version: { name: 'version.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ kind: 'version', name: RESTORE_NAME })) },
        file: { name: RESTORE_NAME, mimeType: 'text/plain', buffer: Buffer.from(`Version 2 of ${RUN}`) },
      },
    }),
    'saving the document to restore as version 2',
  )
})

test.afterAll(async () => {
  // beforeAll may have failed before there was anything to clean up
  if (!api) return
  // Released however the test that holds it ended, before its device's token goes; already free, it answers a problem
  if (token && returning) await api.delete(`/api/v1/documents/${returning}/checkout`, authorized(token))
  if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
  await api.dispose()
})

const main = (page: Page) => page.getByRole('main')
// Newest first: the folder lists a page of 100 at a time, and earlier smoke steps and runs filed documents into it, so by
// title a document just filed may not be in the first page
const folderPath = () => `/app/folders/${documentsFolder}?sort=edited&order=desc`

test('Quick Look draws a PDF under the page policy with no violation, and Esc gives the focus back to the row', async ({ page }) => {
  // The page's policy (AppServlet) allows no eval, no WebAssembly and no inline script or style, which PDF.js must run
  // without: any violation is reported to the page, and logged to its console.
  const logged: string[] = []
  page.on('console', (message) => logged.push(message.text()))
  page.on('pageerror', (error) => logged.push(error.message))
  await page.addInitScript(() => {
    const seen: string[] = []
    ;(window as unknown as { violations: string[] }).violations = seen
    document.addEventListener('securitypolicyviolation', (event) => seen.push(`${event.violatedDirective} ${event.blockedURI}`))
  })

  await page.goto('/signin/')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  // A fresh load of the folder, so the listener above is on the page that previews
  await page.goto(folderPath())
  const row = main(page).getByRole('row', { name: new RegExp(PDF_NAME.replace('.', '\\.')) })
  await expect(row).toBeVisible()

  // A click selects the row and leaves the focus on it; Space opens Quick Look, as Finder's does
  await row.getByRole('rowheader').click()
  await page.keyboard.press('Space')
  const dialog = page.getByRole('dialog', { name: `Quick Look: ${PDF_NAME}` })
  await expect(dialog).toBeVisible()
  await expect(dialog.getByText('Page 1 of 1')).toBeVisible()

  // The page is drawn: the canvas holds dark pixels where the text is, on PDF.js's white
  const canvas = dialog.getByRole('img', { name: 'Page 1' })
  await expect
    .poll(() =>
      canvas.evaluate((element) => {
        const target = element as HTMLCanvasElement
        const context = target.getContext('2d')
        if (!context || target.width === 0) return false
        const pixels = context.getImageData(0, 0, target.width, target.height).data
        for (let i = 0; i < pixels.length; i += 4) if ((pixels[i] ?? 255) < 128) return true
        return false
      }),
    )
    .toBe(true)

  expect(await page.evaluate(() => (window as unknown as { violations: string[] }).violations)).toEqual([])
  // CE's own policy header (security.csp) also logs that part of it is ignored, "invalid source http://server:port/",
  // which is CE's and not a violation of anything the page does; it's matched by neither check below (a follow-up to fix
  // it in CE's default policy is on the ledger).
  expect(logged.filter((text) => /^refused to|violates the following content security policy/i.test(text))).toEqual([])
  // PDF.js logs "Warning: …" and falls back when a standard font, a CMap or a decoder it asked for can't be fetched, which
  // the dark pixels above would not notice: this is the proof that its data files load under the policy
  expect(logged.filter((text) => /^warning: /i.test(text))).toEqual([])

  await page.keyboard.press('Escape')
  await expect(dialog).toBeHidden()
  await expect.poll(() => row.evaluate((element) => element.contains(document.activeElement))).toBe(true)
})

test('Quick Look shows an email as a message, with the sender\'s picture blocked until Show Pictures and its links in a new window', async ({ page }) => {
  // What reaches the hosts of the email: a tracker that learns the email was opened is the failure
  const trackers: string[] = []
  const links: string[] = []
  await page.context().route(/\.invalid\//, (route) => {
    const url = route.request().url()
    if (url.startsWith('https://tracker.invalid/')) {
      trackers.push(url)
      return route.fulfill({ status: 200, contentType: 'image/gif', body: Buffer.from('R0lGODlhAQABAAAAACw=', 'base64') })
    }
    links.push(url)
    return route.fulfill({ status: 200, contentType: 'text/html', body: '<title>Reached</title>' })
  })

  await page.goto('/signin/')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  await page.goto(folderPath())
  const row = main(page).getByRole('row', { name: new RegExp(SUBJECT) })
  await expect(row).toBeVisible()
  await row.getByRole('rowheader').click()
  await page.keyboard.press('Space')

  const dialog = page.getByRole('dialog', { name: new RegExp(`^Quick Look: .*${SUBJECT}`) })
  await expect(dialog).toBeVisible()
  await expect(dialog.getByRole('heading', { name: SUBJECT })).toBeVisible()
  await expect(dialog.getByText('Dunmere Pryce <dunmere@pryce.example>')).toBeVisible()
  await expect(dialog.getByText('Priya Nair <priya@example.test>')).toBeVisible()

  // The body renders in its frame, with no picture from the internet asked for yet
  const body = dialog.frameLocator('iframe[title="Message Body"]')
  await expect(body.getByText(`Hello from the run ${RUN}`)).toBeVisible()
  // The sender's own styles apply under the page's policy (style-src 'unsafe-inline')
  await expect(body.getByText(`Hello from the run ${RUN}`)).toHaveCSS('color', 'rgb(0, 51, 102)')
  // The frame has drawn its body, pictures and all that it would load; the route that answers for the tracker counts any ask
  expect(trackers).toEqual([])
  await expect(dialog.getByText('Pictures from the internet are blocked.')).toBeVisible()

  // Show Pictures reloads it with them, and only then does the tracker hear
  await dialog.getByRole('button', { name: 'Show Pictures' }).click()
  await expect(body.getByText(`Hello from the run ${RUN}`)).toBeVisible()
  await expect.poll(() => trackers.length).toBeGreaterThan(0)
  expect(trackers.every((url) => url.startsWith(`${TRACKER}?run=${RUN}`))).toBe(true)

  // The link opens a page of its own, which can't reach back to the email
  const [popup] = await Promise.all([page.waitForEvent('popup'), body.getByRole('link', { name: 'Open the report' }).click()])
  await expect(popup).toHaveURL(LINK)
  expect(await popup.evaluate(() => window.opener)).toBeNull()
  expect(links).toContain(LINK)
  await popup.close()

  // A chip that isn't a PDF or a picture downloads, through the web session as a navigation, under its own name, which the
  // server gives it with the file (a refusal would be no download)
  const download = await downloadBy(page, () => dialog.getByRole('button', { name: `Download ${TEXT_NAME}` }).click())
  expect(download.suggestedFilename()).toBe(TEXT_NAME)

  // The attachment is a chip: Save to Matter files it as a document of its own, whose # the chip then shows
  await expect(dialog.getByRole('button', { name: `Preview ${ATTACHMENT_NAME}` })).toBeVisible()
  await dialog.getByRole('button', { name: `Save to Matter: ${ATTACHMENT_NAME}` }).click()
  await expect(dialog.getByText(/^Saved as # \d+$/)).toBeVisible()
  await expect(dialog.getByRole('button', { name: `Save to Matter: ${ATTACHMENT_NAME}` })).toBeHidden()
})

/** Signs in, opens the folder and selects a document (the working one unless named), whose details then show */
async function selectWorkingDocument(page: Page, name = WORK_NAME) {
  await page.goto('/signin/')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  await page.goto(folderPath())
  const row = main(page).getByRole('row', { name: escape(name) })
  await expect(row).toBeVisible()
  await row.getByRole('rowheader').click()
  const details = page.getByRole('region', { name: 'Details' })
  await expect(details.getByRole('heading', { name })).toBeVisible()
  return details
}

test('Download saves the file as a plain navigation, under the document\'s name', async ({ page }, testInfo) => {
  const details = await selectWorkingDocument(page)
  // The web session carries the navigation, a hidden frame's: no script reads the bytes, and the browser's own download shows.
  // The server names the file, and its answer is the file's (downloadBy), which a refusal saved under the name wouldn't be
  const download = await downloadBy(page, () => details.getByRole('button', { name: 'Download', exact: true }).click())
  expect(download.suggestedFilename()).toBe(WORK_NAME)
  const saved = testInfo.outputPath(WORK_NAME)
  await download.saveAs(saved)
  expect(await readFile(saved, 'utf8')).toBe(WORK_TEXT)
})

test('A download the server refuses says why, and saves no file', async ({ page }) => {
  const details = await selectWorkingDocument(page)
  // The server's refusal while a file's storage can't be reached, which only comes after the click: a problem, which is a page
  // and no file. The test answers for the server, as a stack whose storage is down serves no other test
  const problem = { type: 'https://healdan.com/problems/storage-unreachable', title: 'Storage unreachable', status: 503, code: 'storage-unreachable', detail: 'The file is unavailable for now.' }
  await page.route(/\/api\/v1\/documents\/\d+\/content$/, (route) => route.fulfill({ status: 503, contentType: 'application/problem+json', body: JSON.stringify(problem) }))
  let downloads = 0
  page.on('download', () => downloads++)
  await details.getByRole('button', { name: 'Download', exact: true }).click()
  // The message is the catalogue's for the problem's code, never the server's own words
  await expect(page.getByText('Files are unavailable for now. Try again in a few minutes.')).toBeVisible()
  await expect(page.getByText(problem.detail)).toHaveCount(0)
  expect(downloads).toBe(0)
  // The app is still there, on the document
  await expect(details.getByRole('heading', { name: WORK_NAME })).toBeVisible()
})

test('A download after the session has ended saves no file, and shows the signed-out page', async ({ page }) => {
  const details = await selectWorkingDocument(page)
  // The session ends under the page, as a timeout would end it. The page asks the API nothing more, so only the download learns
  await page.evaluate(() => fetch('/api/v1/session', { method: 'DELETE', headers: { 'X-Healdan-Client': 'web' } }))
  let downloads = 0
  page.on('download', () => downloads++)
  // The refusal is the server's own this time: the 401 that WebKit once saved under the document's name
  const [answer] = await Promise.all([
    page.waitForResponse((response) => /\/api\/v1\/documents\/\d+\/content$/.test(response.url())),
    details.getByRole('button', { name: 'Download', exact: true }).click(),
  ])
  expect(answer.status()).toBe(401)
  await expect(page.getByRole('heading', { level: 1, name: "You've been signed out." })).toBeVisible()
  expect(downloads).toBe(0)
})

test('Check Out holds the document for you, and Release… lets it go after its warning', async ({ page }) => {
  const details = await selectWorkingDocument(page)
  await details.getByRole('button', { name: 'Check Out' }).click()
  // The hold's own section, above the tabs: who has it and since when; the web page's check-out is on no computer. Its
  // buttons are inside it, as they act on what it shows (#345)
  const info = details.getByRole('group', { name: 'Check-Out Info' })
  await expect(info).toBeVisible()
  await expect(info.getByRole('definition').first()).toHaveText(/\(You\)$/)
  await expect(info.getByText('Computer', { exact: true })).toHaveCount(0)
  await expect(details.getByRole('button', { name: 'Check Out' })).toBeHidden()
  await expect(info.getByRole('button', { name: 'Check In', exact: true })).toBeVisible()

  // Every release warns first that changes to the copy not checked in are lost (#345); Cancel keeps the check-out
  const release = info.getByRole('button', { name: 'Release…', exact: true })
  const warning = page.getByRole('alertdialog', { name: `Release ${WORK_NAME}?`, exact: true })
  await release.click()
  await expect(warning.getByText("Changes to your copy that you haven't checked in to Healdan will be lost.", { exact: true })).toBeVisible()
  await expect(warning.getByRole('button', { name: 'Cancel', exact: true })).toBeFocused()
  await warning.getByRole('button', { name: 'Cancel', exact: true }).click()
  await expect(warning).toBeHidden()
  await expect(info).toBeVisible()

  await release.click()
  await warning.getByRole('button', { name: 'Release Document', exact: true }).click()
  await expect(info).toBeHidden()
  await expect(details.getByRole('button', { name: 'Check Out' })).toBeVisible()
})

test('Edit Properties changes a property in place, and the new value is there when it is edited again', async ({ page }) => {
  const details = await selectWorkingDocument(page)
  await details.getByRole('button', { name: 'Edit Properties' }).click()
  const comments = details.getByRole('textbox', { name: 'Comments' })
  await comments.fill(`Chase on Monday ${RUN}`)
  await details.getByRole('button', { name: 'Save' }).click()
  await expect(details.getByRole('button', { name: 'Save' })).toBeHidden()

  await details.getByRole('button', { name: 'Edit Properties' }).click()
  await expect(details.getByRole('textbox', { name: 'Comments' })).toHaveValue(`Chase on Monday ${RUN}`)
  await details.getByRole('button', { name: 'Cancel' }).click()
  await expect(details.getByRole('textbox', { name: 'Comments' })).toBeHidden()
})

// Row 7 of M6's walkthrough (spec 10.2): Open in App hands the document to the helper, which checks it out on its computer
// and saves to it from Excel, while the browser's window stays on screen behind Excel's. Coming back to it fires the
// window's focus, not visibilitychange, and what was asked a moment before is under 30 seconds old: the page asks again
// all the same. The browser here never leaves its window, so the test fires the focus the return would.
test('Coming back to the window shows a check-out and a save made on a computer, as the helper makes them', async ({ page }) => {
  // The details draw from the row while the document's own answer comes, and a return while an answer is on its way is met
  // by that answer, from before the change: each change through the API waits until the page has every answer it asked for
  const asking = new Set<Request>()
  page.on('request', (request) => {
    if (request.resourceType() === 'fetch') asking.add(request)
  })
  const answered = (request: Request) => void asking.delete(request)
  page.on('requestfinished', answered)
  page.on('requestfailed', answered)
  const settled = () => expect.poll(() => asking.size).toBe(0)

  const details = await selectWorkingDocument(page, RETURN_NAME)
  const meta = (version: string) => details.getByText(new RegExp(`^# ${returning} · Version ${escaped(version)} · `))
  // Check-Out Info names the computer, the token's name, for the person who holds it
  const held = details.getByRole('group', { name: 'Check-Out Info' }).getByText(`e2e ${RUN}`, { exact: true })
  // The row's marker says who has it, and nothing more
  const marker = main(page).getByRole('row', { name: escape(RETURN_NAME) }).getByRole('img', { name: 'Checked out by you', exact: true })
  const comeBack = () => page.evaluate(() => void window.dispatchEvent(new Event('focus')))
  await expect(meta('1')).toBeVisible()
  await expect(details.getByRole('button', { name: 'Check Out' })).toBeVisible()
  await expect(marker).toHaveCount(0)

  // The helper's check-out, held on its device, which the page isn't told of
  await settled()
  await call(api!.post(`/api/v1/documents/${returning}/checkout`, { ...authorized(token), data: {} }), 'checking out on the device')
  await comeBack()
  await expect(held).toBeVisible()
  await expect(details.getByRole('button', { name: 'Check Out' })).toBeHidden()
  await expect(marker).toBeVisible()

  // Excel's save while editing: the next snapshot, still checked out on the device
  await settled()
  const version = { kind: 'snapshot', name: RETURN_NAME, keepCheckedOut: true, ifHeld: true }
  await call(
    api!.post(`/api/v1/documents/${returning}/versions`, {
      ...authorized(token),
      multipart: {
        version: { name: 'version.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(version)) },
        file: { name: RETURN_NAME, mimeType: 'text/plain', buffer: Buffer.from(`The second text of ${RUN}`) },
      },
    }),
    'saving on the device',
  )
  await comeBack()
  await expect(meta('1.1')).toBeVisible()
  await details.getByRole('tab', { name: /^Versions/ }).click()
  // Version 1's row shows its newest snapshot (#303)
  await expect(details.getByRole('listitem').filter({ hasText: /^Version 1/ }).filter({ hasText: 'Latest 1.1' })).toBeVisible()
  await expect(held).toBeVisible()
  await expect(marker).toBeVisible()
})

test("Restore brings an earlier version's file back as a new version at the top, after asking", async ({ page }) => {
  const details = await selectWorkingDocument(page, RESTORE_NAME)
  await details.getByRole('tab', { name: /^Versions/ }).click()
  const version = (name: string) => details.getByRole('listitem').filter({ has: page.getByText(name, { exact: true }) })
  await expect(version('Version 2')).toBeVisible()
  // The current version offers no Restore; the earlier one does, beside its Preview and Download
  await expect(version('Version 2').getByRole('button', { name: /^Restore/ })).toHaveCount(0)

  await version('Version 1').getByRole('button', { name: 'Restore Version 1', exact: true }).click()
  const question = page.getByRole('dialog', { name: 'Restore Version 1?', exact: true })
  await expect(question.getByText(/becomes Version 3\. The other versions stay as they are\.$/)).toBeVisible()
  await question.getByRole('button', { name: 'Restore', exact: true }).click()

  await expect(question).toBeHidden()
  await expect(page.getByText('Restored Version 1 as Version 3', { exact: true })).toBeVisible()
  // The new version is the current one, with the server's comment
  const restored = version('Version 3')
  await expect(restored.getByText('Current', { exact: true })).toBeVisible()
  await expect(restored.getByText('Restored from Version 1', { exact: true })).toBeVisible()
  await expect(details.getByText(new RegExp(`^# \\d+ · Version 3 · `))).toBeVisible()
})

test('Download as ZIP saves two selected documents as one archive, Documents.zip, through the same frame', async ({ page }, testInfo) => {
  const [first, second] = ZIP_NAMES as [string, string]
  await selectWorkingDocument(page, first)
  await main(page).getByRole('row', { name: escape(second) }).getByRole('rowheader').click({ modifiers: ['ControlOrMeta'] })
  // With two selected, the toolbar's Download icon is Download as ZIP: the app asks for the plan, then starts the archive, whose
  // answer must be the server's 200 (downloadBy), named by the server
  const button = main(page).getByRole('toolbar', { name: 'Folder Actions' }).getByRole('button', { name: 'Download as ZIP', exact: true })
  // The toast, from the plan's numbers, goes after 5 seconds, so it's looked for as soon as the button is pressed
  const told = page.getByText('Downloaded Documents.zip: 2 documents', { exact: true })
  const download = await downloadBy(page, () => button.click().then(() => expect(told).toBeVisible()), { type: /^application\/zip/ })
  expect(download.suggestedFilename()).toBe('Documents.zip')
  // Both are in it, at the archive's top: a ZIP keeps each entry's name as it is, so the bytes hold both names
  const saved = testInfo.outputPath('Documents.zip')
  await download.saveAs(saved)
  const archive = await readFile(saved)
  expect(archive.subarray(0, 2).toString('latin1')).toBe('PK')
  for (const name of ZIP_NAMES) expect(archive.includes(Buffer.from(name)), `${name} in the archive`).toBe(true)
})
