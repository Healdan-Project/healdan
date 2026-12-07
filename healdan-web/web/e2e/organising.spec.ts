// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type Locator, type Page } from '@playwright/test'
import { PASSWORD, apiContext, authorized, call, deviceToken, escape, fileDocument, matterFolders, secondMatterFolders, signIn, specsFolder } from './helpers'

// Organising in the User app (M6 spec section 6.7): a folder made with New Folder, a document renamed in place, one moved
// by the picker, two moved by dragging them onto a folder of the tree, and two deleted after the question. Playwright can't
// drag between elements with a custom type, so the drag is the events a browser makes (dragstart on the row, then dragenter,
// dragover and drop on the folder) with one DataTransfer built in the page, which is what the row's dragstart fills. The
// documents are this run's own, in a folder of its own inside the specs' E2E folder in matter 1.1's Documents folder (which the
// smoke fixture makes), so the list they are in holds nothing else, whatever earlier runs left; the folders they are moved to
// are beside it in E2E, so no run adds a row to Documents' own list (helpers' specsFolder). Copy To… (user app gaps spec 7.4)
// copies one, linked, into a folder of this run's own in the E2E folder of matter 1.4's Documents, the smoke fixture's
// Second Matter.
const RUN = `org${Date.now().toString(36)}`
const name = (what: string) => `${what} ${RUN}.txt`
const NAMES = {
  rename: name('Rename me'),
  pick: name('Pick me'),
  dragOne: name('Drag one'),
  dragTwo: name('Drag two'),
  deleteOne: name('Delete one'),
  deleteTwo: name('Delete two'),
  copy: name('Copy me'),
}
const WORK = `Work ${RUN}`
const MADE = `Made ${RUN}`
const PICKED = `Picked ${RUN}`
const DRAGGED = `Dragged ${RUN}`
const COPIES = `Copies ${RUN}`

let api: APIRequestContext | undefined
let token = ''
let documentsFolder = 0
let specsHome = 0
let workFolder = 0
let matterFolder = 0
const numbers: Record<keyof typeof NAMES, number> = { rename: 0, pick: 0, dragOne: 0, dragTwo: 0, deleteOne: 0, deleteTwo: 0, copy: 0 }
const folders: Record<'picked' | 'dragged' | 'copies', number> = { picked: 0, dragged: 0, copies: 0 }

test.beforeAll(async ({ playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, RUN)
  const where = await matterFolders(api, token)
  documentsFolder = where.documents
  matterFolder = where.matter
  const makeFolder = async (parentId: number, folderName: string) =>
    (await call<{ id: number }>(api!.post('/api/v1/folders', { ...authorized(token), data: { parentId, name: folderName } }), `making ${folderName}`)).id
  specsHome = await specsFolder(api, token, documentsFolder)
  workFolder = await makeFolder(specsHome, WORK)
  // Filed one after another; no spec relies on where in the list a document lands (selectTwo picks by name)
  for (const key of Object.keys(NAMES) as (keyof typeof NAMES)[])
    numbers[key] = await fileDocument(api, token, workFolder, NAMES[key], 'text/plain', Buffer.from(`${key} ${RUN}`))
  folders.picked = await makeFolder(specsHome, PICKED)
  folders.dragged = await makeFolder(specsHome, DRAGGED)
  // In the second matter, so the copy takes another matter's client and matter; inside its E2E folder, as the folders above
  // are inside this matter's, so no run adds a row to the second matter's Documents either
  folders.copies = await makeFolder(await specsFolder(api, token, (await secondMatterFolders(api, token)).documents), COPIES)
  // The tree is My Matters: it opens to the folder shown, where the drag's target is
  await call(api.put(`/api/v1/me/matters/${matterFolder}`, authorized(token)), 'adding the matter to My Matters')
})

test.afterAll(async () => {
  if (!api) return
  if (token) {
    await api.delete(`/api/v1/me/matters/${matterFolder}`, authorized(token))
    await api.delete('/api/v1/auth/tokens/current', authorized(token))
  }
  await api.dispose()
})

const main = (page: Page) => page.getByRole('main')
const folderPath = () => `/app/folders/${workFolder}?sort=edited&order=desc`

async function open(page: Page) {
  await page.goto('/signin/')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
  await page.goto(folderPath())
  const list = main(page).getByRole('grid')
  // A document every test leaves in the folder: the copy's original, which stays where it was
  await expect(list.getByRole('row', { name: escape(NAMES.copy) })).toBeVisible()
  return list
}

const row = (list: Locator, text: string) => list.getByRole('row', { name: escape(text) })
const document = (n: number) => call<{ name: string; folder: { id: number; name: string } }>(api!.get(`/api/v1/documents/${n}`, authorized(token)), `document ${n}`)

