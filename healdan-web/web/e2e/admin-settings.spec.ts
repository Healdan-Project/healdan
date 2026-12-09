// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type APIRequestContext, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, apiContext, authorized, deviceToken, escaped, matterFolders, signIn, specsFolder } from './helpers'

// Healdan Admin's first Settings pages end to end (Stage 2 spec 6.1, 6.2, 7.3 to 7.6 and 14.1), as the stack's admin.
// The left pane's Settings group lists Firm, Passwords and Sessions, Email and Documents, and each opens its page. Each
// change is seen where it takes effect, and as a row in the Audit Trail's Administration rows:
// - Firm: the word for a matter, renamed to this run's own, is the User app's left pane's (Recent ... and My ...) for
//   webuser at their next page load;
// - Passwords and Sessions: a longer minimum length refuses, at the sign-in page's Choose a New Password, a password the
//   old minimum took, for a person of this run's own whose password Reset Password set; a long enough one signs them in;
// - Documents: a Largest File of 1 MB refuses, in the User app's filing tray, a 1.5 MB file webuser drops on a folder,
//   and the same file is filed once the limit is put back;
// - Email: the page is only read, and Send Test Email is pressed only where outgoing email isn't set up, when the server
//   refuses it before anything is sent.
// Every value a test changes it puts back at its end through the admin API, as the page sends it, and afterAll puts every
// page back again, so a test that fails midway leaves nothing changed for the specs after it or for a second run. A run
// that's killed, rather than one that fails, puts nothing back, and leaves its changes on the stack. One
// exception: the smoke stack stores Check a Provider Sign-In Again Every at 0 (SmokeSignInSeed, so test-signin.sh's
// device tokens are checked at every request), below the 1 minute the page and the admin API take, and Passwords and
// Sessions can't be saved until it's 1 or more. So once this spec has run, it's 1, the nearest to 0 a save can store.
// test-signin.sh runs before step 9, and no browser spec uses a device token of a provider's, which is all the setting
// governs; only test-signin.sh run again by hand on the same stack would see the difference. Firm's Raise... isn't
// pressed, as the next document number can't go down again. The run's person stays on the stack, as the Admin app
// deletes no account, one per browser per run; the run's file is in a folder of its own inside the shared E2E folder.
// No sign-in fails with a wrong password: the person's first is the right password that has to change.
test.describe.configure({ mode: 'serial' })

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }

/**
 * Passwords for the run's person that the stack's default rules take (two capitals, two small letters, a digit and a
 * symbol, no run of four such as `abcd`, no character used more than three times), every character different: each
 * password is the first so many characters of it
 */
const PASSWORD_CHARACTERS = 'Kp9#Rv2!Tx7@Wm5$Qz3%Hb8^Jd6&Lf4*Nc'
/** The size of the file the lowered limit refuses: 1.5 MB, over 1 MB and under the 2 MB at which CXF stops reading */
const BIG_FILE_BYTES = 1_572_864

interface FirmSettings {
  matterLabel: string
  matterLabelPlural: string
  numbering: string
  defaultClass: string
  recentDays: number
}
interface AccessSettings {
  minLength: number
  upper: boolean
  lower: boolean
  digit: boolean
  symbol: boolean
  expireDays: number
  refuseUsedBefore: boolean
  offerForgot: boolean
  checkAtSignIn: boolean
  idleMinutes: number
  deviceIdleDays: number
  deviceMaxDays: number
  recheckMinutes: number
  apiOrigins: string[]
}
interface DocumentSettings {
  largestFileMb: number
  refusedTypes: string[]
  previewLargestMb: number
  copyMaxDocuments: number
  zipMaxDocuments: number
  zipMaxBytes: number
  removedDays: number
}

/** The pages as stored when the run began, which the run puts back */
let stored: { firm: FirmSettings; access: AccessSettings; documents: DocumentSettings } | undefined
/** This run's names, made in beforeAll */
let names = { matter: '', matters: '', username: '', last: '', person: '', folder: '', file: '' }
/** The run's person's id, once made */
let personId = 0

let api: APIRequestContext | undefined
let token = ''
let folderId = 0
let adminContext: BrowserContext | undefined
let admin: Page
let userContext: BrowserContext | undefined
let user: Page
let personContext: BrowserContext | undefined
let person: Page

