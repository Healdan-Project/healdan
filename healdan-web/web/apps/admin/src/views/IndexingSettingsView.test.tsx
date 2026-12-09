// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { indexingSettings, problem, settingsFieldProblem, settingsRoutes, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

type A = adminComponents['schemas']
type Sent = { body?: unknown }

// axe runs once for each state drawn. jsdom draws no colours: test/colours.test.ts checks the tokens, and the phase's
// browser spec runs axe in both themes.

const main = () => screen.getByRole('main')
const field = (name: string) => within(main()).getByRole('textbox', { name }) as HTMLInputElement
const select = (name: string) => within(main()).getByRole('combobox', { name }) as HTMLSelectElement
const button = (name: string) => within(main()).getByRole('button', { name })
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null
/** What a field's description says: its unit, its hint and any problem, as a screen reader reads them after its name */
const described = (element: HTMLElement) =>
  (element.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .filter(Boolean)
    .map((id) => document.getElementById(id)?.textContent)
    .join(' ')

async function openIndexing(routes: Routes = {}) {
  const rendered = await renderApp('/settings/indexing', { ...settingsRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1, name: 'Indexing' })
  await within(main()).findByRole('button', { name: 'Save' })
  return rendered
}

describe('Settings > Indexing', () => {
  it('opens at /admin/settings/indexing: the patterns, the choice, each number with its unit, and what 0 means', async () => {
    const { view } = await openIndexing()
    expect(within(main()).getAllByRole('heading', { level: 2 }).map((one) => one.textContent)).toEqual(['Which Files Are Indexed', 'How Hard the Indexer Works'])
    expect(field('Index the Text of Files Named').value).toBe('')
    expect(described(field('Index the Text of Files Named'))).toContain('Empty means every file.')
    expect(field('But Never the Text of Files Named').value).toBe('*.exe, *.bin, *.iso')
    // What LogicalDOC's Indexer really does with an excluded file, and what a reindex does (Phase 4's final review)
    expect(described(field('But Never the Text of Files Named'))).toContain("LogicalDOC's Indexer sets such a file to Skip, so search doesn't find it at all.")
    expect(described(field('But Never the Text of Files Named'))).toContain('A reindex or Try Again that reaches it first indexes it by its name, Class and other properties, never its text.')
    const unreadable = select("When a File's Text Can't Be Read")
    expect(unreadable.value).toBe('retry')
    expect([...unreadable.options].map((option) => option.textContent)).toEqual(['Try It Again at Each Indexer Run', 'Set It to Skip', 'Index It by Its Properties Alone'])
    expect(described(unreadable)).toContain("listed under Couldn't Be Indexed on Search Index")
    expect(field('Give Up on One File After').value).toBe('120')
    expect(described(field('Give Up on One File After'))).toContain('seconds')
    // Characters, not MB
    expect(field('Text Kept from One File').value).toBe('0')
    expect(described(field('Text Kept from One File'))).toBe('characters 0 means all of it. The rest of a longer text is left out of the index.')
    expect(field('Files Read at Once').value).toBe('2')
    expect(described(field('Files Read at Once'))).toContain("LogicalDOC's Indexer reads 5 at once at most, whatever the number.")
    // No restart while the server says none is needed
    expect(within(main()).queryByText('A change takes effect once the server restarts.')).toBeNull()
    await expectNoAxeViolations(view.container)
  })

  it('says a change applies from now on, and links to Reindex on Search Index', async () => {
    await openIndexing()
    expect(within(main()).getByText("A change applies to what's indexed from now on, not to the documents indexed already.")).toBeTruthy()
    const link = within(main()).getByRole('link', { name: 'Reindex on Search Index' })
    expect(link.getAttribute('href')).toBe('/admin/search-index?reindex=everything')
  })

  it('says a restart is needed for Files Read at Once only where the server says so', async () => {
    await openIndexing({ 'GET /v1/admin/settings/indexing': { ...indexingSettings, threadsNeedRestart: true } })
    expect(described(field('Files Read at Once'))).toContain('A change takes effect once the server restarts.')
  })

  it('says what each choice does as it is chosen', async () => {
    await openIndexing()
    await userEvent.selectOptions(select("When a File's Text Can't Be Read"), 'skip')
    expect(described(select("When a File's Text Can't Be Read"))).toContain("It's set to Skip: the Indexer stops trying it, and it isn't indexed.")
    await userEvent.selectOptions(select("When a File's Text Can't Be Read"), 'properties')
    expect(described(select("When a File's Text Can't Be Read"))).toContain("It's indexed by its name, Class and other properties, without its text.")
  })

  it('says before Save what a save would refuse, beside the field, and greys Save', async () => {
    const { view } = await openIndexing()
    await userEvent.clear(field('Give Up on One File After'))
    await userEvent.type(field('Give Up on One File After'), '5')
    expect(described(field('Give Up on One File After'))).toContain('Enter a number from 10 to 86,400.')
    await userEvent.clear(field('Files Read at Once'))
    await userEvent.type(field('Files Read at Once'), '9')
    expect(described(field('Files Read at Once'))).toContain('Enter a number from 1 to 8.')
    await userEvent.clear(field('Text Kept from One File'))
    await userEvent.type(field('Text Kept from One File'), '1.5')
    expect(described(field('Text Kept from One File'))).toContain('Enter a whole number.')
    expect(isDisabled(button('Save'))).toBe(true)
    await expectNoAxeViolations(view.container)
  })

  it("shows a stored time limit of 0, LogicalDOC's no limit, as what a save won't take", async () => {
    await openIndexing({ 'GET /v1/admin/settings/indexing': { ...indexingSettings, timeoutSeconds: 0 } })
    expect(field('Give Up on One File After').value).toBe('0')
    expect(described(field('Give Up on One File After'))).toContain("LogicalDOC is set to wait without limit, which Healdan doesn't save. Enter 10 seconds or more.")
  })

  it('shows a stored number of files read at once outside 1 to 8 as what a save won\'t take', async () => {
    await openIndexing({ 'GET /v1/admin/settings/indexing': { ...indexingSettings, threads: 12 } })
    expect(field('Files Read at Once').value).toBe('12')
    expect(described(field('Files Read at Once'))).toContain("LogicalDOC is set to read 12 at once, which Healdan doesn't save. Enter 1 to 8.")
    expect(isDisabled(button('Save'))).toBe(true)
    await userEvent.clear(field('Files Read at Once'))
    await userEvent.type(field('Files Read at Once'), '4')
    expect(isDisabled(button('Save'))).toBe(false)
  })

  it("says the server's sentence above Save when the override file sets a key the save changes, what was typed kept", async () => {
    const sentence = 'context-override.properties sets default.parser.timeout, which takes the place of what this page saves, so nothing was saved. Change it there.'
    const { view } = await openIndexing({ 'PUT /v1/admin/settings/indexing': problem(409, 'refused', sentence) })
    await userEvent.clear(field('Give Up on One File After'))
    await userEvent.type(field('Give Up on One File After'), '300')
    await userEvent.click(button('Save'))
    expect(await within(main()).findByText(sentence)).toBeTruthy()
    expect(field('Give Up on One File After').value).toBe('300')
    await expectNoAxeViolations(view.container)
  })

  it('sends the whole page but threadsNeedRestart, the patterns as typed', async () => {
    const sent: unknown[] = []
    await openIndexing({ 'PUT /v1/admin/settings/indexing': ({ body }: Sent) => (sent.push(body), { ...(body as object), threadsNeedRestart: false }) })
    await userEvent.type(field('Index the Text of Files Named'), '*.pdf, *.docx')
    await userEvent.selectOptions(select("When a File's Text Can't Be Read"), 'properties')
    await userEvent.clear(field('Give Up on One File After'))
    await userEvent.type(field('Give Up on One File After'), '300')
    await userEvent.clear(field('Text Kept from One File'))
    await userEvent.type(field('Text Kept from One File'), '1000000')
    await userEvent.clear(field('Files Read at Once'))
    await userEvent.type(field('Files Read at Once'), '4')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(sent).toHaveLength(1))
    expect(sent[0]).toEqual({
      includes: '*.pdf, *.docx',
      excludes: '*.exe, *.bin, *.iso',
      unreadable: 'properties',
      timeoutSeconds: 300,
      maxTextCharacters: 1000000,
      threads: 4,
    } satisfies A['IndexingSettingsChange'])
    expect(await screen.findByText('Saved the Indexing settings.')).toBeTruthy()
  })

  it("puts a refused pattern's sentence beside its field", async () => {
    const refused = settingsFieldProblem({ field: 'excludes', code: 'invalid', detail: 'A file pattern cannot contain characters Healdan can\'t keep.' })
    const { view } = await openIndexing({ 'PUT /v1/admin/settings/indexing': refused })
    await userEvent.type(field('But Never the Text of Files Named'), ', *.tmp')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(described(field('But Never the Text of Files Named'))).toContain("A file pattern cannot contain characters Healdan can't keep."))
    expect(within(main()).getByText("Nothing was saved. Put right what's said beside the fields.")).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })
})