// Two documents selected by name, one click each (the second with Ctrl, or Cmd on a Mac), never as a range between them:
// what lies between two rows isn't theirs to say (a document renamed by the other test once did, and made it three rows,
// while the list still followed LogicalDOC's last-modified time, which the Indexer moves). A click selects its row only once the selection has followed it into the address, so the first is waited for.
async function selectTwo(list: Locator, first: string, second: string) {
  await row(list, first).getByRole('rowheader').click()
  await expect(list.getByRole('row', { selected: true })).toHaveCount(1)
  await row(list, second).getByRole('rowheader').click({ modifiers: ['ControlOrMeta'] })
  await expect(list.getByRole('row', { selected: true })).toHaveCount(2)
  await expect(row(list, first)).toHaveAttribute('aria-selected', 'true')
  await expect(row(list, second)).toHaveAttribute('aria-selected', 'true')
}

test('makes a folder, renames a document in place, and moves another by the picker', async ({ page }) => {
  const list = await open(page)

  // New Folder asks for a name and shows the folder in the list
  await page.getByRole('button', { name: 'New Folder' }).click()
  const asking = page.getByRole('dialog', { name: 'New Folder' })
  await asking.getByRole('textbox', { name: 'Name' }).fill(MADE)
  await asking.getByRole('button', { name: 'Create' }).click()
  await expect(page.getByText(`Created ${MADE}`)).toBeVisible()
  await expect(row(list, MADE)).toBeVisible()

  // F2 edits the title in the row. Another extension is refused where the field is, and Esc leaves the name alone
  await row(list, NAMES.rename).getByRole('rowheader').click()
  await page.keyboard.press('F2')
  const field = page.getByRole('textbox', { name: `New Name of ${NAMES.rename}` })
  await expect(field).toBeFocused()
  await field.fill(`Wrong ${RUN}.pdf`)
  await field.press('Enter')
  await expect(main(page).getByRole('alert')).toHaveText("The name has to end in .txt, as the document's does.")
  await expect(field).toBeVisible()
  await field.press('Escape')
  await expect(field).toHaveCount(0)
  expect((await document(numbers.rename)).name).toBe(NAMES.rename)
  await expect(row(list, NAMES.rename)).toBeFocused()

  // Without its extension the name keeps it
  await page.keyboard.press('F2')
  await field.fill(`Renamed ${RUN}`)
  await field.press('Enter')
  await expect(row(list, `Renamed ${RUN}.txt`)).toBeVisible()
  expect((await document(numbers.rename)).name).toBe(`Renamed ${RUN}.txt`)

  // More › Move To… starts from the matters, and goes into the matter's folders
  await row(list, NAMES.pick).getByRole('rowheader').click()
  await page.getByRole('button', { name: 'More', exact: true }).click()
  await page.getByRole('menuitem', { name: 'Move To…' }).click()
  const picker = page.getByRole('dialog', { name: 'Move 1 Document' })
  await picker.getByRole('button', { name: /Smoke Matter/ }).first().click()
  await picker.getByRole('button', { name: new RegExp(`^Documents`) }).click()
  await picker.getByRole('button', { name: /^E2E/ }).click()
  await picker.getByRole('button', { name: escape(PICKED) }).click()
  await picker.getByRole('button', { name: 'Move Here' }).click()
  await expect(page.getByText(`Moved 1 document to ${PICKED}`)).toBeVisible()
  await expect(row(list, NAMES.pick)).toHaveCount(0)
  expect((await document(numbers.pick)).folder).toMatchObject({ id: folders.picked, name: PICKED })
})

