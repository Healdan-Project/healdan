// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { type components } from '@healdan/api'
import { formatDateAndTime } from '@healdan/ui'
import { closeMenu, lease, letter, plan, routes as folderRoutes, row, select, toolbar } from '../organising/testing'
import { expectNoAxeViolations } from '../test/axe'
import { detailsRoutes } from '../test/details'
import { children, document as doc, me, problem, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

type S = components['schemas']

// Unlock (#345): a lock is CE's Lock action, which the apps can't make. The person takes their own off at once, from
// Lock Info, a row's menu or More; an administrator takes off someone else's after a question; anyone else isn't offered
// it, as the server would refuse them (409 locked).

const since = '2026-11-07T10:14:00Z'
const lockBy = (by: { id: number; name: string } | null): S['HoldView'] => ({ kind: 'lock', by, since, device: null, heldOn: null })
const priya = { id: 5, name: 'Priya Nair' }
const helen = { id: 9, name: 'Helen Ashcombe' }
const admin: Routes = { 'GET /v1/me': { ...me, admin: true } }

/**
 * Folder 7 with Letter, Lease and Plan, each with the hold given, unlocking as the server would and recording each call
 * and its query; `over` answers first
 */
function locked(holds: Record<number, S['HoldView'] | null>, over: Routes = {}) {
  let docs = [letter, lease, plan].map((one) => doc({ ...one, hold: holds[one.docNumber] ?? null }))
  const unlocked: { docNumber: number; query?: Record<string, unknown> }[] = []
  const { all } = folderRoutes({
    'GET /v1/folders/7/children': () => children(docs),
    ...Object.fromEntries(docs.flatMap((one) => Object.entries(detailsRoutes(one, { [`GET /v1/documents/${one.docNumber}`]: () => docs.find((d) => d.docNumber === one.docNumber) })))),
    'DELETE /v1/documents/*/checkout': ({ params, query }: { params: string[]; query?: Record<string, unknown> }) => {
      const docNumber = Number(params[0])
      unlocked.push({ docNumber, query })
      docs = docs.map((one) => (one.docNumber === docNumber ? { ...one, hold: null } : one))
      return docs.find((one) => one.docNumber === docNumber)
    },
    ...over,
  })
  return { all, unlocked }
}

const details = () => screen.findByRole('region', { name: 'Details' })
const lockInfo = async () => within(await details()).findByRole('group', { name: 'Lock Info' })
const question = (name: string | RegExp = /^Unlock .*\?$/) => screen.findByRole('dialog', { name })
const menuNames = async () => within(await screen.findByRole('menu')).getAllByRole('menuitem').map((item) => item.textContent)

describe('Unlock', () => {
  it('takes your own lock off at once from Lock Info, whose button is inside the card', async () => {
    const { all, unlocked } = locked({ [letter.docNumber]: lockBy(priya) })
    await renderApp(`/folders/7?sel=${letter.docNumber}`, all)
    const card = await lockInfo()
    const button = within(card).getByRole('button', { name: 'Unlock' })
    expect(button.textContent).toBe('Unlock')

    await userEvent.click(button)
    await waitFor(() => expect(unlocked).toEqual([{ docNumber: letter.docNumber, query: undefined }]))
    expect(screen.queryByRole('dialog', { name: /^Unlock/ })).toBeNull()
    expect(await screen.findByText('Unlocked 1 document')).toBeTruthy()
    await waitFor(async () => expect(within(await details()).queryByRole('group', { name: 'Lock Info' })).toBeNull())
    expect(await within(await details()).findByRole('button', { name: 'Check Out' })).toBeTruthy()
  })

  it("offers an administrator Unlock… for someone else's lock, which says who locked it and when before it unlocks", async () => {
    const { all, unlocked } = locked({ [letter.docNumber]: lockBy(helen) }, admin)
    await renderApp(`/folders/7?sel=${letter.docNumber}`, all)
    await userEvent.click(within(await lockInfo()).getByRole('button', { name: 'Unlock…' }))

    const asking = await question(`Unlock ${letter.name}?`)
    const when = formatDateAndTime(since)!
    expect(within(asking).getByText(`Helen Ashcombe locked it on ${when.date} at ${when.time}.`)).toBeTruthy()
    expect(within(asking).getByText("Once it's unlocked, anyone who can edit it can check it out.")).toBeTruthy()
    // Cancel, then Unlock (every dialog's order: owner, 2026-12-12); Cancel has the focus, so Enter unlocks nothing
    expect(within(asking).getAllByRole('button').map((button) => button.textContent)).toEqual(['Cancel', 'Unlock'])
    expect(globalThis.document.activeElement).toBe(within(asking).getByRole('button', { name: 'Cancel' }))
    await expectNoAxeViolations(asking)
    await userEvent.keyboard('{Enter}')
    await waitFor(() => expect(screen.queryByRole('dialog', { name: /^Unlock/ })).toBeNull())
    expect(unlocked).toEqual([])

    await userEvent.click(within(await lockInfo()).getByRole('button', { name: 'Unlock…' }))
    await userEvent.click(within(await question()).getByRole('button', { name: 'Unlock' }))
    await waitFor(() => expect(unlocked).toEqual([{ docNumber: letter.docNumber, query: undefined }]))
    expect(await screen.findByText('Unlocked 1 document')).toBeTruthy()
  })

  it('says "Someone locked it." when the API says neither who nor when', async () => {
    const { all } = locked({ [letter.docNumber]: { ...lockBy(null), since: null } }, admin)
    await renderApp(`/folders/7?sel=${letter.docNumber}`, all)
    await userEvent.click(within(await lockInfo()).getByRole('button', { name: 'Unlock…' }))
    expect(within(await question()).getByText('Someone locked it.')).toBeTruthy()
  })

  it("offers anyone else no Unlock for someone else's lock, in Lock Info or a menu", async () => {
    const { all } = locked({ [letter.docNumber]: lockBy(helen) })
    await renderApp(`/folders/7?sel=${letter.docNumber}`, all)
    expect(within(await lockInfo()).queryByRole('button')).toBeNull()

    fireEvent.contextMenu(await row(/Letter/))
    expect((await menuNames()).filter((name) => /Unlock|Check/.test(name ?? ''))).toEqual(['Check Out'])
    await closeMenu()
    await userEvent.click(within(await toolbar()).getByRole('button', { name: 'More' }))
    expect((await menuNames()).filter((name) => /Unlock/.test(name ?? ''))).toEqual([])
  })

  it("puts Unlock in Check Out's place in a row's menu, and first in More", async () => {
    const { all, unlocked } = locked({ [letter.docNumber]: lockBy(priya) })
    await renderApp('/folders/7', all)
    fireEvent.contextMenu(await row(/Letter/))
    expect(await menuNames()).toEqual(['Open', 'Preview', 'Open in New Tab', 'Download', 'Unlock', 'Rename', 'Move To…', 'Copy To…', 'Delete', 'Permissions…', 'Copy Link', 'Add to Favorites'])
    await closeMenu()

    await select(/Letter/)
    // The toolbar's own Check Out stays where it is, greyed out for a lock
    await waitFor(async () => expect(within(await toolbar()).getByRole('button', { name: 'Check Out' }).hasAttribute('disabled')).toBe(true))
    await userEvent.click(within(await toolbar()).getByRole('button', { name: 'More' }))
    expect(await menuNames()).toEqual(['Unlock', 'Rename', 'Move To…', 'Copy To…', 'Delete', 'Permissions…', 'Copy Link'])
    await userEvent.click(within(await screen.findByRole('menu')).getByRole('menuitem', { name: 'Unlock' }))
    await waitFor(() => expect(unlocked).toEqual([{ docNumber: letter.docNumber, query: undefined }]))
    expect(await screen.findByText('Unlocked 1 document')).toBeTruthy()
  })

  it('unlocks several from a menu, asking an administrator first, and names the refusals while it unlocks the rest', async () => {
    const { all, unlocked } = locked(
      { [letter.docNumber]: lockBy(priya), [lease.docNumber]: lockBy(helen), [plan.docNumber]: lockBy(helen) },
      { ...admin, [`DELETE /v1/documents/${plan.docNumber}/checkout`]: problem(409, 'locked') },
    )
    await renderApp('/folders/7', all)
    await select(/Letter/, /Plan/)
    fireEvent.contextMenu(await row(/Lease/))
    await userEvent.click(within(await screen.findByRole('menu', { name: 'Actions for 3 documents' })).getByRole('menuitem', { name: 'Unlock…' }))

    // The question names the two Helen locked, not the administrator's own, and the button counts all three
    const asking = await question('Unlock 3 Documents?')
    const when = formatDateAndTime(since)!
    expect(within(asking).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      `${lease.name}: Helen Ashcombe locked it on ${when.date} at ${when.time}.`,
      `${plan.name}: Helen Ashcombe locked it on ${when.date} at ${when.time}.`,
    ])
    expect(within(asking).getByText("Once they're unlocked, anyone who can edit them can check them out.")).toBeTruthy()
    await userEvent.click(within(asking).getByRole('button', { name: 'Unlock 3 Documents' }))

    const refusals = await screen.findByRole('dialog', { name: "Some Documents Weren't Unlocked" })
    expect(within(refusals).getAllByRole('listitem').map((item) => item.textContent)).toEqual([`${plan.name}: It's locked.`])
    expect(unlocked.map((one) => one.docNumber)).toEqual([letter.docNumber, lease.docNumber])
    expect(await screen.findByText('Unlocked 2 documents')).toBeTruthy()
  })

  it('offers no Unlock for a selection with anything but a lock the person may take off', async () => {
    const { all } = locked({ [letter.docNumber]: lockBy(priya) })
    await renderApp('/folders/7', all)
    await select(/Letter/, /Lease/)
    fireEvent.contextMenu(await row(/Letter/))
    expect((await menuNames()).filter((name) => /Unlock/.test(name ?? ''))).toEqual([])
  })
})
