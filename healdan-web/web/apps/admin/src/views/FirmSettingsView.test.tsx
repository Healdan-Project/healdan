// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { firmSettings, settingsFieldProblem, settingsRoutes, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

type A = adminComponents['schemas']
type Sent = { body?: unknown }

// axe runs once for each state drawn. jsdom draws no colours, so the two themes' colours aren't checked here: every colour
// is a token, which test/colours.test.ts checks on each surface of both themes, and the phase's browser spec runs axe in
// the light theme and the dark one.

const main = () => screen.getByRole('main')
const field = (name: string) => within(main()).getByRole('textbox', { name }) as HTMLInputElement
const select = (name: string) => within(main()).getByRole('combobox', { name }) as HTMLSelectElement
const button = (name: string) => within(main()).getByRole('button', { name })
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null
const described = (element: HTMLElement) =>
  (element.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .filter(Boolean)
    .map((id) => document.getElementById(id)?.textContent)
    .join(' ')

async function openFirm(routes: Routes = {}) {
  const rendered = await renderApp('/settings/firm', { ...settingsRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1, name: 'Firm' })
  // The page once it's read
  await within(main()).findByRole('button', { name: 'Save' })
  return rendered
}

describe('Settings > Firm', () => {
  it('opens at /admin/settings/firm: what a matter is called, its numbers, the default Class, the next doc # and Recent', async () => {
    const { view } = await openFirm()
    expect(within(main()).getAllByRole('heading', { level: 2 }).map((one) => one.textContent)).toEqual(['What a Matter Is Called', 'Documents'])
    expect(field('One of Them').value).toBe('Matter')
    expect(field('Several').value).toBe('Matters')
    expect(select('Matter Numbers').value).toBe('PER_CLIENT')
    expect(within(select('Matter Numbers')).getAllByRole('option').map((one) => one.textContent)).toEqual(['Start Again for Each Client', 'Firm-Wide'])
    expect(described(select('Matter Numbers'))).toBe('Firm-wide is refused while two clients share a number.')
    expect(select('Default Class').value).toBe('Docs')
    expect(within(select('Default Class')).getAllByRole('option').map((one) => one.textContent)).toEqual(firmSettings.classOptions)
    const next = within(main()).getByRole('group', { name: 'Next Document Number' })
    expect(next.textContent).toContain('10,418')
    expect(described(next)).toBe('It can only go up.')
    expect(field('Recent Lists Look Back').value).toBe('30')
    expect(described(field('Recent Lists Look Back'))).toBe('days Recent Matters, Documents and Folders.')
    await expectNoAxeViolations(view.container)
  })

  it('says why firm-wide numbering is refused before Save, while two clients share a number', async () => {
    const { view } = await openFirm({ 'GET /v1/admin/settings/firm': { ...firmSettings, numberingClashes: ['1: 998.1, 999.1', '2: 998.2, 1001.2'] } satisfies A['FirmSettings'] })
    await userEvent.selectOptions(select('Matter Numbers'), 'SYSTEM_WIDE')
    expect(described(select('Matter Numbers'))).toContain('Firm-wide numbering is refused while two clients share a number. Shared now: 1: 998.1, 999.1; 2: 998.2, 1001.2.')
    expect(isDisabled(button('Save'))).toBe(true)
    await expectNoAxeViolations(view.container)
    await userEvent.selectOptions(select('Matter Numbers'), 'PER_CLIENT')
    expect(described(select('Matter Numbers'))).not.toContain('Shared now')
  })

  it('says a default Class that is no longer a Class, as stored, before Save', async () => {
    await openFirm({ 'GET /v1/admin/settings/firm': { ...firmSettings, defaultClass: 'Memos' } satisfies A['FirmSettings'] })
    expect(select('Default Class').value).toBe('Memos')
    expect(described(select('Default Class'))).toContain('Memos is no longer a Class. Choose another.')
    await userEvent.selectOptions(select('Default Class'), 'Docs')
    expect(described(select('Default Class'))).not.toContain('Memos')
    expect(isDisabled(button('Save'))).toBe(false)
  })

  it('takes any default Class where there are no Class options, as the server does', async () => {
    await openFirm({ 'GET /v1/admin/settings/firm': { ...firmSettings, classOptions: [], defaultClass: 'Docs' } satisfies A['FirmSettings'] })
    expect(select('Default Class').value).toBe('Docs')
    expect(described(select('Default Class'))).not.toContain('no longer a Class')
    await userEvent.clear(field('Recent Lists Look Back'))
    await userEvent.type(field('Recent Lists Look Back'), '60')
    expect(isDisabled(button('Save'))).toBe(false)
  })

  it('says labels and days a save would refuse', async () => {
    await openFirm()
    await userEvent.clear(field('One of Them'))
    expect(described(field('One of Them'))).toContain('This needs a value.')
    await userEvent.type(field('Several'), 'x'.repeat(50))
    expect(described(field('Several'))).toContain('Use 50 characters at most.')
    await userEvent.clear(field('Recent Lists Look Back'))
    await userEvent.type(field('Recent Lists Look Back'), '4000')
    expect(described(field('Recent Lists Look Back'))).toContain('Enter a number from 1 to 3,650.')
    expect(isDisabled(button('Save'))).toBe(true)
  })

  it('sends only what the page changes, never the next doc #, trimmed', async () => {
    const sent: unknown[] = []
    await openFirm({ 'PUT /v1/admin/settings/firm': ({ body }: Sent) => (sent.push(body), { ...firmSettings, ...(body as object) }) })
    await userEvent.clear(field('One of Them'))
    await userEvent.type(field('One of Them'), ' Case ')
    await userEvent.clear(field('Several'))
    await userEvent.type(field('Several'), 'Cases')
    await userEvent.selectOptions(select('Default Class'), 'Correspondence')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(sent).toHaveLength(1))
    expect(sent[0]).toEqual({ matterLabel: 'Case', matterLabelPlural: 'Cases', numbering: 'PER_CLIENT', defaultClass: 'Correspondence', recentDays: 30 } satisfies A['FirmSettingsChange'])
  })

  it("puts the server's refusal of the numbering beside it", async () => {
    await openFirm({
      'PUT /v1/admin/settings/firm': settingsFieldProblem({ field: 'numbering', code: 'invalid', detail: 'Two clients share matter number 3: 998.3, 1001.3.' }),
    })
    await userEvent.selectOptions(select('Matter Numbers'), 'SYSTEM_WIDE')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(described(select('Matter Numbers'))).toContain('Two clients share matter number 3: 998.3, 1001.3.'))
  })
})