test('moves two rows by dragging them onto a folder of the tree, and deletes two after the question', async ({ page }) => {
  const list = await open(page)
  const tree = page.getByRole('navigation', { name: 'Navigation' }).getByRole('treegrid', { name: 'My Matters' })
  // The tree opens down to the open folder's parent, E2E, so the folders in it show
  const target = tree.getByRole('row', { name: escape(DRAGGED) }).getByText(DRAGGED)
  await expect(target).toBeVisible()

  // The two rows are selected; dragging one of them carries both
  await selectTwo(list, NAMES.dragTwo, NAMES.dragOne)
  const carried = await row(list, NAMES.dragOne).evaluate((element) => {
    const transfer = new DataTransfer()
    element.dispatchEvent(new DragEvent('dragstart', { bubbles: true, cancelable: true, dataTransfer: transfer }))
    ;(window as unknown as { transfer: DataTransfer }).transfer = transfer
    return { types: [...transfer.types], data: transfer.getData('application/x-healdan-documents') }
  })
  expect(carried.types).toContain('application/x-healdan-documents')
  expect((JSON.parse(carried.data) as { documents: { docNumber: number }[] }).documents.map((one) => one.docNumber).sort()).toEqual([numbers.dragOne, numbers.dragTwo].sort())

  // Over the folder it lights up; dropped, both move there
  await target.evaluate((element) => {
    const transfer = (window as unknown as { transfer: DataTransfer }).transfer
    for (const type of ['dragenter', 'dragover']) element.dispatchEvent(new DragEvent(type, { bubbles: true, cancelable: true, dataTransfer: transfer }))
  })
  await expect(tree.locator('[data-drop-target="true"]')).toHaveCount(1)
  await target.evaluate((element) => {
    const transfer = (window as unknown as { transfer: DataTransfer }).transfer
    element.dispatchEvent(new DragEvent('drop', { bubbles: true, cancelable: true, dataTransfer: transfer }))
  })
  await expect(page.getByText(`Moved 2 documents to ${DRAGGED}`)).toBeVisible()
  await expect(row(list, NAMES.dragOne)).toHaveCount(0)
  await expect(row(list, NAMES.dragTwo)).toHaveCount(0)
  expect((await document(numbers.dragOne)).folder.id).toBe(folders.dragged)
  expect((await document(numbers.dragTwo)).folder.id).toBe(folders.dragged)

  // Delete asks first, naming both, and says where they can be restored from
  await selectTwo(list, NAMES.deleteTwo, NAMES.deleteOne)
  await page.keyboard.press('Delete')
  const question = page.getByRole('dialog', { name: 'Move 2 items to the Trash?' })
  // Both are named, whatever their order in the list
  await expect(question.getByRole('listitem')).toHaveCount(2)
  expect((await question.getByRole('listitem').allTextContents()).sort()).toEqual([NAMES.deleteOne, NAMES.deleteTwo].sort())
  await expect(question.getByText('You can restore them from the Trash, at the foot of the left pane.')).toBeVisible()
  await question.getByRole('button', { name: 'Cancel' }).click()
  await expect(question).toHaveCount(0)
  expect((await document(numbers.deleteOne)).name).toBe(NAMES.deleteOne)

  // Delete is a key of the list's rows, and the question gives the focus back to the row it was asked from only a frame after
  // it has gone, which a slow WebKit did after the next key (2026-11-14): Delete waits for it, as a person waits for the ring
  await expect.poll(() => row(list, NAMES.deleteOne).evaluate((element) => element.contains(globalThis.document.activeElement))).toBe(true)
  await page.keyboard.press('Delete')
  await page.getByRole('dialog', { name: 'Move 2 items to the Trash?' }).getByRole('button', { name: 'Move to Trash' }).click()
  await expect(page.getByText('Moved 2 items to the Trash')).toBeVisible()
  await expect(row(list, NAMES.deleteOne)).toHaveCount(0)
  for (const key of ['deleteOne', 'deleteTwo'] as const) {
    const gone = await api!.get(`/api/v1/documents/${numbers[key]}`, authorized(token))
    expect(gone.status()).toBe(404)
  }
})

test('copies a document into another matter, linked to the original, and Show opens the copy', async ({ page }) => {
  const list = await open(page)
  await row(list, NAMES.copy).getByRole('rowheader').click()
  await page.getByRole('button', { name: 'More', exact: true }).click()
  await page.getByRole('menuitem', { name: 'Copy To…' }).click()
  const picker = page.getByRole('dialog', { name: `Copy "${NAMES.copy}" to…` })
  // Not linked unless asked (spec D5)
  const box = picker.getByRole('checkbox', { name: 'Link the Copy to the Original' })
  await expect(box).not.toBeChecked()
  // Matter 1.4 is found by its name, so the spec leaves My Matters as it is
  await picker.getByRole('textbox', { name: 'Find a Matter' }).fill('Second Matter')
  await picker.getByRole('button', { name: /Second Matter/ }).first().click()
  await picker.getByRole('button', { name: /^Documents/ }).click()
  await picker.getByRole('button', { name: /^E2E/ }).click()
  await picker.getByRole('button', { name: escape(COPIES) }).click()
  await expect(picker.getByRole('heading', { name: `Folders in ${COPIES}` })).toBeVisible()
  await box.check()
  await picker.getByRole('button', { name: 'Copy Here' }).click()

  const said = page.getByRole('status').filter({ hasText: `Copied to ${COPIES} as # ` })
  await expect(said).toBeVisible()
  const number = Number(/# (\d+)/.exec((await said.textContent()) ?? '')?.[1])
  expect(number).toBeGreaterThan(0)
  expect(number).not.toBe(numbers.copy)
  // The original stays where it was
  await expect(row(list, NAMES.copy)).toBeVisible()

  // Show opens the copy in a page of its own
  const [shown] = await Promise.all([page.context().waitForEvent('page'), said.getByRole('link', { name: 'Show' }).click()])
  await expect(shown).toHaveURL(new RegExp(`/app/doc/${number}$`))
  await expect(shown.getByRole('main').getByRole('heading', { level: 1, name: `Document # ${number}` })).toBeVisible()
  const copy = await call<{ name: string; folder: { id: number }; matter: { display: string } | null }>(api!.get(`/api/v1/documents/${number}`, authorized(token)), 'the copy')
  expect(copy).toMatchObject({ name: NAMES.copy, folder: { id: folders.copies } })
  expect(copy.matter?.display).toMatch(/^1\.4\b/)
  const details = shown.getByRole('region', { name: 'Details' })
  // Its Matter is the second matter's, and its Links section names the original
  await expect(details.getByText(copy.matter!.display, { exact: true })).toBeVisible()
  const links = details.getByRole('group', { name: 'Links (1)' })
  await expect(links.getByText(`# ${numbers.copy} · Copied from`)).toBeVisible()
  await expect(links.getByRole('link', { name: NAMES.copy })).toBeVisible()
  await shown.close()
})
