// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { LEVEL_SECRET_PART, LEVEL_SECRET_SENTENCE, logLevelRoutes, logRoutes, problem, signinAtDebug, storageAtDebug, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { serverLogSearch } from '../views/ServerLogView'

// axe runs once for each state drawn. jsdom draws no colours: test/colours.test.ts checks the tokens, and the phase's
// browser spec runs axe in both themes.

const main = () => screen.getByRole('main')
const table = () => within(main()).getByRole('table', { name: 'Parts at Another Level' })
/** The table's rows, each cell's text, a level as the select shows it */
const rows = () =>
  within(table())
    .getAllByRole('row')
    .slice(1)
    .map((row) =>
      [...row.children].map((cell) => {
        const select = cell.querySelector('select')
        return select ? select.selectedOptions[0]?.textContent : cell.textContent
      }),
    )

async function openLevels(routes: Routes = {}, path = '/server-log?tab=levels') {
  const rendered = await renderApp(path, { ...logRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1, name: 'Server Log' })
  await within(main()).findByRole('button', { name: 'Add a Part…' })
  return rendered
}

describe("The Server Log's Detail Levels tab", () => {
  it('is the second tab, its count in its name, in the address', async () => {
    const levels = logLevelRoutes([signinAtDebug, storageAtDebug])
    const { router } = await renderApp('/server-log', { ...logRoutes(), ...levels })
    await within(main()).findByRole('heading', { level: 1, name: 'Server Log' })
    await waitFor(() => expect(within(main()).getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['Log', 'Detail Levels (2 Changed)']))
    expect(within(main()).getByRole('tab', { name: 'Log' }).getAttribute('aria-selected')).toBe('true')
    await userEvent.click(within(main()).getByRole('tab', { name: 'Detail Levels (2 Changed)' }))
    expect(router.state.location.search).toEqual({ tab: 'levels' })
    expect(await within(main()).findByRole('button', { name: 'Add a Part…' })).toBeTruthy()
    // The log's own buttons are the Log tab's
    expect(within(main()).queryByRole('button', { name: 'Pause' })).toBeNull()
    expect(within(main()).queryByRole('button', { name: 'Download' })).toBeNull()
  })

  it('names the tab without a count while nothing is changed', async () => {
    await openLevels()
    expect(within(main()).getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['Log', 'Detail Levels'])
    expect(within(main()).getByText('Every part of the server is at the level it shipped with.')).toBeTruthy()
  })

  it('lists only the parts changed, each with its level, what it shipped as and Reset, under the caution', async () => {
    const { view } = await openLevels(logLevelRoutes([storageAtDebug, signinAtDebug, { logger: 'org.apache', level: 'WARN', shipped: null, skipped: null }]))
    await waitFor(() => expect(rows()).toHaveLength(3))
    expect(rows()).toEqual([
      ['com.logicaldoc.healdan.signin', 'Debug', 'Info', 'Reset'],
      ['com.logicaldoc.healdan.storage', 'Debug', 'Info', 'Reset'],
      ['org.apache', 'Warning', 'Not known', 'Reset'],
    ])
    const level = within(table()).getByRole('combobox', { name: 'Level of com.logicaldoc.healdan.signin' }) as HTMLSelectElement
    // Nothing quieter than Error is offered
    expect([...level.options].map((option) => option.textContent)).toEqual(['Error', 'Warning', 'Info', 'Debug', 'Trace'])
    expect(within(main()).getByText(/Debug and Trace write far more to the log/).textContent).toContain('A level lasts across restarts until it\'s reset')
    // Not only secrets: what people search for and what documents say (Phase 4's final review)
    expect(within(main()).getByText(/Debug and Trace write far more to the log/).textContent).toContain('the words people search for')
    expect(within(main()).getByText(/Turn up one part of the server/).textContent).toBe('Turn up one part of the server while you chase a fault. The other parts keep their levels.')
    expect(within(main()).getByText(/Some parts can't be set to Debug or Trace/).textContent).toContain('passwords, session IDs or tickets')
    await expectNoAxeViolations(view.container)
  })

  it('changes a level at once, and Reset puts a part back as it shipped', async () => {
    const levels = logLevelRoutes([signinAtDebug])
    const { api } = await openLevels(levels)
    await waitFor(() => expect(rows()).toHaveLength(1))
    await userEvent.selectOptions(within(table()).getByRole('combobox', { name: 'Level of com.logicaldoc.healdan.signin' }), 'TRACE')
    await waitFor(() => expect(levels.items()).toEqual([{ ...signinAtDebug, level: 'TRACE' }]))
    expect(api.callsTo('PUT /v1/admin/log/levels/*').map((call) => [call.path, call.body])).toEqual([['/v1/admin/log/levels/com.logicaldoc.healdan.signin', { level: 'TRACE' }]])
    expect(await screen.findByText('com.logicaldoc.healdan.signin is now at Trace.')).toBeTruthy()
    await userEvent.click(within(table()).getByRole('button', { name: 'Reset com.logicaldoc.healdan.signin' }))
    await waitFor(() => expect(within(main()).queryByRole('table', { name: 'Parts at Another Level' })).toBeNull())
    expect(api.callsTo('DELETE /v1/admin/log/levels/*').map((call) => call.path)).toEqual(['/v1/admin/log/levels/com.logicaldoc.healdan.signin'])
    expect(within(main()).getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['Log', 'Detail Levels'])
    // The focus goes to Add a Part…, as the row it was in has gone
    expect(document.activeElement).toBe(within(main()).getByRole('button', { name: 'Add a Part…' }))
  })

  it('keeps the focus on Reset when a reset fails, the row still there', async () => {
    await openLevels({ ...logLevelRoutes([signinAtDebug]), 'DELETE /v1/admin/log/levels/*': () => problem(500, 'internal') })
    await waitFor(() => expect(rows()).toHaveLength(1))
    const reset = within(table()).getByRole('button', { name: 'Reset com.logicaldoc.healdan.signin' })
    await userEvent.click(reset)
    expect(await within(main()).findByText(/Something went wrong/)).toBeTruthy()
    expect(rows()).toEqual([['com.logicaldoc.healdan.signin', 'Debug', 'Info', 'Reset']])
    await waitFor(() => expect(document.activeElement).toBe(within(table()).getByRole('button', { name: 'Reset com.logicaldoc.healdan.signin' })))
  })

  it('offers no Debug or Trace for a part whose name has no dot', async () => {
    await openLevels(logLevelRoutes([{ logger: 'org', level: 'WARN', shipped: 'INFO', skipped: null }]))
    await waitFor(() => expect(rows()).toHaveLength(1))
    const level = within(table()).getByRole('combobox', { name: 'Level of org' }) as HTMLSelectElement
    expect([...level.options].map((option) => option.textContent)).toEqual(['Error', 'Warning', 'Info'])
  })

  it("Add a Part… suggests Healdan's packages and adds one at the level chosen, Debug to begin with", async () => {
    const levels = logLevelRoutes()
    const { view } = await openLevels(levels)
    await userEvent.click(within(main()).getByRole('button', { name: 'Add a Part…' }))
    const dialog = screen.getByRole('dialog', { name: 'Add a Part' })
    const suggestions = within(dialog).getByRole('group', { name: "Healdan's Parts" })
    expect(within(suggestions).getAllByRole('button').map((one) => one.textContent)).toContain('com.logicaldoc.healdan.signin')
    const level = within(dialog).getByRole('combobox', { name: 'Level' }) as HTMLSelectElement
    expect(level.value).toBe('DEBUG')
    expect([...level.options].map((option) => option.value)).toEqual(['ERROR', 'WARN', 'INFO', 'DEBUG', 'TRACE'])
    await expectNoAxeViolations(view.container)
    await userEvent.click(within(suggestions).getByRole('button', { name: 'com.logicaldoc.healdan.signin' }))
    expect((within(dialog).getByRole('textbox', { name: /Part of the Server/ }) as HTMLInputElement).value).toBe('com.logicaldoc.healdan.signin')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Add a Part' })).toBeNull())
    expect(levels.items()).toEqual([{ logger: 'com.logicaldoc.healdan.signin', level: 'DEBUG', shipped: 'INFO', skipped: null }])
    await waitFor(() => expect(rows()).toEqual([['com.logicaldoc.healdan.signin', 'Debug', 'Info', 'Reset']]))
    expect(within(main()).getByRole('tab', { name: 'Detail Levels (1 Changed)' })).toBeTruthy()
  })

  it("says before Add what the server wouldn't take as a part's name", async () => {
    await openLevels(logLevelRoutes())
    await userEvent.click(within(main()).getByRole('button', { name: 'Add a Part…' }))
    const dialog = screen.getByRole('dialog', { name: 'Add a Part' })
    const name = within(dialog).getByRole('textbox', { name: /Part of the Server/ })
    const add = within(dialog).getByRole('button', { name: 'Add' })
    expect(add.getAttribute('disabled')).not.toBeNull()
    await userEvent.type(name, 'ROOT')
    expect(name.getAttribute('aria-describedby')?.split(' ').map((id) => document.getElementById(id)?.textContent).join(' ')).toContain("The whole server can't be set here.")
    await userEvent.clear(name)
    await userEvent.type(name, 'com..logicaldoc')
    expect(within(dialog).getByText(/Write a package or class name/)).toBeTruthy()
    expect(add.getAttribute('disabled')).not.toBeNull()
    await userEvent.clear(name)
    await userEvent.type(name, `a.${'b'.repeat(244)}`)
    expect(within(dialog).getByText('Use 245 characters at most.')).toBeTruthy()
    await userEvent.clear(name)
    await userEvent.type(name, 'com.example.Outer$Inner')
    expect(add.getAttribute('disabled')).toBeNull()
    // Debug and Trace on a name with no dot, which covers too much of the server; Info is taken
    await userEvent.clear(name)
    await userEvent.type(name, 'org')
    expect(within(dialog).getByText('A name with no dot covers too much of the server for Debug or Trace. Name a narrower part, such as com.logicaldoc.healdan.')).toBeTruthy()
    expect(add.getAttribute('disabled')).not.toBeNull()
    await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Level' }), 'INFO')
    expect(within(dialog).queryByText(/A name with no dot/)).toBeNull()
    expect(add.getAttribute('disabled')).toBeNull()
  })

  it("says the server's sentence when a part would write secrets at that level, and keeps the dialog open", async () => {
    const levels = logLevelRoutes()
    await openLevels(levels)
    await userEvent.click(within(main()).getByRole('button', { name: 'Add a Part…' }))
    const dialog = screen.getByRole('dialog', { name: 'Add a Part' })
    await userEvent.type(within(dialog).getByRole('textbox', { name: /Part of the Server/ }), LEVEL_SECRET_PART)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add' }))
    expect(await within(dialog).findByText(LEVEL_SECRET_SENTENCE)).toBeTruthy()
    expect(levels.items()).toEqual([])
  })

  it("says the server's sentence beside the list when a row's level is refused", async () => {
    await openLevels(logLevelRoutes([{ logger: LEVEL_SECRET_PART, level: 'INFO', shipped: 'INFO', skipped: null }]))
    await waitFor(() => expect(rows()).toHaveLength(1))
    await userEvent.selectOptions(within(table()).getByRole('combobox', { name: `Level of ${LEVEL_SECRET_PART}` }), 'DEBUG')
    expect(await within(main()).findByText(LEVEL_SECRET_SENTENCE)).toBeTruthy()
    // The row shows the level the server holds
    expect(rows()).toEqual([[LEVEL_SECRET_PART, 'Info', 'Info', 'Reset']])
  })

  it('holds every row and Add a Part… while a change is on its way, so no two answers can cross', async () => {
    const levels = logLevelRoutes([signinAtDebug, storageAtDebug])
    let answer!: () => void
    const held = new Promise<void>((resolve) => {
      answer = resolve
    })
    const put = levels['PUT /v1/admin/log/levels/*'] as (request: { params: string[]; body?: unknown }) => unknown
    await openLevels({ ...levels, 'PUT /v1/admin/log/levels/*': async (request: { params: string[]; body?: unknown }) => held.then(() => put(request)) })
    await waitFor(() => expect(rows()).toHaveLength(2))
    await userEvent.selectOptions(within(table()).getByRole('combobox', { name: 'Level of com.logicaldoc.healdan.signin' }), 'TRACE')
    await waitFor(() => expect(within(table()).getByRole('combobox', { name: 'Level of com.logicaldoc.healdan.storage' }).matches(':disabled')).toBe(true))
    expect((within(table()).getByRole('button', { name: 'Reset com.logicaldoc.healdan.storage' }) as HTMLButtonElement).disabled).toBe(true)
    expect((within(main()).getByRole('button', { name: 'Add a Part…' }) as HTMLButtonElement).disabled).toBe(true)
    answer()
    await waitFor(() => expect(within(table()).getByRole('combobox', { name: 'Level of com.logicaldoc.healdan.storage' }).matches(':disabled')).toBe(false))
    expect(levels.items().find((one) => one.logger === 'com.logicaldoc.healdan.signin')?.level).toBe('TRACE')
  })

  it("lists a kept level the server now skips with the server's reason, and Reset removes it", async () => {
    const skipped = { logger: LEVEL_SECRET_PART, level: 'DEBUG' as const, shipped: 'INFO', skipped: LEVEL_SECRET_SENTENCE }
    const levels = logLevelRoutes([skipped])
    await openLevels(levels)
    await waitFor(() => expect(rows()).toHaveLength(1))
    expect(rows()[0]?.[0]).toBe(`${LEVEL_SECRET_PART}Not in effect: ${LEVEL_SECRET_SENTENCE} Reset removes it.`)
    await userEvent.click(within(table()).getByRole('button', { name: `Reset ${LEVEL_SECRET_PART}` }))
    await waitFor(() => expect(levels.items()).toEqual([]))
  })

  it('says a part added at the level it already has was already there, as the server changes nothing', async () => {
    const levels = logLevelRoutes([signinAtDebug])
    await openLevels(levels)
    await waitFor(() => expect(rows()).toHaveLength(1))
    await userEvent.click(within(main()).getByRole('button', { name: 'Add a Part…' }))
    const dialog = screen.getByRole('dialog', { name: 'Add a Part' })
    await userEvent.type(within(dialog).getByRole('textbox', { name: /Part of the Server/ }), 'com.logicaldoc.healdan.signin')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add' }))
    expect(await screen.findByText('com.logicaldoc.healdan.signin was already at Debug.')).toBeTruthy()
    expect(screen.queryByText('com.logicaldoc.healdan.signin is now at Debug.')).toBeNull()
  })

  it('reads the tab from the address, leaving out anything else', () => {
    expect(serverLogSearch({ tab: 'levels' })).toEqual({ tab: 'levels' })
    expect(serverLogSearch({ tab: 'log' })).toEqual({})
  })
})