describe('Raise…', () => {
  async function openRaise(routes: Routes = {}) {
    const rendered = await openFirm(routes)
    await userEvent.click(button('Raise…'))
    return { ...rendered, dialog: await screen.findByRole('dialog', { name: 'Raise the Next Document Number' }) }
  }

  it('asks for a higher number, says it cannot go down, then raises it and says so', async () => {
    const sent: unknown[] = []
    const { dialog, view } = await openRaise({ 'POST /v1/admin/settings/firm/next-document-number': ({ body }: Sent) => (sent.push(body), { nextDocumentNumber: 20000 }) })
    expect(dialog.textContent).toContain('The next document filed gets # 10,418 now.')
    expect(dialog.textContent).toContain("It can't go down again.")
    const to = within(dialog).getByRole('textbox', { name: 'New Next Document Number' })
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Raise' }))).toBe(true)
    await userEvent.type(to, '10418')
    expect(dialog.textContent).toContain('Enter a number above 10,418.')
    expect(isDisabled(within(dialog).getByRole('button', { name: 'Raise' }))).toBe(true)
    await expectNoAxeViolations(view.container)
    await userEvent.clear(to)
    await userEvent.type(to, '1000000000000')
    expect(dialog.textContent).toContain('Enter 999,999,999,999 or less.')
    // Digits only, as a Settings page's numbers: an exponent or hex isn't a number here
    for (const typed of ['1e5', '0x10000', '+20000']) {
      await userEvent.clear(to)
      await userEvent.type(to, typed)
      expect(dialog.textContent).toContain('Enter a number above 10,418.')
      expect(isDisabled(within(dialog).getByRole('button', { name: 'Raise' }))).toBe(true)
    }
    await userEvent.clear(to)
    await userEvent.type(to, '20000')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Raise to 20,000' }))
    await waitFor(() => expect(sent).toEqual([{ to: 20000 }]))
    expect(await screen.findByText('The next document number is now 20,000.')).toBeTruthy()
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(within(main()).getByRole('group', { name: 'Next Document Number' }).textContent).toContain('20,000')
  })

  it("puts the server's refusal of the number beside its field", async () => {
    const { dialog } = await openRaise({
      'POST /v1/admin/settings/firm/next-document-number': settingsFieldProblem({ field: 'to', code: 'out-of-range', detail: 'The next document number is 10,420 now: choose a higher one.' }),
    })
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'New Next Document Number' }), '10419')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Raise to 10,419' }))
    expect(await within(dialog).findByText('The next document number is 10,420 now: choose a higher one.')).toBeTruthy()
  })
})
