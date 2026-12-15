// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { formatDateTime } from '@healdan/ui'
import { expectNoAxeViolations } from '../../../ui/src/test/axe'
import { versionRow } from '../test/details'
import detailsCss from './details.module.css?raw'
import { Versions } from './Versions'

const row = (version: string, over: Parameters<typeof versionRow>[0] = {}) =>
  versionRow({ version, fileVersion: version, kind: version.endsWith('.0') ? 'version' : 'snapshot', ...over })

// Version 2 with a save, a change of properties and a rename after it; version 1 with nothing after it
const rows = [
  row('2.3', { fileVersion: '2.1', event: 'event.renamed', comment: 'New name' }),
  row('2.2', { fileVersion: '2.1', event: 'event.changed' }),
  row('2.1', { by: { id: 5, name: 'Priya Nair' } }),
  row('2.0'),
  row('1.0', { by: null, date: null }),
]

const versionsList = () => screen.getAllByRole('list')[0]!
// The versions' own rows, as the collapsed list shows them
const groups = () => within(versionsList()).getAllByRole('listitem').filter((item) => item.parentElement === versionsList())
const disclosure = (name: RegExp | string) => screen.getByRole('button', { name })
const marked = () => Array.from(document.querySelectorAll('[aria-current="true"]'))

