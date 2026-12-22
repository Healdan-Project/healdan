// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { expectNoViolations } from './axe'
import { PASSWORD, USERNAME, apiContext, authorized, call, deviceToken, escape, expectListUnder, fileDocument, matterFolders, minimalPdf, openThePasswordForm, secondMatterFolders, signIn, specsFolder } from './helpers'

// Signed-in Devices fits its dialog: nothing scrolls sideways, every Revoke is inside the dialog, and at 1280 a device's name
// takes no more than two lines (the dialog is as wide as its table needs; at 768 a name may wrap between words further)
async function expectDevicesFit(dialog: Locator, width: number) {
  const fit = await dialog.evaluate((box) => {
    const edge = box.getBoundingClientRect()
    const area = box.querySelector('table')!.parentElement!
    const range = document.createRange()
    range.selectNodeContents(box.querySelector('tbody th')!)
    return {
      sideways: area.scrollWidth > area.clientWidth,
      outside: [...box.querySelectorAll('[data-revoke]')].filter((one) => {
        const at = one.getBoundingClientRect()
        return at.left < edge.left || at.right > edge.right
      }).length,
      // The name's own line boxes, not the cell's height, which holds padding, a border and the row the Revoke button sets
      lines: new Set([...range.getClientRects()].map((one) => Math.round(one.top))).size,
    }
  })
  expect(fit.sideways, `the table scrolls sideways at ${width}`).toBe(false)
  expect(fit.outside, `Revoke buttons outside the dialog at ${width}`).toBe(0)
  if (width >= 1280) expect(fit.lines, 'a name takes at most two lines').toBeLessThanOrEqual(2)
}

// An axe pass on each main view of the User app (M6 spec sections 5 and 15.1), in the light theme and in the dark one, which
// Playwright's `colorScheme` switches as the system's setting would. A real browser draws the page, so this is where colour
// contrast is checked (the Vitest checks run in jsdom, which has no colours). The documents are this run's own, in a folder
// of its own inside E2E, a folder of matter 1.1's Documents folder (which the smoke fixture makes) that the specs which make
// folders share.

const RUN = `a11y${Date.now().toString(36)}`
const PDF = `Accessible ${RUN}.pdf`
const TEXT = `Plain ${RUN}.txt`
const SUBJECT = `Accessible email ${RUN}`
const WORK = `Access ${RUN}`
// The folders and the Trash are checked from a folder of their own, so the list above holds nothing of them
const TRASH_HOME = `Access Trash ${RUN}`
const TRASH_DOCUMENT = `Trashed ${RUN}.txt`
// Checked out through the API, so a held row, with its marker, is on screen while axe looks
const HELD = `Held ${RUN}.txt`

function email(): Buffer {
  return Buffer.from(
    [
      'From: Dunmere Pryce <dunmere@pryce.example>',
      'To: Priya Nair <priya@example.test>',
      `Subject: ${SUBJECT}`,
      'Date: Tue, 03 Nov 2026 10:00:00 +0000',
      `Message-ID: <a11y-${RUN}@pryce.example>`,
      'MIME-Version: 1.0',
      'Content-Type: text/html; charset="utf-8"',
      '',
      `<html><body><p>Hello from the run ${RUN}</p></body></html>`,
      '',
    ].join('\r\n'),
    'utf-8',
  )
}

let api: APIRequestContext | undefined
let token = ''
let workFolder = 0
let matterFolder = 0
let pdfNumber = 0
let emailNumber = 0
let heldNumber = 0
let trashHome = 0
let secondMatterFolder = 0

