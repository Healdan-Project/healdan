// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { documentSettings, settingsRoutes, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

type A = adminComponents['schemas']
type Sent = { body?: unknown }

// axe runs once for each state drawn. jsdom draws no colours, so the two themes' colours aren't checked here: every colour
// is a token, which test/colours.test.ts checks on each surface of both themes, and the phase's browser spec runs axe in
// the light theme and the dark one.

const main = () => screen.getByRole('main')
const field = (name: string) => within(main()).getByRole('textbox', { name }) as HTMLInputElement
const button = (name: string) => within(main()).getByRole('button', { name })
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null
/** What a field's description says: its unit, its hint and any problem, as a screen reader reads them after its name */
const described = (element: HTMLElement) =>
  (element.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .filter(Boolean)
    .map((id) => document.getElementById(id)?.textContent)
    .join(' ')

const MB = 1024 ** 2

async function openDocuments(routes: Routes = {}) {
  const rendered = await renderApp('/settings/documents', { ...settingsRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1, name: 'Documents' })
  // The page once it's read
  await within(main()).findByRole('button', { name: 'Save' })
  return rendered
}

describe('Settings > Documents', () => {
  it('opens at /admin/settings/documents: each number with its unit, and what 0 means where it means something', async () => {
    const { view } = await openDocuments()
    expect(within(main()).getAllByRole('heading', { level: 2 }).map((one) => one.textContent)).toEqual(['Filing', 'Copying, Downloading and Removing'])
    expect(field('Largest File').value).toBe('100')
    expect(described(field('Largest File'))).toBe('MB A bigger upload is refused.')
    expect(field('File Types Refused').value).toBe('exe, bat, cmd, scr, js')
    expect(field('Largest Office File to Preview').value).toBe('50')
    expect(described(field('Largest Office File to Preview'))).toBe('MB 0 means no limit.')
    expect(field('Copy To… Takes at Most').value).toBe('50')
    expect(described(field('Copy To… Takes at Most'))).toBe('documents')
    expect(field('Download as ZIP Takes at Most').value).toBe('500')
    expect(described(field('Download as ZIP Takes at Most'))).toBe('documents')
    // Bytes on the server, MB here
    expect(field('A ZIP Holds at Most').value).toBe('2048')
    expect(described(field('A ZIP Holds at Most'))).toBe("MB Of files, before they're zipped.")
    expect(field('Removed Items Kept').value).toBe('30')
    expect(described(field('Removed Items Kept'))).toBe('days After that the nightly job destroys them.')
    await expectNoAxeViolations(view.container)
  })

  it('says before Save what a save would refuse, beside the field, and greys Save', async () => {
    const { view } = await openDocuments()
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '0')
    expect(described(field('Largest File'))).toContain('Enter 1 or more.')
    await userEvent.clear(field('Removed Items Kept'))
    await userEvent.type(field('Removed Items Kept'), '400')
    expect(described(field('Removed Items Kept'))).toContain('Enter a number from 1 to 365.')
    await userEvent.clear(field('Copy To… Takes at Most'))
    await userEvent.type(field('Copy To… Takes at Most'), '2.5')
    expect(described(field('Copy To… Takes at Most'))).toContain('Enter a whole number.')
    await userEvent.clear(field('File Types Refused'))
    await userEvent.type(field('File Types Refused'), 'exe, .bat')
    expect(described(field('File Types Refused'))).toContain('Write each type without a dot or a space, such as exe.')
    expect(isDisabled(button('Save'))).toBe(true)
    await expectNoAxeViolations(view.container)
  })

  it('takes digits only, with one decimal point, and no more than the server holds', async () => {
    await openDocuments()
    // A sign, an exponent, hex, a thousands comma: none is a number here
    for (const typed of ['0x10', '1e3', '+5', '1,000', '1.2.3']) {
      await userEvent.clear(field('Largest File'))
      await userEvent.type(field('Largest File'), typed)
      expect(described(field('Largest File'))).toContain('Enter 1 or more.')
    }
    await userEvent.clear(field('Largest Office File to Preview'))
    await userEvent.type(field('Largest Office File to Preview'), '-0')
    expect(described(field('Largest Office File to Preview'))).toContain('Enter 0 or more.')
    // Past what the server's whole number holds, which it would refuse with no field named
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '99999999999')
    expect(described(field('Largest File'))).toContain('Enter a number from 1 to 2,147,483,647.')
    await userEvent.clear(field('Copy To… Takes at Most'))
    await userEvent.type(field('Copy To… Takes at Most'), '2147483648')
    expect(described(field('Copy To… Takes at Most'))).toContain('Enter a number from 1 to 2,147,483,647.')
    // The ZIP's MB, as many as its bytes stay exact
    await userEvent.clear(field('A ZIP Holds at Most'))
    await userEvent.type(field('A ZIP Holds at Most'), '8589934592')
    expect(described(field('A ZIP Holds at Most'))).toContain('Enter a number from 1 to 8,589,934,591.')
    expect(isDisabled(button('Save'))).toBe(true)
    // A decimal point where the unit is the server's own says the number must be whole
    await userEvent.clear(field('A ZIP Holds at Most'))
    await userEvent.type(field('A ZIP Holds at Most'), '1.5')
    expect(described(field('A ZIP Holds at Most'))).not.toContain('Enter')
    await userEvent.clear(field('Largest File'))
    await userEvent.type(field('Largest File'), '2147483647')
    await userEvent.clear(field('Copy To… Takes at Most'))
    await userEvent.type(field('Copy To… Takes at Most'), '60')
    await userEvent.clear(field('Largest Office File to Preview'))
    await userEvent.type(field('Largest Office File to Preview'), '0')
    expect(isDisabled(button('Save'))).toBe(false)
  })

  it('sends the whole page: the types as a list, the ZIP size in bytes', async () => {
    const sent: unknown[] = []
    await openDocuments({ 'PUT /v1/admin/settings/documents': ({ body }: Sent) => (sent.push(body), body) })
    await userEvent.clear(field('File Types Refused'))
    await userEvent.type(field('File Types Refused'), 'exe,  msi ,')
    await userEvent.clear(field('A ZIP Holds at Most'))
    await userEvent.type(field('A ZIP Holds at Most'), '512')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(sent).toHaveLength(1))
    expect(sent[0]).toEqual({ ...documentSettings, refusedTypes: ['exe', 'msi'], zipMaxBytes: 512 * MB } satisfies A['DocumentSettings'])
    // What was typed stays as typed while it means what was saved
    await waitFor(() => expect(isDisabled(button('Save'))).toBe(true))
    expect(field('File Types Refused').value).toBe('exe,  msi ,')
  })

  it('leaves the ZIP size as stored when only another field changes, even where it is no whole MB', async () => {
    const sent: unknown[] = []
    const odd = { ...documentSettings, zipMaxBytes: 1500000 }
    await openDocuments({ 'GET /v1/admin/settings/documents': odd, 'PUT /v1/admin/settings/documents': ({ body }: Sent) => (sent.push(body), body) })
    expect(field('A ZIP Holds at Most').value).toBe('1.43')
    await userEvent.clear(field('Removed Items Kept'))
    await userEvent.type(field('Removed Items Kept'), '60')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(sent).toHaveLength(1))
    expect((sent[0] as A['DocumentSettings']).zipMaxBytes).toBe(1500000)
  })
})