describe('Versions', () => {
  it('shows each version once, with its newest row', () => {
    render(<Versions versions={rows} />)

    expect(groups()).toHaveLength(2)
    expect(groups()[0]!.textContent).toMatch(/^Version 2Latest 2\.3/)
    expect(groups()[0]!.textContent).toContain('Renamed')
    expect(groups()[0]!.textContent).toContain('New name')
    // A version with no snapshots has no disclosure, and says no "Latest"
    expect(groups()[1]!.textContent).toBe('Version 1')
  })

  it('opens and closes a version on its disclosure, its earlier rows newest first', async () => {
    render(<Versions versions={rows} />)
    const button = disclosure('3 Earlier in Version 2')
    expect(button.getAttribute('aria-expanded')).toBe('false')
    expect(screen.getAllByRole('list')).toHaveLength(1)

    await userEvent.click(button)
    expect(button.getAttribute('aria-expanded')).toBe('true')
    const earlier = document.getElementById(button.getAttribute('aria-controls')!)!
    const items = within(earlier).getAllByRole('listitem')
    expect(items.map((item) => within(item).getByText(/^Version /).textContent)).toEqual(['Version 2.2', 'Version 2.1', 'Version 2'])
    expect(items[0]!.textContent).toContain('Properties Changed')
    expect(items[1]!.textContent).toContain('Priya Nair')
    expect(items[1]!.textContent).not.toContain('Changed')

    await userEvent.click(button)
    expect(button.getAttribute('aria-expanded')).toBe('false')
    expect(screen.getAllByRole('list')).toHaveLength(1)
  })

  it("names an earlier row's actions by its number", async () => {
    const preview = vi.fn()
    render(<Versions versions={rows} onPreview={preview} onDownload={vi.fn()} />)
    await userEvent.click(disclosure('3 Earlier in Version 2'))

    await userEvent.click(screen.getByRole('button', { name: 'Preview Version 2.1' }))
    expect(preview).toHaveBeenCalledWith('2.1')
    expect(screen.getByRole('button', { name: 'Download Version 2' })).toBeTruthy()
  })

  it('says what a row that kept the file did, by its event, and names the file for any other', () => {
    render(<Versions versions={[row('3.2', { fileVersion: '3.0', event: 'event.moved' }), row('3.1', { fileVersion: '3.0', event: 'event.restored' }), row('3.0')]} />)
    fireEvent.click(disclosure('2 Earlier in Version 3'))

    expect(groups()[0]!.textContent).toContain('Moved')
    expect(screen.getByText('Same File as 3')).toBeTruthy()
  })

  it('marks the version asked for, on the version when it is the newest row', () => {
    render(<Versions versions={rows} selected="2.3" />)

    expect(marked()).toHaveLength(1)
    expect(marked()[0]!.textContent).toMatch(/^Version 2Latest 2\.3/)
    expect(disclosure('3 Earlier in Version 2').getAttribute('aria-expanded')).toBe('false')
  })

  it('opens the version of an earlier row asked for, and marks that row', () => {
    render(<Versions versions={rows} selected="2.1" />)

    expect(disclosure('3 Earlier in Version 2').getAttribute('aria-expanded')).toBe('true')
    expect(marked()).toHaveLength(1)
    expect(within(marked()[0] as HTMLElement).getByText(/^Version /).textContent).toBe('Version 2.1')
  })

  it('opens it once the row has come on a later page', () => {
    const { rerender } = render(<Versions versions={rows.slice(0, 3)} selected="2.0" onShowMore={vi.fn()} />)
    expect(marked()).toHaveLength(0)

    rerender(<Versions versions={rows} selected="2.0" />)
    expect(disclosure('3 Earlier in Version 2').getAttribute('aria-expanded')).toBe('true')
    expect(within(marked()[0] as HTMLElement).getByText(/^Version /).textContent).toBe('Version 2')
  })

  it('marks none when none is asked for', () => {
    render(<Versions versions={rows} />)

    expect(marked()).toHaveLength(0)
  })

  it('says the last version may have more while more are to load, and loads them as it opens', async () => {
    const more = vi.fn()
    const { rerender } = render(<Versions versions={rows.slice(0, 3)} onShowMore={more} />)

    const button = disclosure('2+ Earlier in Version 2')
    await userEvent.click(button)
    expect(more).toHaveBeenCalledTimes(1)

    // Closing it asks nothing
    await userEvent.click(button)
    expect(more).toHaveBeenCalledTimes(1)

    rerender(<Versions versions={rows} />)
    expect(disclosure('3 Earlier in Version 2')).toBeTruthy()
  })

  it('offers the disclosure on a last version whose earlier rows are all still to come', () => {
    render(<Versions versions={rows.slice(0, 1)} onShowMore={vi.fn()} />)

    expect(disclosure('Earlier in Version 2')).toBeTruthy()
  })

  it('counts exactly, and loads nothing, for a version whose first row has come, though more are to load', async () => {
    const more = vi.fn()
    render(<Versions versions={rows} onShowMore={more} />)

    await userEvent.click(disclosure('3 Earlier in Version 2'))
    expect(more).not.toHaveBeenCalled()
    // Version 1 is 1.0 alone: nothing earlier can come
    expect(within(groups()[1]!).queryByRole('button', { name: /Earlier/ })).toBeNull()
  })

  it('says any version whose first row has not come may have more, not just the last', () => {
    // Dates that disagree with the numbers: 2.0 is on a page still to load, after 1.0
    render(<Versions versions={[row('2.2'), row('1.1'), row('2.1'), row('1.0')]} onShowMore={vi.fn()} />)

    expect(disclosure('1+ Earlier in Version 2')).toBeTruthy()
    expect(disclosure('1 Earlier in Version 1')).toBeTruthy()
  })

  it('points the disclosure at no list while it has nothing to show', async () => {
    render(<Versions versions={rows.slice(0, 1)} onShowMore={vi.fn()} loading />)
    const button = disclosure('Earlier in Version 2')

    await userEvent.click(button)
    expect(button.getAttribute('aria-expanded')).toBe('true')
    expect(button.getAttribute('aria-controls')).toBeNull()
  })

  it("leaves the focus on the version's row when its disclosure goes, as nothing more of it came", async () => {
    const { rerender } = render(<Versions versions={rows.slice(0, 1)} onShowMore={vi.fn()} />)
    await userEvent.click(disclosure('Earlier in Version 2'))

    // The last page came with nothing of version 2: its 2.0 was deleted
    rerender(<Versions versions={rows.slice(0, 1)} />)
    expect(screen.queryByRole('button', { name: /Earlier/ })).toBeNull()
    expect(document.activeElement).toBe(groups()[0]!.firstElementChild)
  })

  it("marks the version's own row while the row asked for is in it, closed", async () => {
    render(<Versions versions={rows} selected="2.1" />)

    await userEvent.click(disclosure('3 Earlier in Version 2'))
    expect(marked()).toHaveLength(1)
    expect(marked()[0]!.textContent).toMatch(/^Version 2Latest 2\.3/)
  })

  it('names the file for an event named like an object property', () => {
    render(<Versions versions={[row('3.1', { fileVersion: '3.0', event: 'toString' }), row('3.0')]} />)

    expect(groups()[0]!.textContent).toContain('Same File as 3')
  })

  it('says so when the next page did not come, keeping the rows it has', () => {
    render(<Versions versions={rows} onShowMore={vi.fn()} moreFailed />)

    expect(groups()).toHaveLength(2)
    expect(screen.getByText("The rest of the versions aren't available right now.")).toBeTruthy()
  })

  it('offers more when there are more, and says it is loading them', () => {
    const more = vi.fn()
    const { rerender } = render(<Versions versions={rows} onShowMore={more} />)
    fireEvent.click(screen.getByRole('button', { name: 'Show More Versions' }))
    expect(more).toHaveBeenCalledTimes(1)

    // Pending while the page comes, not disabled, so a button that has the focus keeps it, and a press asks nothing
    rerender(<Versions versions={rows} onShowMore={more} loading />)
    const button = screen.getByRole('button', { name: /^Show More Versions/ })
    expect((button as HTMLButtonElement).disabled).toBe(false)
    fireEvent.click(button)
    expect(more).toHaveBeenCalledTimes(1)
  })

  it('leaves the focus on the first version the last page brought, as Show More Versions goes', async () => {
    const { rerender } = render(<Versions versions={rows.slice(0, 4)} onShowMore={vi.fn()} />)
    await userEvent.click(screen.getByRole('button', { name: 'Show More Versions' }))
    rerender(<Versions versions={rows.slice(0, 4)} onShowMore={vi.fn()} loading />)
    expect(document.activeElement?.textContent).toMatch(/^Show More Versions/)

    rerender(<Versions versions={rows} />)
    expect(screen.queryByRole('button', { name: /^Show More Versions/ })).toBeNull()
    expect(document.activeElement).toBe(groups()[1]!.firstElementChild)
  })

  it('leaves it on the first version the last page brought when something else asked for that page', () => {
    // A # loading on to its row (useVersions) asks for pages by itself, while the button may have the focus
    const { rerender } = render(<Versions versions={rows.slice(0, 1)} onShowMore={vi.fn()} />)
    screen.getByRole('button', { name: 'Show More Versions' }).focus()
    rerender(<Versions versions={rows.slice(0, 4)} onShowMore={vi.fn()} />)

    rerender(<Versions versions={rows} />)
    expect(document.activeElement).toBe(groups()[1]!.firstElementChild)
  })

  it('leaves it on the last version there was when the last page only added to it', async () => {
    const { rerender } = render(<Versions versions={rows.slice(0, 2)} onShowMore={vi.fn()} />)
    await userEvent.click(screen.getByRole('button', { name: 'Show More Versions' }))

    rerender(<Versions versions={rows.slice(0, 4)} />)
    expect(document.activeElement).toBe(groups()[0]!.firstElementChild)
  })

  it('says so when there is nothing', () => {
    render(<Versions versions={[]} />)

    expect(screen.getByText('No versions yet.')).toBeTruthy()
  })

  // Web polish spec 7: the same rows drawn as a timeline
  it('tags the newest version Current, and no other', () => {
    render(<Versions versions={rows} />)
    const current = within(groups()[0]!).getByText('Current')
    expect(getComputedStyle(current).backgroundColor).toBe('rgb(211, 228, 246)')
    expect(getComputedStyle(current).color).toBe('rgb(10, 79, 148)')
    expect(within(groups()[1]!).queryByText('Current')).toBeNull()
  })

  it("keeps Latest n.m beside a version whose newest row isn't n.0", () => {
    render(<Versions versions={rows} />)
    expect(within(groups()[0]!).getByText('Latest 2.3')).toBeTruthy()
    expect(within(groups()[1]!).queryByText(/^Latest/)).toBeNull()
  })

  it('shows who as initials and a name, and when on the line below', () => {
    render(<Versions versions={[row('1.0', { by: { id: 7, name: 'Helen Ashcombe' } })]} />)
    const item = groups()[0]!
    const circle = within(item).getByText('HA')
    expect(circle.getAttribute('aria-hidden')).toBe('true')
    expect(getComputedStyle(circle).backgroundColor).toBe('rgb(211, 228, 246)')
    const name = within(item).getByText('Helen Ashcombe')
    const when = within(item).getByText(formatDateTime('2026-09-29T09:40:00Z'))
    // The date is under the name, in the same block beside the circle
    expect(name.parentElement).toBe(when.parentElement)
    expect(name.nextElementSibling).toBe(when)
    expect(getComputedStyle(when).color).toBe('rgb(110, 110, 115)')
  })

  it('draws no circle for a row with no person', () => {
    render(<Versions versions={[row('1.0', { by: null })]} />)
    expect(groups()[0]!.querySelector('[aria-hidden="true"][class*="versionAvatar"]')).toBeNull()
    expect(within(groups()[0]!).getByText(formatDateTime('2026-09-29T09:40:00Z'))).toBeTruthy()
  })

  it('tags a row that kept the file', () => {
    render(<Versions versions={rows} />)
    const tag = within(groups()[0]!).getByText('Renamed')
    expect(getComputedStyle(tag).fontStyle).toBe('normal')
    expect(getComputedStyle(tag).backgroundColor).toBe('rgb(221, 231, 242)')
    expect(getComputedStyle(tag).color).toBe('rgb(29, 29, 31)')
  })

  it('names its Preview and Download icons by the row', async () => {
    const user = userEvent.setup()
    render(<Versions versions={rows} onPreview={vi.fn()} onDownload={vi.fn()} canOpen={false} />)
    const preview = within(groups()[0]!).getByRole('button', { name: 'Preview Version 2.3' })
    expect(preview.textContent).toBe('')
    expect(preview.querySelector('.tabler-icon-eye')).toBeTruthy()
    await user.hover(preview)
    expect((await screen.findByRole('tooltip', {}, { timeout: 2000 })).textContent).toBe('Preview Version 2.3')
    await user.unhover(preview)
    const download = within(groups()[0]!).getByRole('button', { name: 'Download Version 2.3' })
    expect(download.hasAttribute('disabled')).toBe(true)
    await user.hover(download.parentElement!)
    await waitFor(() => expect(screen.getByRole('tooltip').textContent).toBe('Download Version 2.3'), { timeout: 2000 })
  })

  it('shows a comment as a note', () => {
    render(<Versions versions={rows} />)
    const note = within(groups()[0]!).getByText('New name')
    expect(getComputedStyle(note).backgroundColor).toBe('rgb(245, 248, 252)')
    expect(detailsCss).toMatch(/\.versionComment\s*\{[^}]*box-shadow:\s*inset 3px 0 0 var\(--hd-hover-edge\)/)
  })

  it("marks the row a # named with the selection's colours", async () => {
    const { unmount } = render(<Versions versions={rows} selected="2.1" />)
    expect(getComputedStyle(marked()[0]!).backgroundColor).toBe('rgb(219, 233, 248)')
    expect(detailsCss).toMatch(/\.version\[aria-current='true'\]\s*\{[^}]*box-shadow:\s*inset 3px 0 0 var\(--hd-selection-edge\)/)
    // While its version is closed, on the version's own row
    await userEvent.click(disclosure('3 Earlier in Version 2'))
    expect(getComputedStyle(marked()[0]!).backgroundColor).toBe('rgb(219, 233, 248)')
    unmount()
  })

  it('draws the disclosure in the accent', () => {
    render(<Versions versions={rows} />)
    expect(getComputedStyle(disclosure('3 Earlier in Version 2')).color).toBe('rgb(12, 105, 192)')
  })

  // The selection's face holds --hd-text only (tokens.css): on the row a # named, the disclosure takes it
  it('draws the disclosure in the text colour on the row a # named', () => {
    render(<Versions versions={rows} selected="2.3" />)
    expect(getComputedStyle(disclosure('3 Earlier in Version 2')).color).toBe('rgb(29, 29, 31)')
  })

  it("fills the newest version's dot", () => {
    expect(detailsCss).toMatch(/\.versionGroup::before\s*\{(?=[^}]*border:\s*2px solid var\(--hd-accent-text\))(?=[^}]*border-radius:\s*50%)/)
    expect(detailsCss).toMatch(/\.versionNewest::before\s*\{[^}]*background:\s*var\(--hd-accent-text\)/)
    render(<Versions versions={rows} />)
    expect(groups()[0]!.className).toContain('versionNewest')
    expect(groups()[1]!.className).not.toContain('versionNewest')
  })

  it('passes axe, open and closed', async () => {
    const { container } = render(<Versions versions={rows} selected="2.1" onPreview={vi.fn()} onDownload={vi.fn()} onShowMore={vi.fn()} canRestore onRestore={vi.fn()} />)
    await expectNoAxeViolations(container)
    await userEvent.click(disclosure('3 Earlier in Version 2'))
    await expectNoAxeViolations(container)
  })
})