test.beforeAll(async ({ playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  const where = await matterFolders(api, token)
  matterFolder = where.matter
  const made = await api.post('/api/v1/folders', { ...authorized(token), data: { parentId: await specsFolder(api, token, where.documents), name: WORK } })
  expect(made.ok(), 'making the folder').toBe(true)
  workFolder = ((await made.json()) as { id: number }).id
  pdfNumber = await fileDocument(api, token, workFolder, PDF, 'application/pdf', minimalPdf(`Accessible ${RUN}`))
  await fileDocument(api, token, workFolder, TEXT, 'text/plain', Buffer.from(`plain ${RUN}`))
  emailNumber = await fileDocument(api, token, workFolder, `${SUBJECT}.eml`, 'message/rfc822', email())
  heldNumber = await fileDocument(api, token, workFolder, HELD, 'text/plain', Buffer.from(`held ${RUN}`))
  // A second save, so the Versions tab has version 1 with 1.0 folded under 1.1, whose disclosure axe checks too (#303)
  await call(
    api.post(`/api/v1/documents/${heldNumber}/versions`, {
      ...authorized(token),
      multipart: {
        version: { name: 'version.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify({ kind: 'snapshot' })) },
        file: { name: HELD, mimeType: 'text/plain', buffer: Buffer.from(`held again ${RUN}`) },
      },
    }),
    'saving the held document again',
  )
  await call(api.post(`/api/v1/documents/${heldNumber}/checkout`, { ...authorized(token), data: {} }), 'checking the held document out')
  const home = await call<{ id: number }>(api.post('/api/v1/folders', { ...authorized(token), data: { parentId: await specsFolder(api, token, where.documents), name: TRASH_HOME } }), 'making the Trash folder')
  trashHome = home.id
  // Matter 1.4, which the move picker offers from My Matters, for the question before a folder leaves its matter
  secondMatterFolder = (await secondMatterFolders(api, token)).matter
  await call(api.put(`/api/v1/me/matters/${secondMatterFolder}`, authorized(token)), 'adding matter 1.4 to My Matters')
})

test.afterAll(async () => {
  if (!api) return
  // Released before its device's token goes, so no run leaves a row held that nobody can release from the app
  if (token && heldNumber) await api.delete(`/api/v1/documents/${heldNumber}/checkout`, authorized(token))
  if (token && secondMatterFolder) await api.delete(`/api/v1/me/matters/${secondMatterFolder}`, authorized(token))
  if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
  await api.dispose()
})

for (const scheme of ['light', 'dark'] as const) {
  test.describe(`in the ${scheme} theme`, () => {
    // One sign-in per theme, and each test goes on from the same page
    test.describe.configure({ mode: 'serial' })
    let context: BrowserContext | undefined
    let page: Page
    // A device for the Revoke question to be about: its name is neutral, and the spec revokes it
    const device = `Spec device ${RUN} ${scheme}`

    test.beforeAll(async ({ browser }, testInfo) => {
      await call(api!.post('/api/v1/auth/tokens', { data: { username: USERNAME, password: PASSWORD, name: device, device: { id: `e2e-device-${RUN}-${scheme}` } } }), 'a device to revoke')
      context = await browser.newContext({ ...testInfo.project.use, colorScheme: scheme })
      page = await context.newPage()
      await page.goto('/signin/')
      await signIn(page)
      await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
    })

    test.afterAll(async () => {
      await context?.close()
    })

    const main = () => page.getByRole('main')
    const check = (what: string, within?: string) => expectNoViolations(page, `${what} (${scheme})`, within)

    test('the page really is in the theme', async () => {
      expect(await page.evaluate(() => matchMedia('(prefers-color-scheme: dark)').matches)).toBe(scheme === 'dark')
      // The window's own surface, from the same custom property in either theme
      const background = await page.evaluate(() => getComputedStyle(document.body).backgroundColor)
      expect(background).toBe(scheme === 'dark' ? 'rgb(30, 30, 30)' : 'rgb(255, 255, 255)')
    })

    test('Recent: Documents, Emails, Folders and Clients', async () => {
      await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
      await check('Recent Documents')
      for (const [path, heading] of [
        ['emails', 'Recent Emails'],
        ['folders', 'Recent Folders'],
        ['clients', 'Recent Clients'],
      ] as const) {
        await page.goto(`/app/recent/${path}`)
        await expect(page.getByRole('heading', { name: heading })).toBeVisible()
        await check(heading)
      }
    })

    test("a client's page, with its matters", async () => {
      await page.goto('/app/clients/1')
      await expect(main().getByRole('heading', { level: 1, name: 'Smoke Client' })).toBeVisible()
      await expect(main().getByRole('row', { name: /1\.1 – Smoke Matter/ })).toBeVisible()
      await check("a client's page")
    })

    test('Checked Out to Me, with a document held on a computer, and the warning before releasing it', async () => {
      await page.goto('/app/checked-out')
      await expect(main().getByRole('heading', { level: 1, name: 'Checked Out to Me' })).toBeVisible()
      // The held document is on this run's device token, so its Computer cell is the token's name, with the entry's count beside it
      const row = main().getByRole('row', { name: escape(HELD) })
      await expect(row).toBeVisible()
      await expect(page.getByRole('navigation', { name: 'Navigation' }).getByRole('link', { name: /^Checked Out to Me, \d+ documents?$/ })).toBeVisible()
      await check('Checked Out to Me')
      // The warning, its red box and its red button, whose text axe checks for contrast in each theme; Cancel, which has the
      // focus, releases nothing, and the spec's afterAll releases it
      await row.getByRole('rowheader').click()
      await main().getByRole('toolbar', { name: 'Checked Out Actions' }).getByRole('button', { name: 'Release…', exact: true }).click()
      const warning = page.getByRole('alertdialog', { name: `Release ${HELD} from e2e ${RUN}?`, exact: true })
      await expect(warning).toBeVisible()
      await expect(warning.getByRole('button', { name: 'Cancel' })).toBeFocused()
      await check('the warning before a release')
      await page.keyboard.press('Escape')
      await expect(warning).toBeHidden()
      await expect(row).toBeVisible()
    })

    test("a matter's top level, with its folders", async () => {
      await page.goto(`/app/folders/${matterFolder}`)
      await expect(main().getByRole('heading', { level: 1 })).toContainText('Smoke Matter')
      await check("the matter's top level")
    })

    test('a folder, with a document selected and its details shown', async () => {
      await page.goto(`/app/folders/${workFolder}?sort=title&order=asc`)
      const row = main().getByRole('row', { name: new RegExp(TEXT.replace('.', '\\.')) })
      await expect(row).toBeVisible()
      // The held row's marker is on screen for axe, and the row keeps the list's height
      const heldRow = main().getByRole('row', { name: escape(HELD) })
      await expect(heldRow.getByRole('img', { name: 'Checked out by you', exact: true })).toBeVisible()
      const rowHeights = await Promise.all([row, heldRow].map(async (one) => Math.round((await one.boundingBox())!.height)))
      expect(rowHeights, 'a free row and a held row').toEqual([34, 34])
      await check('a folder')
      await row.getByRole('rowheader').click()
      await expect(page.getByRole('region', { name: 'Details' }).getByRole('heading', { name: TEXT })).toBeVisible()
      await check('the details')
      // Every toolbar button is one height: a label never wraps, and a bar too narrow for its buttons wraps them whole
      const heights = await page.getByRole('toolbar').first().getByRole('button').evaluateAll((buttons) => buttons.map((one) => Math.round(one.getBoundingClientRect().height)))
      expect(new Set(heights).size, `toolbar buttons' heights ${heights.join(', ')}`).toBe(1)
      // The form that edits the properties
      await page.getByRole('region', { name: 'Details' }).getByRole('button', { name: 'Edit Properties' }).click()
      await expect(page.getByRole('region', { name: 'Details' }).getByRole('button', { name: 'Save' })).toBeVisible()
      await check('the properties form')
      // Author's list of people open, with the whole page around it: the list comes right after the field, in the form, and
      // the page stays shown to a screen reader (@healdan/ui's PickField), so nothing hidden holds a link (aria-hidden-focus).
      // Author holds the filer, whom the list offers at once whatever is typed, so it's emptied first (Tab leaves it empty):
      // the list then opens only once the people found for "a" come (OpensWhenOptionsCome), and axe looks at them as they are
      const editing = page.getByRole('region', { name: 'Details' })
      const author = editing.getByRole('combobox', { name: 'Author', exact: true })
      await author.fill('')
      await page.keyboard.press('Tab')
      await expect(author).toHaveValue('')
      await author.fill('a')
      await expect(editing.getByRole('listbox').getByRole('option').first()).toBeVisible()
      await check("the properties form with Author's list open")
      // With someone picked, Esc closes the list and only the list: React Aria passes that Esc on, and PickField takes it, so
      // the form's own Esc, which cancels the form, leaves it alone
      await page.keyboard.press('ArrowDown')
      await page.keyboard.press('Enter')
      await expect(editing.getByRole('listbox')).toBeHidden()
      await author.fill('a')
      await expect(editing.getByRole('listbox')).toBeVisible()
      await page.keyboard.press('Escape')
      await expect(editing.getByRole('listbox')).toBeHidden()
      await expect(editing.getByRole('button', { name: 'Save' })).toBeVisible()
      await editing.getByRole('button', { name: 'Cancel' }).click()
      // A held document's Check-Out Info, a shaded box above the tabs, whose text axe checks for contrast in each theme
      const details = page.getByRole('region', { name: 'Details' })
      await heldRow.getByRole('rowheader').click()
      await expect(details.getByRole('group', { name: 'Check-Out Info' })).toBeVisible()
      await check('the details of a held document')
      // The Versions tab, then back to Properties, where the later tests expect the details to be
      await details.getByRole('tab', { name: /^Versions/ }).click()
      await expect(details.getByRole('listitem').first()).toBeVisible()
      await check('the Versions tab')
      // Version 1 opened, with 1.0 under it
      await details.getByRole('button', { name: '1 Earlier in Version 1', exact: true }).click()
      await expect(details.getByRole('button', { name: 'Preview Version 1', exact: true })).toBeVisible()
      await check('the Versions tab with a version opened')
      await details.getByRole('tab', { name: 'Properties' }).click()
    })

    test("a heading's menu, the Columns panel, and the Columns button drawn as the toolbar's buttons are", async () => {
      await page.goto(`/app/folders/${workFolder}?sort=title&order=asc`)
      // A document selected, so the toolbar's More acts on it
      await main().getByRole('row', { name: escape(TEXT) }).getByRole('rowheader').click()
      // The Columns button, at the end of the headings, has the face of the toolbar's icon button (More's) in this theme.
      // More ends the toolbar's joined group, whose inner corners are square, so its end corner is the one compared.
      const face = (button: Locator) =>
        button.evaluate((one) => {
          const style = getComputedStyle(one)
          return { background: style.backgroundColor, border: `${style.borderTopWidth} ${style.borderTopStyle} ${style.borderTopColor}`, radius: style.borderTopRightRadius, colour: style.color }
        })
      const columns = main().getByRole('button', { name: 'Columns', exact: true })
      const more = main().getByRole('toolbar').first().getByRole('button', { name: 'More', exact: true })
      await expect(more).toBeEnabled()
      expect(await face(columns), 'the Columns button against More').toEqual(await face(more))
      // The heading's menu, by a right-click on the heading
      await main().getByRole('columnheader', { name: 'Doc #', exact: true }).click({ button: 'right' })
      const menu = page.getByRole('menu', { name: 'Doc # Column' })
      await expect(menu).toBeVisible()
      await check("a heading's menu")
      await page.keyboard.press('Escape')
      await expect(menu).toBeHidden()
      // The Columns panel, with a column of More Columns shown so both sections have their states
      await columns.click()
      const panel = page.getByRole('dialog', { name: 'Columns' })
      await expect(panel).toBeVisible()
      await panel.getByRole('group', { name: 'More Columns' }).getByText('Client', { exact: true }).click()
      await expect(panel.getByRole('group', { name: 'Shown' }).getByRole('checkbox', { name: 'Client' })).toBeChecked()
      await check('the Columns panel')
      // Put back as it was, for the tests after this one
      await panel.getByRole('button', { name: 'Reset to Default' }).click()
      await page.keyboard.press('Escape')
      await expect(panel).toBeHidden()
      await expect(columns).toBeFocused()
    })

    test('Filters, with one in use', async () => {
      await page.getByRole('button', { name: /^Filters/ }).click()
      const filters = page.getByRole('region', { name: 'Filters' })
      await expect(filters).toBeVisible()
      await check('Filters')
      // The checkbox itself is hidden under its label, as a person would click the words
      // The recount and the list are held while it is looked at: what is busy keeps AA contrast (R79). page.route doesn't
      // touch the page's policy.
      const held: (() => void)[] = []
      // type=other is the first parameter of the recount (`?type=other&facets=...`) and not of the list, so it is looked for
      // right after the `?` as well as after an `&`: a pattern that wanted an `&` before it held only the list, and the
      // recount, which sets Filters' aria-busy, answered at once and was sometimes gone before it was looked for.
      await page.route(new RegExp(`/api/v1/folders/${workFolder}/children\\?(.*&)?type=other(&|$)`), async (route) => {
        await new Promise<void>((resolve) => held.push(resolve))
        await route.continue()
      })
      await filters.getByText(/^Other/).click()
      await expect(main().getByRole('group', { name: 'Filters in Use' })).toBeVisible()
      await expect(filters.locator('[aria-busy="true"]')).toBeVisible()
      await expect.poll(() => held.length).toBeGreaterThan(0)
      // The last answer stays while the new one is asked for: its groups and counts, never zeros
      expect(await filters.locator('[data-count]').allTextContents(), 'counts shown while held').not.toContain('0')
      expect(await filters.locator('[data-count]').count(), 'the last answer stays on screen').toBeGreaterThan(0)
      await check('Filters while the counts are asked for again')
      for (const release of held) release()
      await page.unrouteAll({ behavior: 'wait' })
      await expect(filters.locator('[aria-busy="true"]')).toHaveCount(0)
      await check('Filters in use')
      await main().getByRole('button', { name: 'Clear All' }).click()
    })

    test('the list while it is asked for again in a new order, and the filing tray and form', async () => {
      await page.goto(`/app/folders/${workFolder}?sort=title&order=asc`)
      await expect(main().getByRole('row', { name: new RegExp(TEXT.replace('.', '\\.')) })).toBeVisible()
      const path = new RegExp(`/api/v1/folders/${workFolder}/children\\?.*sort=docNumber`)
      const held: (() => void)[] = []
      await page.route(path, async (route) => {
        await new Promise<void>((resolve) => held.push(resolve))
        await route.continue()
      })
      await main().getByRole('columnheader', { name: /Doc #/ }).click()
      await expect(main().locator('[aria-busy="true"]')).toBeVisible()
      await check('the list while it is asked for again')
      for (const release of held) release()
      await page.unrouteAll({ behavior: 'wait' })
      await expect(main().locator('[aria-busy="true"]')).toHaveCount(0)

      // The tray, with a file just filed
      await page.getByLabel('Choose Files to Upload').setInputFiles({ name: `Tray ${RUN}.txt`, mimeType: 'text/plain', buffer: Buffer.from('tray') })
      const tray = page.getByRole('region', { name: 'Filing' })
      await expect(tray.getByText(/^Filed as # \d+$/)).toBeVisible()
      await check('the filing tray')
      // The form that comes first, with Option (Option-Enter) on Upload
      await main().getByRole('button', { name: 'Upload' }).focus()
      const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.keyboard.press('Alt+Enter')])
      await chooser.setFiles({ name: `Form ${RUN}.txt`, mimeType: 'text/plain', buffer: Buffer.from('form') })
      const form = page.getByRole('dialog', { name: 'File Documents' })
      await expect(form).toBeVisible()
      await check('the File Documents form')
      // Author's list open in the dialog: it is drawn in the dialog, over its fields, and the dialog's other fields stay shown
      // to a screen reader (@healdan/ui's PickField). Author holds the filer, so it's emptied first, as in the properties form,
      // and the list opens once the people come; Escape closes the list and leaves the dialog open
      const formAuthor = form.getByRole('combobox', { name: 'Author', exact: true })
      await formAuthor.fill('')
      await page.keyboard.press('Tab')
      await expect(formAuthor).toHaveValue('')
      await formAuthor.fill('a')
      await expect(form.getByRole('listbox').getByRole('option').first()).toBeVisible()
      await check("the File Documents form with Author's list open")
      await page.keyboard.press('Escape')
      await expect(form.getByRole('listbox')).toBeHidden()
      await expect(form).toBeVisible()
      await page.keyboard.press('Escape')
      await expect(form).toBeHidden()
    })

    test('the rename field, the delete question and the Help menu', async () => {
      await page.goto(`/app/folders/${workFolder}?sort=title&order=asc`)
      const row = main().getByRole('row', { name: new RegExp(TEXT.replace('.', '\\.')) })
      await row.focus()
      await page.keyboard.press('ArrowDown')
      await page.keyboard.press('ArrowUp')
      await page.keyboard.press('F2')
      await expect(page.getByRole('textbox', { name: `New Name of ${TEXT}` })).toBeFocused()
      await check('the rename field')
      await page.keyboard.press('Escape')
      await expect(row).toBeFocused()
      await page.keyboard.press('Delete')
      await expect(page.getByRole('dialog', { name: `Move "${TEXT}" to the Trash?` })).toBeVisible()
      await check('the delete question')
      await page.keyboard.press('Escape')
      await page.getByRole('banner').getByRole('button', { name: 'Help' }).click()
      await expect(page.getByRole('menu')).toBeVisible()
      await check('the Help menu')
      await page.keyboard.press('Escape')
    })

    test('folders and the Trash: the delete question and its toast, the picker and the question before a folder leaves its matter, the Trash and its questions', async () => {
      const trash = async (folderName: string, documentName?: string) => {
        const made = await call<{ id: number }>(api!.post('/api/v1/folders', { ...authorized(token), data: { parentId: trashHome, name: folderName } }), `making ${folderName}`)
        if (documentName) await fileDocument(api!, token, made.id, documentName, 'text/plain', Buffer.from(`trashed ${RUN}`))
        return made.id
      }
      const first = `Delete ${scheme} ${RUN}`
      const second = `Move ${scheme} ${RUN}`
      await trash(first, `${scheme} ${TRASH_DOCUMENT}`)
      await trash(second)
      await page.goto(`/app/folders/${trashHome}?sort=title&order=asc`)
      const row = (folderName: string) => main().getByRole('grid').getByRole('row', { name: escape(folderName) })
      await expect(row(first)).toBeVisible()

      // The question for a folder, with the line of what it holds, then the toast that follows it, with Undo
      await row(first).focus()
      await page.keyboard.press('Delete')
      const question = page.getByRole('dialog', { name: `Move "${first}" to the Trash?` })
      await expect(question.getByText(/1 document/)).toBeVisible()
      await check('the delete question with a folder')
      await page.keyboard.press('Enter')
      await expect(page.getByRole('button', { name: 'Undo' })).toBeVisible()
      await check('the toast with Undo')

      // The picker for a folder, in the folder that holds it: the folder itself greyed out with why, and Move Here greyed out
      // with its reason
      await row(second).getByRole('rowheader').click({ button: 'right' })
      await page.getByRole('menu', { name: `Actions for ${second}` }).getByRole('menuitem', { name: 'Move To…' }).click()
      const picker = page.getByRole('dialog', { name: `Move "${second}"` })
      await picker.getByRole('button', { name: /Smoke Matter/ }).first().click()
      await picker.getByRole('button', { name: /^Documents/ }).click()
      await picker.getByRole('button', { name: /^E2E/ }).click()
      await picker.getByRole('button', { name: escape(TRASH_HOME) }).click()
      await expect(picker.getByRole('heading', { name: `Folders in ${TRASH_HOME}` })).toBeVisible()
      await expect(picker.getByText('The folder itself')).toBeVisible()
      await expect(picker.getByText('Already there')).toBeVisible()
      await check('the Move To… picker with greyed choices')
      // Then out of the matter: the question that asks first
      // Up to the list of matters, a level at a time
      for (let i = 0; i < 6 && !(await picker.getByRole('button', { name: /Second Matter/ }).first().isVisible()); i++) await picker.getByRole('button', { name: /^(Back to|Up One Level)/ }).click()
      await picker.getByRole('button', { name: /Second Matter/ }).first().click()
      await picker.getByRole('button', { name: /^Documents/ }).click()
      await picker.getByRole('button', { name: 'Move Here' }).click()
      const crossing = page.getByRole('dialog', { name: /^Move ".*" into .*Second Matter\?$/ })
      await expect(crossing).toBeVisible()
      await check('the question before a folder leaves its matter')
      await crossing.getByRole('button', { name: 'Cancel' }).click()
      await expect(crossing).toHaveCount(0)

      // The Trash, with what the person deleted, its details, and each question; then emptied
      await page.goto('/app/trash')
      await expect(main().getByRole('heading', { level: 1, name: 'Trash' })).toBeVisible()
      const item = main().getByRole('grid').getByRole('row', { name: escape(first) })
      await expect(item).toBeVisible()
      await check('the Trash')
      await item.getByRole('rowheader').click()
      await expect(page.getByRole('region', { name: 'Details' })).toBeVisible()
      await check('the Trash with an item selected')
      await main().getByRole('toolbar', { name: 'Trash Actions' }).getByRole('button', { name: 'Remove…' }).click()
      const remove = page.getByRole('alertdialog', { name: `Remove "${first}" from the Trash?` })
      await expect(remove.getByText(/An administrator can, for \d+ days?\./)).toBeVisible()
      await check('the Remove question')
      await remove.getByRole('button', { name: 'Cancel' }).click()
      await main().getByRole('toolbar', { name: 'Trash Actions' }).getByRole('button', { name: 'Empty Trash…' }).click()
      const empty = page.getByRole('alertdialog', { name: 'Empty the Trash?' })
      await expect(empty).toBeVisible()
      await check('the Empty Trash question')
      await empty.getByRole('button', { name: 'Empty Trash', exact: true }).click()
      await expect(main().getByText('Nothing in the Trash.')).toBeVisible()
      await check('the empty Trash')
    })

    test('search results for a word, with their Filters', async () => {
      // The Indexer reads new documents a few seconds after they are filed (step 9 makes it fast), so the search is asked again
      // until the document shows
      await expect(async () => {
        await page.goto(`/app/search?scope=documents&q=${encodeURIComponent(RUN)}`)
        await expect(main().getByRole('row', { name: new RegExp(TEXT.replace('.', '\\.')) })).toBeVisible({ timeout: 4_000 })
      }).toPass({ timeout: 80_000, intervals: [1_000, 2_000, 3_000] })
      await check('document search results')
      await page.getByRole('button', { name: /^Filters/ }).click()
      await expect(page.getByRole('region', { name: 'Filters' })).toBeVisible()
      await expect(page.getByRole('region', { name: 'Filters' }).locator('[aria-busy="true"]')).toHaveCount(0)
      await check('document search Filters')
      // With Filters open the list is narrow: Title keeps the room it needs, and any text that doesn't fit ends in an ellipsis
      const cells = await main().getByRole('row').nth(1).evaluate((row) => {
        // The box that draws the ellipsis is the text's own or one around it inside the cell, and a flex box can't draw one
        const endsInEllipsis = (from: Element, cell: Element) => {
          for (let box: Element | null = from; box; box = box === cell ? null : box.parentElement) {
            const style = getComputedStyle(box)
            if (style.textOverflow === 'ellipsis' && style.display !== 'flex' && style.overflow === 'hidden') return true
          }
          return false
        }
        const holders = [...row.querySelectorAll('[role="gridcell"], [role="rowheader"]')].map((cell) => {
          const own = [...cell.querySelectorAll('*')].reverse().find((one) => [...one.childNodes].some((node) => node.nodeType === 3 && node.textContent!.trim())) ?? cell
          return { clipped: own.scrollWidth > own.clientWidth + 1 || cell.scrollWidth > cell.clientWidth + 1, ellipsis: endsInEllipsis(own, cell), title: cell.getAttribute('role') === 'rowheader' ? cell.getBoundingClientRect().width : 0 }
        })
        return { unclipped: holders.filter((one) => one.clipped && !one.ellipsis).length, title: Math.max(...holders.map((one) => one.title)) }
      })
      expect(cells.unclipped, 'cells whose text is cut with no ellipsis').toBe(0)
      expect(cells.title, "the Title column's width").toBeGreaterThanOrEqual(200)
      // The columns' least widths fit the list beside Filters at 1,280, so it doesn't scroll sideways (list columns spec 4.1)
      const sideways = await main().getByRole('grid').evaluate((list) => list.scrollWidth - list.clientWidth)
      expect(sideways, 'how far the list beside Filters scrolls sideways').toBeLessThanOrEqual(1)
    })

    test('search results, in the Matters scope', async () => {
      await page.goto('/app/search?scope=matters&q=Smoke')
      await expect(main().getByRole('grid').getByRole('row').nth(1)).toBeVisible()
      await check('search results')
    })

    test("the search box's suggestions", async () => {
      await page.goto('/app/')
      await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
      const box = page.getByRole('combobox', { name: 'Search' })
      await box.fill('Smoke')
      // The smoke fixture's matter 1.1, under its heading, and the search itself
      const list = page.getByRole('listbox')
      await expect(list.getByRole('option', { name: /Smoke Matter/ }).first()).toBeVisible()
      await expect(list.getByRole('option', { name: 'Search Documents for "Smoke"' })).toBeVisible()
      // The whole page with the list open: the list comes right after the box, in the search landmark, and the page around
      // it stays shown to a screen reader (@healdan/ui's ComboBox), so nothing hidden holds a link (aria-hidden-focus)
      await check("the search box's suggestions")
      // Drawn over the window, under the search field (the scope picker and the box), as wide as it
      await expectListUnder(page.getByRole('banner').getByRole('search'))
      await page.keyboard.press('Escape')
      await expect(list).toBeHidden()
      await box.fill('')
    })

    test("a document's own page", async () => {
      await page.goto(`/app/doc/${pdfNumber}`)
      await expect(main().getByRole('row', { name: new RegExp(PDF.replace('.', '\\.')) })).toBeVisible()
      await check("a document's page")
    })

    test('Quick Look on a PDF, on an email, and the docked reading pane', async () => {
      await page.goto(`/app/folders/${workFolder}?sort=title&order=asc`)
      await main().getByRole('row', { name: new RegExp(PDF.replace('.', '\\.')) }).focus()
      await page.keyboard.press('Space')
      const dialog = page.getByRole('dialog', { name: `Quick Look: ${PDF}` })
      await expect(dialog.getByText('Page 1 of 1')).toBeVisible()
      await check('Quick Look on a PDF')
      await dialog.getByRole('button', { name: 'Open as Reading Pane' }).click()
      await expect(page.getByRole('region', { name: 'Preview' })).toBeVisible()
      await expect(page.getByRole('region', { name: 'Preview' }).getByText('Page 1 of 1')).toBeVisible()
      await check('the reading pane')
      await page.getByRole('button', { name: 'Close Preview' }).click()

      await main().getByRole('row', { name: new RegExp(SUBJECT) }).focus()
      await page.keyboard.press('Space')
      const mail = page.getByRole('dialog', { name: new RegExp(`^Quick Look: .*${SUBJECT}`) })
      await expect(mail.frameLocator('iframe[title="Message Body"]').getByText(`Hello from the run ${RUN}`)).toBeVisible()
      await check('Quick Look on an email')
      await page.keyboard.press('Escape')
      expect(emailNumber).toBeGreaterThan(0)
    })

    test('the dialogs: New Folder, Move To…, Signed-in Devices, and the menus', async () => {
      await page.goto(`/app/folders/${workFolder}?sort=title&order=asc`)
      await main().getByRole('button', { name: 'New Folder' }).click()
      await expect(page.getByRole('dialog', { name: 'New Folder' })).toBeVisible()
      await check('New Folder')
      await page.keyboard.press('Escape')

      const row = main().getByRole('row', { name: escape(TEXT) }).getByRole('rowheader')
      await row.click()
      const preview = main().getByRole('toolbar').getByRole('button', { name: 'Preview', exact: true })
      const previewIcon = await preview.locator('svg').innerHTML()
      await row.click({ button: 'right' })
      const rowMenu = page.getByRole('menu', { name: `Actions for ${TEXT}` })
      const menuIcon = rowMenu.getByRole('menuitem', { name: 'Preview', exact: true }).locator('svg')
      await expect(menuIcon).toHaveAttribute('aria-hidden', 'true')
      expect(await menuIcon.innerHTML()).toBe(previewIcon)
      await check('the document right-click menu')
      await page.keyboard.press('Escape')
      await expect(rowMenu).toBeHidden()

      await main().getByRole('button', { name: 'More', exact: true }).click()
      await expect(page.getByRole('menu')).toBeVisible()
      await check('the More menu')
      await page.getByRole('menuitem', { name: 'Move To…' }).click()
      await expect(page.getByRole('dialog', { name: 'Move 1 Document' })).toBeVisible()
      await check('the Move To… picker')
      // The matter, then its client, with room between them: a button is a flex box, which drops the space of its text
      const apart = await page.getByRole('dialog', { name: 'Move 1 Document' }).locator('[data-client]').first().evaluate((client) => {
        // The text before it is the matter's: the one just ahead that isn't only the space a flex box drops
        let text = client.previousSibling
        while (text && !(text.textContent ?? '').trim()) text = text.previousSibling
        const before = document.createRange()
        before.selectNodeContents(text!)
        const boxes = before.getClientRects()
        return client.getBoundingClientRect().left - boxes[boxes.length - 1]!.right
      })
      expect(apart, 'the client starts clear of its matter').toBeGreaterThanOrEqual(4)
      await page.keyboard.press('Escape')

      // The person's menu is the last menu button of the bar (its name is the person's own)
      await page.getByRole('banner').locator('button[aria-haspopup]').last().click()
      const personMenu = page.getByRole('menu')
      await expect(personMenu).toBeVisible()
      const labelStarts = await personMenu.getByRole('menuitem').evaluateAll((items) => items.map((item) => {
        const label = [...item.childNodes].find((node) => node.nodeType === Node.TEXT_NODE && node.textContent?.trim())!
        const range = document.createRange()
        range.selectNode(label)
        return range.getBoundingClientRect().left
      }))
      expect(new Set(labelStarts).size, 'the person’s name lines up with the actions’ labels').toBe(1)
      await check('the person menu')
      await page.getByRole('menuitem', { name: 'Signed-in Devices' }).click()
      // The dialog is named by its title, which the Revoke question changes: the one dialog on the page is found without it
      const devices = page.getByRole('dialog')
      await expect(page.getByRole('dialog', { name: 'Signed-in Devices' })).toBeVisible()
      await expect(devices.getByRole('table', { name: 'Signed-in Devices' })).toBeVisible()
      await check('Signed-in Devices')
      await expectDevicesFit(devices, 1280)
      // The Revoke question, then its refusal (in the colour of what is wrong), then a revoke that goes through, which gives the
      // focus back to a control of the dialog, as a real WebKit and Chromium do
      await devices.getByRole('button', { name: `Revoke ${device}` }).click()
      await expect(devices.getByRole('heading', { name: `Revoke ${device}?` })).toBeVisible()
      await check('the Revoke question')
      const refuse = (route: { fulfill: (o: object) => Promise<void> }) =>
        route.fulfill({ status: 404, contentType: 'application/problem+json', body: JSON.stringify({ status: 404, code: 'not-found', title: 'Not found', detail: 'x' }) })
      await page.route(/\/api\/v1\/auth\/tokens\/\d+$/, refuse)
      await devices.getByRole('button', { name: 'Revoke', exact: true }).click()
      await expect(devices.getByRole('alert')).toBeVisible()
      await check('the Revoke refusal')
      await page.unroute(/\/api\/v1\/auth\/tokens\/\d+$/)
      await devices.getByRole('button', { name: 'Revoke', exact: true }).click()
      await expect(devices.getByRole('heading', { name: 'Signed-in Devices' })).toBeVisible()
      await expect.poll(() => devices.evaluate((dialog) => dialog.contains(document.activeElement))).toBe(true)
      // Esc still reaches the dialog from there
      await page.keyboard.press('Escape')
      await expect(devices).toBeHidden()
    })

    test('a tablet-wide window, with the left pane opened over the list', async () => {
      await page.setViewportSize({ width: 768, height: 1024 })
      await page.goto(`/app/folders/${workFolder}?sort=title&order=asc`)
      const navigation = page.getByRole('banner').getByRole('button', { name: 'Navigation' })
      await expect(navigation).toBeVisible()
      // Nothing scrolls sideways, the top bar included
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
      await check('the folder at 768 pixels')
      await navigation.click()
      await expect(page.getByRole('navigation', { name: 'Navigation' })).toBeVisible()
      await check('the left pane at 768 pixels')
      await page.keyboard.press('Escape')
      await page.getByRole('button', { name: 'Details and Filters' }).click()
      await expect(page.getByRole('region', { name: 'Details and Filters' })).toBeVisible()
      await check('the right region at 768 pixels')
      await page.keyboard.press('Escape')
      // With a document selected, the details are drawn over the list
      await main().getByRole('row', { name: new RegExp(TEXT.replace('.', '\\.')) }).getByRole('rowheader').click()
      await page.getByRole('button', { name: 'Details and Filters' }).click()
      await expect(page.getByRole('region', { name: 'Details' }).getByRole('heading', { name: TEXT })).toBeVisible()
      await check('the details over the list at 768 pixels')
      await page.keyboard.press('Escape')
      // Signed-in Devices, whole at this width too
      await page.getByRole('banner').locator('button[aria-haspopup]').last().click()
      await page.getByRole('menuitem', { name: 'Signed-in Devices' }).click()
      const devices = page.getByRole('dialog', { name: 'Signed-in Devices' })
      await expect(devices.getByRole('table', { name: 'Signed-in Devices' })).toBeVisible()
      await expectDevicesFit(devices, 768)
      await page.keyboard.press('Escape')
      await page.setViewportSize({ width: 1280, height: 720 })
    })

    // Last: it ends the session
    test('the signed-out screen', async () => {
      await page.goto('/app/')
      await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
      // The session ends under the page, as a timeout would end it, and the next request says so
      await page.evaluate(() => fetch('/api/v1/session', { method: 'DELETE', headers: { 'X-Healdan-Client': 'web' } }))
      await page.getByRole('navigation', { name: 'Navigation' }).getByRole('link', { name: 'Emails' }).click()
      await expect(page.getByText("You've been signed out.")).toBeVisible()
      await check('the signed-out screen')
    })
  })
}

// Healdan's own sign-in page (/signin/, sign-in page spec 13.1) in each moment a person can reach, signed out and in each
// theme: the form or, with a provider on (the smoke stack has one), the buttons and the link that folds it; then the form
// itself, and a refusal above it. The refusal is for a username nobody has, which the throttle counts apart from webuser.
for (const scheme of ['light', 'dark'] as const) {
  test.describe(`the sign-in page in the ${scheme} theme`, () => {
    test.use({ colorScheme: scheme })

    test('the page, the form behind the providers, and a refusal', async ({ page }) => {
      await page.goto('/signin/')
      await expect(page.getByRole('heading', { level: 1, name: 'Sign In' })).toBeVisible()
      // The page draws once the server has answered, so with providers this is the fold
      await expect(page.getByLabel('Username').or(page.locator('a[href="#password"]')).first()).toBeVisible()
      await expectNoViolations(page, `the sign-in page as it opens (${scheme})`)

      await openThePasswordForm(page)
      await expectNoViolations(page, `the sign-in form (${scheme})`)

      await page.getByLabel('Username').fill(`nobody-${RUN}`)
      await page.getByLabel('Password', { exact: true }).fill('not-a-password')
      await page.getByRole('button', { name: 'Sign In' }).click()
      await expect(page.getByRole('alert')).toContainText('The username or password is wrong.')
      await expectNoViolations(page, `the sign-in page's refusal (${scheme})`)
    })
  })
}