const main = (page: Page) => page.getByRole('main')
const pane = (page: Page) => page.getByRole('navigation', { name: 'Navigation' })
const settingsGroup = (page: Page) => pane(page).getByRole('region', { name: 'Settings' })
const toast = (page: Page, text: string) => expect(page.getByText(text, { exact: true }).first()).toBeVisible()
const save = (page: Page) => main(page).getByRole('button', { name: 'Save', exact: true })

/** The admin API, asked from the admin's page, so the browser sends it with the web session as the app does */
async function adminApi<T>(method: 'GET' | 'POST' | 'PUT', path: string, body?: unknown): Promise<{ status: number; body: T | null }> {
  return admin.evaluate(
    async ({ method, path, body }) => {
      const headers: Record<string, string> = method === 'GET' ? {} : { 'X-Healdan-Client': 'web' }
      if (body !== undefined) headers['Content-Type'] = 'application/json'
      const answer = await fetch(`/api/v1/admin${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
      const text = await answer.text()
      return { status: answer.status, body: text === '' ? null : JSON.parse(text) }
    },
    { method, path, body },
  )
}

/** A page's stored settings, as the admin API answers them */
async function read<T>(page: 'firm' | 'access' | 'documents'): Promise<T> {
  const answer = await adminApi<T>('GET', `/settings/${page}`)
  expect(answer.status, `GET /settings/${page}`).toBe(200)
  return answer.body!
}

/**
 * Puts a page back as it was stored when the run began, with the members its save takes (never what it only shows), as
 * the app sends them. A page already as it was is written and recorded by nobody. Check a Provider Sign-In Again Every
 * goes back as at least 1, as a save takes no less (the header says why)
 */
async function putBack(page: 'firm' | 'access' | 'documents') {
  if (!stored) return
  let body: unknown
  if (page === 'firm') {
    const { matterLabel, matterLabelPlural, numbering, defaultClass, recentDays } = stored.firm
    body = { matterLabel, matterLabelPlural, numbering, defaultClass, recentDays }
  } else if (page === 'access') {
    // Check at Sign-In is only shown: a save that sends it is refused
    const change: Partial<AccessSettings> = { ...stored.access, recheckMinutes: Math.max(1, stored.access.recheckMinutes) }
    delete change.checkAtSignIn
    body = change
  } else body = stored.documents
  const answer = await adminApi('PUT', `/settings/${page}`, body)
  expect(answer.status, `putting the ${page} settings back`).toBe(200)
}

/**
 * The Audit Trail's newest Administration row for a Settings page: what this run's change just recorded, as nothing else
 * runs on the stack meanwhile. It's "Changed settings", and its Detail names the field changed, old and new
 */
async function expectRecorded(page: string, change: string) {
  await admin.goto(`/admin/audit?kind=administration&q=${encodeURIComponent(page)}`)
  await expect(main(admin).getByRole('heading', { level: 1, name: 'Audit Trail' })).toBeVisible()
  const list = main(admin).getByRole('grid', { name: 'Audit Trail' })
  const newest = list.getByRole('row').filter({ has: admin.getByRole('rowheader') }).first()
  await expect(newest).toBeVisible()
  await expect(newest.getByRole('gridcell', { name: 'Changed settings', exact: true })).toBeVisible()
  await expect(newest.getByRole('gridcell', { name: 'Admin Admin', exact: true })).toBeVisible()
  await expect(newest).toContainText(change)
}

/** Opens a Settings page from the left pane, once its stored values are on it */
async function openSettings(page: Page, entry: string) {
  await settingsGroup(page).getByRole('link', { name: entry, exact: true }).click()
  await expect(main(page).getByRole('heading', { level: 1, name: entry })).toBeVisible()
  await expect(main(page).getByText('Loading…')).toHaveCount(0)
}

/**
 * Drops a generated text file of `bytes` on `target`, as a browser does (dragenter, dragover and drop with a DataTransfer
 * of Files). Playwright can't drag real files, and the file is made in the page, so 1.5 MB never crosses the protocol
 */
async function dropFile(target: Locator, name: string, bytes: number) {
  await target.evaluate(
    (element, file) => {
      const transfer = new DataTransfer()
      transfer.items.add(new File(['x'.repeat(file.bytes)], file.name, { type: 'text/plain' }))
      for (const type of ['dragenter', 'dragover', 'drop']) element.dispatchEvent(new DragEvent(type, { bubbles: true, cancelable: true, dataTransfer: transfer }))
    },
    { name, bytes },
  )
}

test.beforeAll(async ({ browser, playwright }, testInfo) => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  // A time and a random part, so two runs, or the two browsers, never share a name
  const stamp = `${Date.now().toString(36)}${Math.floor(Math.random() * 36 ** 4).toString(36)}`
  const run = `${testInfo.project.name}-${stamp}`
  const tag = `${testInfo.project.name.slice(0, 1)}${stamp.slice(-5)}`
  names = {
    matter: `Brief ${tag}`,
    matters: `Briefs ${tag}`,
    username: `e2es${testInfo.project.name.slice(0, 1)}${stamp}`,
    last: `Settings ${run}`,
    person: `E2E Settings ${run}`,
    folder: `Settings ${run}`,
    file: `Too big ${run}.txt`,
  }
  // webuser's token, for the folder the run's file is dropped in
  api = await apiContext(playwright.request, testInfo.project.use.baseURL)
  token = await deviceToken(api, `settings-${run}`)
  const { documents } = await matterFolders(api, token)
  const e2e = await specsFolder(api, token, documents)
  const made = await api.post('/api/v1/folders', { ...authorized(token), data: { parentId: e2e, name: names.folder } })
  expect(made.ok(), `making ${names.folder}: HTTP ${made.status()}`).toBe(true)
  folderId = ((await made.json()) as { id: number }).id
  adminContext = await browser.newContext(testInfo.project.use)
  admin = await adminContext.newPage()
  userContext = await browser.newContext(testInfo.project.use)
  user = await userContext.newPage()
  personContext = await browser.newContext(testInfo.project.use)
  person = await personContext.newPage()
})

test.afterAll(async () => {
  // Every page as it was, whatever the run got to: a test that put its own back leaves nothing to write here. Each page
  // is tried even when one before it fails, and the first failure is thrown once everything is closed
  let failed: unknown
  if (admin && stored) {
    for (const page of ['firm', 'access', 'documents'] as const) {
      try {
        await putBack(page)
      } catch (failure) {
        failed ??= failure
      }
    }
  }
  await personContext?.close()
  await userContext?.close()
  await adminContext?.close()
  if (api) {
    if (token) await api.delete('/api/v1/auth/tokens/current', authorized(token))
    await api.dispose()
  }
  if (failed !== undefined) throw failed
})

test('Settings is a group in the left pane, with Firm, Passwords and Sessions, Email and Documents, each opening its page', async () => {
  await admin.goto('/admin/settings/firm')
  await expect(admin).toHaveURL(/\/signin\//)
  await signIn(admin, ADMIN)
  await expect(admin).toHaveURL(/\/admin\/settings\/firm$/)
  // What every page is now, put back at the end of each test and in afterAll
  stored = { firm: await read<FirmSettings>('firm'), access: await read<AccessSettings>('access'), documents: await read<DocumentSettings>('documents') }

  // Properties, Indexing and About, after them, have specs of their own (admin-properties.spec.ts, admin-about.spec.ts)
  await expect(settingsGroup(admin).getByRole('link')).toHaveText(['Firm', 'Passwords and Sessions', 'Email', 'Documents', 'Properties', 'Indexing', 'About'])
  for (const [entry, path] of [
    ['Firm', 'firm'],
    ['Passwords and Sessions', 'access'],
    ['Email', 'email'],
    ['Documents', 'documents'],
  ]) {
    await openSettings(admin, entry)
    await expect(admin).toHaveURL(new RegExp(`/admin/settings/${path}$`))
    await expect(settingsGroup(admin).getByRole('link', { name: entry, exact: true })).toHaveAttribute('aria-current', 'page')
    // Nothing changed yet: Save is greyed, and there's nothing to discard
    await expect(save(admin)).toBeDisabled()
    await expect(main(admin).getByRole('button', { name: 'Discard' })).toHaveCount(0)
  }
  // Firm's entry is the Settings page's, not the Firm group's above it
  await expect(pane(admin).getByRole('region', { name: 'Firm' }).getByRole('link', { name: 'Clients' })).toBeVisible()
})

test("Firm: the word for a matter, renamed, is the User app's left pane's at webuser's next page load, and put back", async () => {
  const firm = stored!.firm
  await openSettings(admin, 'Firm')
  const one = main(admin).getByRole('textbox', { name: 'One of Them' })
  const several = main(admin).getByRole('textbox', { name: 'Several' })
  await expect(one).toHaveValue(firm.matterLabel)
  await expect(several).toHaveValue(firm.matterLabelPlural)
  await one.fill(names.matter)
  await several.fill(names.matters)
  await expect(main(admin).getByRole('button', { name: 'Discard' })).toBeVisible()
  await expect(save(admin)).toBeEnabled()
  await save(admin).click()
  await toast(admin, 'Saved the Firm settings.')
  await expect(save(admin)).toBeDisabled()
  // Kept: the page read again has it
  await admin.reload()
  await expect(main(admin).getByRole('textbox', { name: 'Several' })).toHaveValue(names.matters)
  // The Admin app's own pane takes the word at its load too
  await expect(pane(admin).getByRole('region', { name: 'Firm' }).getByRole('link', { name: names.matters, exact: true })).toBeVisible()

  await test.step("webuser's left pane says the new word", async () => {
    await user.goto('/signin/')
    await signIn(user)
    await expect(user).toHaveURL(/\/app\/$/)
    await expect(pane(user).getByRole('heading', { name: `Recent ${names.matters}`, exact: true })).toBeVisible()
    await expect(pane(user).getByRole('heading', { name: `My ${names.matters}`, exact: true })).toBeVisible()
  })

  await expectRecorded('Firm', `matterLabelPlural: ${firm.matterLabelPlural} → ${names.matters}`)
  await expectRecorded('Firm', `matterLabel: ${firm.matterLabel} → ${names.matter}`)

  await putBack('firm')
  await user.reload()
  await expect(pane(user).getByRole('heading', { name: `Recent ${firm.matterLabelPlural}`, exact: true })).toBeVisible()
})

test("Passwords and Sessions: a longer minimum refuses, at Reset Password's change step, a password the old one took", async () => {
  // The run's person and the two sign-ins are round trips of their own
  test.setTimeout(150_000)
  const access = stored!.access
  const longer = Math.min(access.minLength + 4, PASSWORD_CHARACTERS.length - 2)
  const short = PASSWORD_CHARACTERS.slice(0, longer - 1)
  const long = PASSWORD_CHARACTERS.slice(0, longer + 1)
  expect(short.length, 'the short password meets the stored minimum').toBeGreaterThanOrEqual(access.minLength)

  // The run's person, a password account, made through the admin API: their first password is Reset Password's
  const made = await adminApi<{ user: { id: number } }>('POST', '/users', { username: names.username, firstName: 'E2E', lastName: names.last, emailPassword: false })
  expect(made.status, "the run's person").toBe(201)
  personId = made.body!.user.id

  await openSettings(admin, 'Passwords and Sessions')
  const minimum = main(admin).getByRole('textbox', { name: 'Minimum Length' })
  await expect(minimum).toHaveValue(String(access.minLength))
  const recheck = main(admin).getByRole('textbox', { name: 'Check a Provider Sign-In Again Every' })
  if (access.recheckMinutes < 1) {
    // The smoke stack's 0, below what a save takes: said beside the field, and Save greyed until it's put right
    await expect(recheck).toHaveAccessibleDescription(/Enter 1 or more\./)
    await minimum.fill(String(longer))
    await expect(save(admin)).toBeDisabled()
    await recheck.fill('1')
  } else await minimum.fill(String(longer))
  // A tightened rule is said before Save while people must meet the rules at sign-in
  const tightened = main(admin).getByText('People whose password no longer meets these rules will be asked to choose a new one at their next sign-in.')
  if (access.checkAtSignIn) await expect(tightened).toBeVisible()
  else await expect(tightened).toHaveCount(0)
  await expect(save(admin)).toBeEnabled()
  await save(admin).click()
  await toast(admin, 'Saved the Passwords and Sessions settings.')
  await expect(save(admin)).toBeDisabled()
  await expectRecorded('Passwords and Sessions', `minLength: ${access.minLength} → ${longer}`)

  let temporary = ''
  await test.step("Reset Password on the person's page shows a temporary password", async () => {
    await admin.goto(`/admin/users/${personId}`)
    await expect(main(admin).getByRole('heading', { level: 1, name: names.person })).toBeVisible()
    await main(admin).getByRole('button', { name: 'Reset Password' }).click()
    await admin.getByRole('alertdialog', { name: `Reset the Password of ${names.person}?` }).getByRole('button', { name: 'Reset Password' }).click()
    const done = admin.getByRole('dialog', { name: `New Password for ${names.person}` })
    await expect(done).toBeVisible()
    temporary = (await done.getByRole('group', { name: 'Temporary Password' }).innerText()).trim()
    expect(temporary, 'a temporary password is shown').not.toBe('')
    await done.getByRole('button', { name: 'Done' }).click()
    await expect(done).toBeHidden()
  })

  await test.step('at Choose a New Password the shorter one is refused by the new minimum, and a long enough one signs them in', async () => {
    await person.goto('/signin/')
    await signIn(person, { username: names.username, password: temporary })
    await expect(person.getByRole('heading', { level: 1, name: 'Choose a New Password' })).toBeVisible()
    await person.getByLabel('New Password', { exact: true }).fill(short)
    await person.getByLabel('Confirm New Password').fill(short)
    await person.getByRole('button', { name: 'Change Password and Sign In' }).click()
    // The rule's own sentence under New Password, which keeps the focus; the page stays
    await expect(person.getByLabel('New Password', { exact: true })).toHaveAccessibleDescription(new RegExp(`\\b${longer} or more characters`))
    await expect(person.getByRole('heading', { level: 1, name: 'Choose a New Password' })).toBeVisible()
    await person.getByLabel('New Password', { exact: true }).fill(long)
    await person.getByLabel('Confirm New Password').fill(long)
    await person.getByRole('button', { name: 'Change Password and Sign In' }).click()
    await expect(person).toHaveURL(/\/app\/$/)
  })

  await putBack('access')
  const after = await read<AccessSettings>('access')
  expect(after.minLength, 'the minimum put back').toBe(access.minLength)
})

test('Documents: a lower Largest File refuses a bigger file webuser drops in the User app, which files once it is put back', async () => {
  const documents = stored!.documents
  expect(documents.largestFileMb, 'the stored limit takes the 1.5 MB file').toBeGreaterThan(1)
  await openSettings(admin, 'Documents')
  const largest = main(admin).getByRole('textbox', { name: 'Largest File' })
  await expect(largest).toHaveValue(String(documents.largestFileMb))
  // 0 is said beside the field before Save, which stays greyed
  await largest.fill('0')
  await expect(largest).toHaveAccessibleDescription(/Enter 1 or more\./)
  await expect(save(admin)).toBeDisabled()
  await largest.fill('1')
  await expect(save(admin)).toBeEnabled()
  await save(admin).click()
  await toast(admin, 'Saved the Documents settings.')
  await expectRecorded('Documents', `largestFileMb: ${documents.largestFileMb} → 1`)

  // Dropped on the folder's heading, which is inside the folder's drop zone and there whether or not the list has rows
  const heading = main(user).getByRole('heading', { level: 1, name: names.folder })
  const tray = user.getByRole('region', { name: 'Filing' })
  await test.step('the 1.5 MB file is refused in the filing tray', async () => {
    await user.goto(`/app/folders/${folderId}`)
    await expect(heading).toBeVisible()
    await dropFile(heading, names.file, BIG_FILE_BYTES)
    await expect(tray.getByText('That file is too large.')).toBeVisible()
    await expect(tray.getByText(/^Filed as # \d+$/)).toHaveCount(0)
  })

  await putBack('documents')
  await test.step('put back, the same file is filed', async () => {
    await user.reload()
    await expect(heading).toBeVisible()
    await dropFile(heading, names.file, BIG_FILE_BYTES)
    await expect(tray.getByText(/^Filed as # \d+$/)).toBeVisible()
    await expect(main(user).getByRole('grid').getByRole('row', { name: new RegExp(escaped(names.file)) })).toBeVisible()
  })
})

test('Email: the page says whether outgoing email is set up, and Send Test Email is refused where it is not', async () => {
  await openSettings(admin, 'Email')
  await expect(main(admin).getByRole('heading', { level: 2, name: 'Mail Server' })).toBeVisible()
  await expect(main(admin).getByRole('combobox', { name: 'Kind' })).toBeVisible()
  const notSetUp = main(admin).getByText('Not Set Up', { exact: true })
  await expect(notSetUp.or(main(admin).getByText('Set Up', { exact: true })).first()).toBeVisible()
  const sendTest = main(admin).getByRole('button', { name: 'Send Test Email' })
  await expect(sendTest).toBeEnabled()
  if (await notSetUp.isVisible()) {
    // Refused before anything is sent, in the app's words; nothing is saved or recorded
    await sendTest.click()
    await expect(main(admin).getByText("Outgoing email isn't set up yet. Save a mail server and a From address first.")).toBeVisible()
  }
  await expect(save(admin)).toBeDisabled()
})