// Spec 5.3: Restore This Version, an icon on each earlier version and the row's right-click menu
describe('Versions, restoring', () => {
  const three = [row('3.0'), row('2.0', { by: { id: 8, name: 'Chris Doyle' } }), row('1.0')]
  const actions = { onPreview: vi.fn(), onDownload: vi.fn() }
  const menuItems = (menu: HTMLElement) => within(menu).getAllByRole('menuitem').map((item) => item.textContent)

  it('offers Restore on each earlier version, after Preview and Download, and never on the current one', async () => {
    const restore = vi.fn()
    render(<Versions versions={three} {...actions} canRestore onRestore={restore} />)

    expect(within(groups()[0]!).queryByRole('button', { name: /^Restore/ })).toBeNull()
    const button = within(groups()[1]!).getByRole('button', { name: 'Restore Version 2' })
    expect(within(groups()[1]!).getAllByRole('button').map((each) => each.getAttribute('aria-label'))).toEqual(['Preview Version 2', 'Download Version 2', 'Restore Version 2'])
    expect(button.querySelector('.tabler-icon-restore')).toBeTruthy()
    expect(within(groups()[2]!).getByRole('button', { name: 'Restore Version 1' })).toBeTruthy()

    await userEvent.click(button)
    expect(restore).toHaveBeenCalledWith(three[1])
  })

  it('never offers it on a row that kept the current file', async () => {
    // 2.3, 2.2 and 2.1 all hold file 2.1, the document's current one; 2.0 and 1.0 hold others
    render(<Versions versions={rows} {...actions} canRestore currentFileVersion="2.1" onRestore={vi.fn()} />)
    await userEvent.click(disclosure('3 Earlier in Version 2'))

    expect(screen.queryByRole('button', { name: /^Restore Version 2\.\d/ })).toBeNull()
    // The rename at the top holds it too
    expect(within(groups()[0]!.firstElementChild as HTMLElement).queryByRole('button', { name: /^Restore/ })).toBeNull()
    expect(screen.getByRole('button', { name: 'Restore Version 2' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Restore Version 1' })).toBeTruthy()
  })

  it("takes the current file from the document, which stays right while the newest version's row hasn't come", () => {
    // A restore answered Version 4, and the timeline hasn't been read again: Version 3 no longer holds the current file
    render(<Versions versions={three} {...actions} canRestore currentFileVersion="4.0" onRestore={vi.fn()} />)

    expect(within(groups()[0]!).getByRole('button', { name: 'Restore Version 3' })).toBeTruthy()
    expect(within(groups()[1]!).getByRole('button', { name: 'Restore Version 2' })).toBeTruthy()
  })

  it('never offers it on the newest row when the timeline was read after the document', () => {
    // Someone saved Version 3, which the timeline shows and the document, read before, doesn't
    render(<Versions versions={three} {...actions} canRestore currentFileVersion="2.0" onRestore={vi.fn()} />)

    expect(within(groups()[0]!).queryByRole('button', { name: /^Restore/ })).toBeNull()
    expect(within(groups()[1]!).queryByRole('button', { name: /^Restore/ })).toBeNull()
    expect(within(groups()[2]!).getByRole('button', { name: 'Restore Version 1' })).toBeTruthy()
  })

  it("takes the newest row's file as the current one when the document's isn't known", () => {
    render(<Versions versions={three} {...actions} canRestore onRestore={vi.fn()} />)

    expect(within(groups()[0]!).queryByRole('button', { name: /^Restore/ })).toBeNull()
    expect(within(groups()[1]!).getByRole('button', { name: 'Restore Version 2' })).toBeTruthy()
  })

  it('offers it on no row without canRestore', () => {
    render(<Versions versions={three} {...actions} canRestore={false} onRestore={vi.fn()} />)

    expect(screen.queryByRole('button', { name: /^Restore/ })).toBeNull()
  })

  it("opens a row's menu on a right-click, with Preview, Download and Restore This Version…", async () => {
    const restore = vi.fn()
    const preview = vi.fn()
    render(<Versions versions={three} onPreview={preview} onDownload={vi.fn()} canRestore onRestore={restore} />)

    fireEvent.contextMenu(within(groups()[1]!).getByText('Chris Doyle'))
    const menu = await screen.findByRole('menu', { name: 'Actions for Version 2' })
    expect(menuItems(menu)).toEqual(['Preview Version 2', 'Download Version 2', 'Restore This Version…'])
    expect(menu.querySelectorAll('[role="separator"]')).toHaveLength(1)

    await userEvent.click(within(menu).getByRole('menuitem', { name: 'Restore This Version…' }))
    expect(restore).toHaveBeenCalledWith(three[1])
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())

    fireEvent.contextMenu(within(groups()[2]!).getByText('Version 1'))
    await userEvent.click(within(await screen.findByRole('menu', { name: 'Actions for Version 1' })).getByRole('menuitem', { name: 'Preview Version 1' }))
    expect(preview).toHaveBeenCalledWith('1.0')
  })

  it("gives an earlier row the focus on a right-click, so Esc gives it back there", async () => {
    render(<Versions versions={rows} {...actions} canRestore currentFileVersion="2.1" onRestore={vi.fn()} />)
    await userEvent.click(disclosure('3 Earlier in Version 2'))
    const earlier = screen.getByText('Version 2.2').closest('li')!

    fireEvent.contextMenu(within(earlier).getByText('Properties Changed'))
    await screen.findByRole('menu', { name: 'Actions for Version 2.2' })

    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    await waitFor(() => expect(document.activeElement).toBe(earlier))
  })

  it('opens it by Shift+F10 on a focused row, its first item focused, and Esc gives the focus back', async () => {
    render(<Versions versions={three} {...actions} canRestore onRestore={vi.fn()} />)
    const preview = within(groups()[1]!).getByRole('button', { name: 'Preview Version 2' })
    preview.focus()

    await userEvent.keyboard('{Shift>}{F10}{/Shift}')
    const menu = await screen.findByRole('menu', { name: 'Actions for Version 2' })
    await waitFor(() => expect(document.activeElement).toBe(within(menu).getAllByRole('menuitem')[0]))

    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())
    await waitFor(() => expect(document.activeElement).toBe(preview))
  })

  it("has no Restore in the current row's menu, or in any without canRestore, and Download greyed out without canOpen", async () => {
    const { rerender } = render(<Versions versions={three} {...actions} canRestore onRestore={vi.fn()} />)
    fireEvent.contextMenu(within(groups()[0]!).getByText('Version 3'))
    expect(menuItems(await screen.findByRole('menu', { name: 'Actions for Version 3' }))).toEqual(['Preview Version 3', 'Download Version 3'])
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull())

    rerender(<Versions versions={three} {...actions} canOpen={false} canRestore={false} onRestore={vi.fn()} />)
    fireEvent.contextMenu(within(groups()[1]!).getByText('Version 2'))
    const menu = await screen.findByRole('menu', { name: 'Actions for Version 2' })
    expect(menuItems(menu)).toEqual(['Preview Version 2', 'Download Version 2'])
    expect(within(menu).getByRole('menuitem', { name: 'Download Version 2' }).getAttribute('aria-disabled')).toBe('true')
  })

  it('keeps the browser menu where the rows have no actions', () => {
    render(<Versions versions={three} />)

    // Not prevented: the browser's own menu shows
    expect(fireEvent.contextMenu(within(groups()[1]!).getByText('Version 2'))).toBe(true)
    expect(screen.queryByRole('menu')).toBeNull()
  })

  it('passes axe with its menu open', async () => {
    render(<Versions versions={three} {...actions} canRestore onRestore={vi.fn()} />)
    fireEvent.contextMenu(within(groups()[1]!).getByText('Version 2'))
    await expectNoAxeViolations(await screen.findByRole('menu'))
  })

  describe('with onPick', () => {
    const pickRows = [row('2.1'), row('2.0'), row('1.0')]
    const pickButton = (name: RegExp) => screen.getByRole('button', { name })

    it('draws each row as a button named by what it shows, pressed while selected, with no menu or action icons', () => {
      render(<Versions versions={pickRows} onPick={vi.fn()} selected="1.0" />)

      expect(screen.queryByRole('button', { name: /Preview|Download|Restore/ })).toBeNull()
      expect(pickButton(/^Version 2.*Latest 2\.1.*Current/).getAttribute('aria-pressed')).toBe('false')
      const one = pickButton(/^Version 1/)
      expect(one.getAttribute('aria-pressed')).toBe('true')
      expect(one.textContent).toContain('Jamie Clarke')
      fireEvent.contextMenu(one)
      expect(screen.queryByRole('menu')).toBeNull()
    })

    it('chooses a row by a click, Enter or Space', async () => {
      const user = userEvent.setup()
      const onPick = vi.fn()
      render(<Versions versions={pickRows} onPick={onPick} />)

      await user.click(pickButton(/^Version 1/))
      expect(onPick).toHaveBeenLastCalledWith(pickRows[2])
      await user.tab({ shift: true })
      await user.tab({ shift: true })
      expect(document.activeElement).toBe(pickButton(/^Version 2.*Latest/))
      await user.keyboard('{Enter}')
      expect(onPick).toHaveBeenLastCalledWith(pickRows[0])
      await user.keyboard(' ')
      expect(onPick).toHaveBeenCalledTimes(3)
    })

    it("doesn't choose a row when its disclosure is pressed, and picks an earlier row once it's open", async () => {
      const user = userEvent.setup()
      const onPick = vi.fn()
      render(<Versions versions={pickRows} onPick={onPick} />)

      await user.click(disclosure(/in Version 2/))
      expect(onPick).not.toHaveBeenCalled()
      const earlier = groups()[0]!.querySelector('ul')!
      await user.click(within(earlier).getByRole('button', { name: /^Version 2/ }))
      expect(onPick).toHaveBeenCalledWith(pickRows[1])
    })

    it("presses the version's button while it's closed on its selected earlier row", async () => {
      const user = userEvent.setup()
      render(<Versions versions={pickRows} onPick={vi.fn()} selected="2.0" />)

      await user.click(disclosure(/in Version 2/))
      expect(pickButton(/^Version 2.*Latest/).getAttribute('aria-pressed')).toBe('true')
    })

    it('shows the shared focus ring on a pick row, the earlier ones too', () => {
      expect(detailsCss).toMatch(/\.versionPick:focus-visible\s*\{(?=[^}]*outline:\s*var\(--hd-focus-outline\))(?=[^}]*outline-offset)/)
    })

    it('passes axe', async () => {
      const { container } = render(<Versions versions={pickRows} onPick={vi.fn()} selected="2.1" />)
      await expectNoAxeViolations(container)
    })
  })
})
