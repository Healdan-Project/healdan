// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { expect, test, type Page } from '@playwright/test'
import { ADMIN_PASSWORD, ADMIN_USERNAME, PASSWORD, signIn } from './helpers'

// The Classic Interface closed to everyone but administrators (user app gaps spec 10.1, 10.2 and 10.5): webuser, who isn't
// one, has no Classic Interface in the person menu, is sent from /frontend.jsp to the User app, and is refused the old
// interface's data and services with a 403 no proxy keeps; the stack's admin has it in the menu, it loads, and its Open in
// Healdan comes back to the User app. Nothing here changes anything on the stack: it signs in as webuser and as admin and
// only reads, so it depends on nothing an earlier step left.

const ADMIN = { username: ADMIN_USERNAME, password: ADMIN_PASSWORD }

/** Opens the person menu, the top bar's last menu button, and waits for it */
async function personMenu(page: Page) {
  await page.getByRole('banner').locator('button[aria-haspopup]').last().click()
  await expect(page.getByRole('menuitem', { name: 'Sign Out' })).toBeVisible()
}

/** Signs in from the sign-in page, then opens the User app, whatever the sign-in lands on */
async function intoTheUserApp(page: Page, who?: { username: string; password: string }) {
  await page.goto('/signin/')
  await signIn(page, who)
  await expect(page).not.toHaveURL(/\/signin\//)
  await page.goto('/app/')
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
}

/** What the page's own session gets for a GET of the address: the old interface asks with the same cookie */
function fetchAsThePage(page: Page, address: string) {
  return page.evaluate(async (path) => {
    const answer = await fetch(path, { credentials: 'same-origin', redirect: 'manual' })
    return { status: answer.status, cacheControl: answer.headers.get('Cache-Control') }
  }, address)
}

test.beforeAll(() => {
  expect(PASSWORD, 'WEBUSER_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
  expect(ADMIN_PASSWORD, 'ADMIN_PASSWORD is set by docker/tests/test-web.sh').not.toBe('')
})

test("someone who isn't an administrator has no Classic Interface, and its address lands in the User app", async ({ page }) => {
  await intoTheUserApp(page)
  await personMenu(page)
  await expect(page.getByRole('menuitem', { name: 'Classic Interface' })).toHaveCount(0)
  await page.keyboard.press('Escape')

  await page.goto('/frontend.jsp')
  await expect(page).toHaveURL(/\/app\/$/)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
})

test("someone who isn't an administrator is refused the Classic Interface's data and services", async ({ page }) => {
  await intoTheUserApp(page)
  // A data servlet and a GWT service, both of which the Classic Interface calls with the web session's cookie
  for (const address of ['/data/folders.xml', '/frontend/info']) {
    const answer = await fetchAsThePage(page, address)
    expect(answer.status, `GET ${address}`).toBe(403)
    expect(answer.cacheControl, `GET ${address}'s Cache-Control`).toBe('no-store')
  }
})

test('an administrator has Classic Interface in the person menu, it loads, and Open in Healdan comes back', async ({ page }) => {
  await intoTheUserApp(page, ADMIN)
  await personMenu(page)
  await page.getByRole('menuitem', { name: 'Classic Interface' }).click()
  await expect(page).toHaveURL(/\/frontend\.jsp/)
  // Healdan's hook in the Classic Interface's main menu, which only the loaded interface draws
  const open = page.getByText('Open in Healdan')
  await expect(open).toBeVisible()
  await open.click()
  await expect(page).toHaveURL(/\/app\/$/)
  await expect(page.getByRole('heading', { name: 'Recent Documents' })).toBeVisible()
})
