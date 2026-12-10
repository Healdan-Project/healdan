// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type BrowserContext, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, downloadBy, signIn } from './helpers'

// Healdan Admin's Phase 4 screens end to end (Stage 2 spec 6.1, 7.8, 7.9, 7.13 and 14.1), as the stack's admin. The
// left pane's Settings group lists Indexing and About after Properties. About shows the version the Dashboard's Server
// tile shows, with its parts, environment and notices on three tabs, each in the address, and Download as a Report saves
// a text file. On the Server Log's Detail Levels tab, Add a Part… sets com.logicaldoc.healdan.signin to Debug, the tab's
// name counts it and the row says what it shipped as, after the dialog has said a name with no dot can't be set to
// Debug; Reset puts it back. On Indexing, the per-file time limit is changed,
// saved, seen in the Audit Trail's Administration rows, and put back.
//
// Two things here are global, so the run puts each back, at the test's end and again in afterAll, each tried on its own
// whatever the run got to, also after a failure midway, and throws the first failure once everything is closed: the
// sign-in part's detail level (reset, or set back to the level a killed run left it at, as read before the run touched
// it) and Indexing's stored settings (written back whole through the admin API, as the page sends them). It runs in each
// browser on its own, serially, and passes run after run on one stack: what it counts on is read first (the parts
// changed before it, the stored time limit), never assumed. A stack whose time limit is stored at 0 (LogicalDOC's no
// limit), which no save takes back, skips the Indexing test, so nothing it can't put back is changed. A run that's
// killed, rather than one that fails, puts nothing back. It changes nothing else: About only reads, and the Indexer's 5
// seconds, which step 9 relies on, are another setting.
test.describe.configure({ mode: 'serial' })

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }

/** The part the run turns up: Healdan's own sign-in, which logs nothing secret at any level */
const PART = 'com.logicaldoc.healdan.signin'

interface LogLevel {
  logger: string
  level: string
  shipped: string | null
}
interface LogLevels {
  items: LogLevel[]
  levels: string[]
  suggestions: string[]
}
interface IndexingSettings {
  includes: string
  excludes: string
  unreadable: string
  timeoutSeconds: number
  maxTextCharacters: number
  threads: number
  threadsNeedRestart: boolean
}

let context: BrowserContext | undefined
let admin: Page
let signedIn = false
/** The Detail Levels tab as the run found it, read before it changed anything; undefined until read */
let levelsBefore: LogLevels | undefined
/** Whether the run may have changed the part's level, which afterAll puts back */
let levelTouched = false
/** Indexing as stored when the run began, which the run puts back; undefined until read */
let indexingBefore: IndexingSettings | undefined
/** Whether the run may have saved Indexing, which afterAll puts back */
let indexingTouched = false

const main = () => admin.getByRole('main')
const pane = () => admin.getByRole('navigation', { name: 'Navigation' })
const settingsGroup = () => pane().getByRole('region', { name: 'Settings' })
const save = () => main().getByRole('button', { name: 'Save', exact: true })
const toast = (text: string) => expect(admin.getByText(text, { exact: true }).first()).toBeVisible()

/** The admin API, asked from the admin's page, so the browser sends it with the web session as the app does */
async function adminApi<T>(method: 'GET' | 'PUT' | 'DELETE', path: string, body?: unknown): Promise<{ status: number; body: T | null }> {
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

/** The part's level as the run found it: put back at it, or reset when it was at its shipped level then */
async function putLevelBack() {
  if (!levelsBefore) return
  const before = levelsBefore.items.find((one) => one.logger === PART)
  const answer = before
    ? await adminApi('PUT', `/log/levels/${encodeURIComponent(PART)}`, { level: before.level })
    : await adminApi('DELETE', `/log/levels/${encodeURIComponent(PART)}`)
  // A reset of a part with no level set is a 404, which leaves it as the run found it
  expect([200, 404], `putting ${PART}'s level back`).toContain(answer.status)
}

/** Indexing as stored when the run began, with the members its save takes; a page as it was is written by nobody */
async function putIndexingBack() {
  if (!indexingBefore) return
  const { includes, excludes, unreadable, timeoutSeconds, maxTextCharacters, threads } = indexingBefore
  const answer = await adminApi('PUT', '/settings/indexing', { includes, excludes, unreadable, timeoutSeconds, maxTextCharacters, threads })
  expect(answer.status, 'putting the Indexing settings back').toBe(200)
}

/** Opens a page of the Settings group from the left pane, once it has read what it shows */
async function openSettings(entry: string) {
  await settingsGroup().getByRole('link', { name: entry, exact: true }).click()
  await expect(main().getByRole('heading', { level: 1, name: entry })).toBeVisible()
  await expect(main().getByText('Loading…')).toHaveCount(0)
}

test.beforeAll(async ({ browser }, testInfo) => {
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  context = await browser.newContext(testInfo.project.use)
  admin = await context.newPage()
})

test.afterAll(async () => {
  // Each whatever the run got to, and each even when the other fails; the first failure is thrown at the end
  let failed: unknown
  const attempt = async (step: () => Promise<void>) => {
    try {
      await step()
    } catch (failure) {
      failed ??= failure
    }
  }
  if (signedIn) {
    if (levelTouched) await attempt(putLevelBack)
    if (indexingTouched) await attempt(putIndexingBack)
  }
  await context?.close()
  if (failed !== undefined) throw failed
})

test('Indexing and About join the Settings group, and About shows the version the Dashboard shows', async () => {
  await admin.goto('/admin/')
  await expect(admin).toHaveURL(/\/signin\//)
  await signIn(admin, ADMIN)
  await expect(admin).toHaveURL(/\/admin\/$/)
  signedIn = true

  // What the run counts on, read before it changes anything
  const levels = await adminApi<LogLevels>('GET', '/log/levels')
  expect(levels.status, 'GET /log/levels').toBe(200)
  levelsBefore = levels.body!
  const indexing = await adminApi<IndexingSettings>('GET', '/settings/indexing')
  expect(indexing.status, 'GET /settings/indexing').toBe(200)
  indexingBefore = indexing.body!

  await expect(settingsGroup().getByRole('link')).toHaveText(['Firm', 'Passwords and Sessions', 'Email', 'Documents', 'Properties', 'Indexing', 'About'])

  // The Server tile's line ends with the version, as "Up 2 hours, Healdan 9.3.2"
  const server = main().getByRole('region', { name: 'Server Health' }).getByRole('listitem').filter({ has: admin.getByRole('heading', { level: 3, name: 'Server', exact: true }) })
  const detail = server.locator('[data-detail]')
  await expect(detail).toHaveText(/Healdan \S+$/)
  const version = /Healdan (\S+)$/.exec((await detail.innerText()).trim())![1]!

  await openSettings('About')
  await expect(admin).toHaveURL(/\/admin\/settings\/about$/)
  const healdan = main().getByRole('region', { name: 'Healdan' })
  await expect(healdan.getByRole('definition').first()).toHaveText(version)
  await expect(healdan).toContainText('LogicalDOC Community Edition')
  await expect(main().getByRole('region', { name: 'This Server' })).toContainText('PostgreSQL')
  // Read-only: nothing to type in, no Save
  await expect(main().getByRole('textbox')).toHaveCount(0)
  await expect(save()).toHaveCount(0)

  await test.step('its three tabs, each in the address', async () => {
    await expect(main().getByRole('table', { name: 'Parts', exact: true }).getByRole('cell', { name: 'healdan-core', exact: true })).toBeVisible()
    await main().getByRole('tab', { name: 'Environment' }).click()
    await expect(admin).toHaveURL(/\/admin\/settings\/about\?tab=environment$/)
    await expect(main().getByRole('table', { name: 'Environment' }).getByRole('row').nth(1)).toBeVisible()
    await main().getByRole('tab', { name: 'Open-Source Notices' }).click()
    await expect(admin).toHaveURL(/\/admin\/settings\/about\?tab=notices$/)
    await expect(main().getByRole('region', { name: 'Open-Source Notices' })).not.toBeEmpty()
  })

  await test.step('Download as a Report saves a text file named for the time it was made', async () => {
    const download = await downloadBy(admin, () => main().getByRole('button', { name: 'Download as a Report' }).click(), { type: /^text\/plain(;|$)/ })
    expect(new URL(download.url()).pathname).toBe('/api/v1/admin/about/report')
    expect(download.suggestedFilename()).toMatch(/^healdan-about-\d{8}-\d{6}\.txt$/)
    await expect(main().getByRole('alert')).toHaveCount(0)
  })
})

test(`Detail Levels: ${PART} set to Debug, counted in the tab's name, then reset`, async () => {
  const before = levelsBefore!
  const already = before.items.some((one) => one.logger === PART)
  const counted = before.items.length + (already ? 0 : 1)
  const tabName = (count: number) => (count === 0 ? 'Detail Levels' : `Detail Levels (${count} Changed)`)

  await pane().getByRole('link', { name: 'Server Log' }).click()
  await expect(main().getByRole('heading', { level: 1, name: 'Server Log' })).toBeVisible()
  await main().getByRole('tab', { name: tabName(before.items.length), exact: true }).click()
  await expect(admin).toHaveURL(/\/admin\/server-log\?tab=levels$/)

  await main().getByRole('button', { name: 'Add a Part…' }).click()
  const dialog = admin.getByRole('dialog', { name: 'Add a Part' })
  // A name with no dot covers too much of the server for Debug, said before Add
  await dialog.getByRole('textbox', { name: /Part of the Server/ }).fill('org')
  await expect(dialog.getByText('A name with no dot covers too much of the server for Debug or Trace.', { exact: false })).toBeVisible()
  await expect(dialog.getByRole('button', { name: 'Add', exact: true })).toBeDisabled()
  await dialog.getByRole('group', { name: "Healdan's Parts" }).getByRole('button', { name: PART, exact: true }).click()
  await expect(dialog.getByRole('textbox', { name: /Part of the Server/ })).toHaveValue(PART)
  await expect(dialog.getByRole('combobox', { name: 'Level' })).toHaveValue('DEBUG')
  levelTouched = true
  await dialog.getByRole('button', { name: 'Add', exact: true }).click()
  await expect(dialog).toBeHidden()
  await toast(`${PART} is now at Debug.`)

  const table = main().getByRole('table', { name: 'Parts at Another Level' })
  const row = table.getByRole('row').filter({ has: admin.getByRole('cell', { name: PART, exact: true }) })
  await expect(row.getByRole('combobox', { name: `Level of ${PART}` })).toHaveValue('DEBUG')
  await expect(main().getByRole('tab', { name: tabName(counted), exact: true })).toBeVisible()
  // Kept on the server, and named again after a reload
  await admin.reload()
  await expect(main().getByRole('tab', { name: tabName(counted), exact: true })).toBeVisible()
  await expect(row.getByRole('combobox', { name: `Level of ${PART}` })).toHaveValue('DEBUG')

  await row.getByRole('button', { name: `Reset ${PART}` }).click()
  await toast(`${PART} is back at the level it shipped with.`)
  await expect(table.getByRole('cell', { name: PART, exact: true })).toHaveCount(0)
  await expect(main().getByRole('tab', { name: tabName(counted - 1), exact: true })).toBeVisible()

  // As the run found it: a level a killed run left is set again
  await putLevelBack()
  levelTouched = false
})

test("Indexing: the per-file time limit changed, saved, recorded, and put back", async () => {
  const stored = indexingBefore!
  test.skip(stored.timeoutSeconds < 10, "the stack stores LogicalDOC's no limit, which a save can't put back")
  const changed = stored.timeoutSeconds + 30 <= 86_400 ? stored.timeoutSeconds + 30 : stored.timeoutSeconds - 30

  await openSettings('Indexing')
  await expect(admin).toHaveURL(/\/admin\/settings\/indexing$/)
  const limit = main().getByRole('textbox', { name: 'Give Up on One File After' })
  await expect(limit).toHaveValue(String(stored.timeoutSeconds))
  // Below what a save takes is said beside the field, and Save stays greyed
  await limit.fill('5')
  await expect(limit).toHaveAccessibleDescription(/Enter a number from 10 to 86,400\./)
  await expect(save()).toBeDisabled()
  await limit.fill(String(changed))
  await expect(save()).toBeEnabled()
  indexingTouched = true
  await save().click()
  await toast('Saved the Indexing settings.')
  await expect(save()).toBeDisabled()
  await admin.reload()
  await expect(main().getByRole('textbox', { name: 'Give Up on One File After' })).toHaveValue(String(changed))

  await test.step("the Audit Trail's newest Administration row for Indexing names the change", async () => {
    await admin.goto(`/admin/audit?kind=administration&q=${encodeURIComponent('Indexing')}`)
    const list = main().getByRole('grid', { name: 'Audit Trail' })
    const newest = list.getByRole('row').filter({ has: admin.getByRole('rowheader') }).first()
    await expect(newest.getByRole('gridcell', { name: 'Changed settings', exact: true })).toBeVisible()
    await expect(newest).toContainText(`timeoutSeconds: ${stored.timeoutSeconds} → ${changed}`)
  })

  await putIndexingBack()
  indexingTouched = false
  const after = await adminApi<IndexingSettings>('GET', '/settings/indexing')
  expect(after.body?.timeoutSeconds, 'the time limit put back').toBe(stored.timeoutSeconds)
})
