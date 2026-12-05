// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { launch, launchDownload } from '../actions/launch'
import { expectNoAxeViolations } from '../test/axe'
import { tooltipOf } from '../test/tooltip'
import { detailsRoutes } from '../test/details'
import { children, document, folder, type Routes } from '../test/fakeApi'
import { resetPdf } from '../test/fakePdf'
import { pdfResponse } from '../test/renderPreview'
import { renderApp } from '../test/renderApp'

vi.mock('./pdfEngine', () => import('../test/fakePdf'))

beforeEach(() => {
  resetPdf()
  vi.mocked(launch).mockClear()
  vi.mocked(launchDownload).mockClear()
})

// Seven documents in a folder, # 10391 the fourth
const docs = ['Alpha', 'Bravo', 'Charlie', 'Delta', 'Echo', 'Foxtrot', 'Golf'].map((name, i) => document({ docNumber: 10388 + i, name: `${name}.pdf` }))

function routes(over: Routes = {}): Routes {
  return {
    'GET /v1/folders/7': folder({ id: 7, name: 'Correspondence' }),
    'GET /v1/folders/7/children': children(docs),
    'GET /v1/documents/*/preview': () => pdfResponse(),
    ...Object.assign({}, ...docs.map((doc) => detailsRoutes(doc))),
    ...over,
  }
}

const row = (name: string) => screen.findByRole('row', { name: new RegExp(name) })
const quickLook = (name: string) => screen.findByRole('dialog', { name: `Quick Look: ${name}` })

/** Space on the row, as a person at the keyboard does it */
async function spaceOn(name: string) {
  const target = await row(name)
  target.focus()
  fireEvent.keyDown(target, { key: ' ' })
  return target
}

describe('QuickLook', () => {
  it('opens on Space over the app, with the name, the place in the list and the doc #', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')

    const dialog = await quickLook('Delta.pdf')
    expect(within(dialog).getByText('Delta.pdf')).toBeTruthy()
    expect(within(dialog).getByText('4 of 7')).toBeTruthy()
    expect(within(dialog).getByText('# 10391')).toBeTruthy()
    // The page is drawn in it
    expect(await within(dialog).findByText('Page 1 of 3')).toBeTruthy()
  })

  it('selects the row it opens on, if another was selected', async () => {
    const { router } = await renderApp('/folders/7?sel=10388', routes())
    await spaceOn('Charlie.pdf')

    await quickLook('Charlie.pdf')
    await waitFor(() => expect(router.state.location.search).toMatchObject({ sel: '10390' }))
  })

  it('moves through the list with ‹ and ›, the selection with it', async () => {
    const { router } = await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')
    const dialog = await quickLook('Delta.pdf')

    fireEvent.click(within(dialog).getByRole('button', { name: 'Next Document' }))
    await quickLook('Echo.pdf')
    expect(screen.getByText('5 of 7')).toBeTruthy()
    expect(router.state.location.search).toMatchObject({ sel: '10392' })

    fireEvent.click(screen.getByRole('button', { name: 'Previous Document' }))
    fireEvent.click(screen.getByRole('button', { name: 'Previous Document' }))
    await quickLook('Charlie.pdf')
    expect(screen.getByText('3 of 7')).toBeTruthy()
  })

  it('moves with the arrow keys too, and stops at the ends of the list', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    await spaceOn('Alpha.pdf')
    const dialog = await quickLook('Alpha.pdf')
    expect((within(dialog).getByRole('button', { name: 'Previous Document' }) as HTMLButtonElement).disabled).toBe(true)

    fireEvent.keyDown(dialog, { key: 'ArrowRight' })
    await quickLook('Bravo.pdf')
    fireEvent.keyDown(screen.getByRole('dialog'), { key: 'ArrowDown' })
    await quickLook('Charlie.pdf')
    fireEvent.keyDown(screen.getByRole('dialog'), { key: 'ArrowLeft' })
    await quickLook('Bravo.pdf')
    fireEvent.keyDown(screen.getByRole('dialog'), { key: 'ArrowUp' })
    await quickLook('Alpha.pdf')
    // Nothing before the first
    fireEvent.keyDown(screen.getByRole('dialog'), { key: 'ArrowLeft' })
    expect(screen.getByRole('dialog', { name: 'Quick Look: Alpha.pdf' })).toBeTruthy()
  })

  it('loads the next page at the end of the loaded rows, and moves on when it comes', async () => {
    const first = docs.slice(0, 3)
    const { api } = await renderApp(
      '/folders/7?sel=10390',
      routes({
        'GET /v1/folders/7/children': ({ query }: { query?: Record<string, unknown> }) =>
          query?.offset ? children(docs.slice(3, 5), { offset: 3, total: 5, documents: 5 }) : children(first, { total: 5, documents: 5 }),
      }),
    )
    await spaceOn('Charlie.pdf')
    const dialog = await quickLook('Charlie.pdf')
    expect(within(dialog).getByText('3 of 5')).toBeTruthy()

    fireEvent.click(within(dialog).getByRole('button', { name: 'Next Document' }))

    await quickLook('Delta.pdf')
    expect(screen.getByText('4 of 5')).toBeTruthy()
    expect(api.callsTo('GET /v1/folders/7/children').some((call) => call.query?.offset === 3)).toBe(true)
  })

  it('closes on Space and on Esc, and the focus is back on the row', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    const target = await spaceOn('Delta.pdf')
    const dialog = await quickLook('Delta.pdf')

    fireEvent.keyDown(dialog, { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await waitFor(() => expect(target.contains(window.document.activeElement)).toBe(true))

    target.focus()
    fireEvent.keyDown(target, { key: ' ' })
    fireEvent.keyDown(await quickLook('Delta.pdf'), { key: ' ' })
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await waitFor(() => expect(target.contains(window.document.activeElement)).toBe(true))
  })

  it('puts the focus on the row it ended on, when it was walked away from', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')
    fireEvent.keyDown(await quickLook('Delta.pdf'), { key: 'ArrowRight' })
    fireEvent.keyDown(await quickLook('Echo.pdf'), { key: 'Escape' })

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    const echo = await row('Echo.pdf')
    await waitFor(() => expect(echo.contains(window.document.activeElement)).toBe(true))
  })

  it('has Open and Download, which work as the details panel\'s do', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')
    const dialog = await quickLook('Delta.pdf')

    await userEvent.click(within(dialog).getByRole('button', { name: 'Open' }))
    expect(launch).toHaveBeenLastCalledWith(`healdan://open/10391?server=${window.location.host}`)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Download' }))
    expect(launchDownload).toHaveBeenLastCalledWith('/api/v1/documents/10391/content', expect.any(Function))
  })

  // Web polish spec 5.2: the details' are icons now, but Quick Look's keep their words
  it("keeps Quick Look's Open and Download labelled", async () => {
    await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')
    const dialog = await quickLook('Delta.pdf')
    expect(within(dialog).getByRole('button', { name: 'Open' }).textContent).toBe('Open')
    expect(within(dialog).getByRole('button', { name: 'Download' }).textContent).toBe('Download')
  })

  it('shows the helper notice above Quick Look, outside what the dialog hides, with its link and dismiss reachable', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')
    const dialog = await quickLook('Delta.pdf')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Open' }))

    const link = await screen.findByRole('link', { name: 'install the Healdan Helper' })
    expect(link.closest('[aria-hidden="true"], [inert]')).toBeNull()
    expect(link.parentElement?.textContent).toBe('If nothing opened, install the Healdan Helper.')
    expect(dialog.contains(link)).toBe(false)
    link.focus()
    expect(window.document.activeElement).toBe(link)
    const dismiss = within(screen.getByRole('region', { name: 'Notifications' })).getByRole('button', { name: 'Dismiss' })
    dismiss.focus()
    expect(window.document.activeElement).toBe(dismiss)
    // Each is found by role, so a screen reader reaches them too
    expect(screen.getByRole('link', { name: 'install the Healdan Helper' })).toBeTruthy()
  })

  it('previews a version from the details, and downloads that version; Open is for the current file only', async () => {
    const { api } = await renderApp('/folders/7?sel=10391', routes())
    // The versions are in the details' Versions tab
    await userEvent.click(await screen.findByRole('tab', { name: /^Versions/ }))
    // 2.0 is under version 2's newest row, 2.1
    await userEvent.click(await screen.findByRole('button', { name: '1 Earlier in Version 2' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Preview Version 2' }))

    const dialog = await quickLook('Delta.pdf')
    expect(within(dialog).getByText('Version 2')).toBeTruthy()
    await waitFor(() => expect(api.callsTo('GET /v1/documents/10391/preview').map((call) => call.query)).toContainEqual({ version: '2.0' }))
    expect((within(dialog).getByRole('button', { name: 'Open' }) as HTMLButtonElement).disabled).toBe(true)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Download' }))
    expect(launchDownload).toHaveBeenLastCalledWith('/api/v1/documents/10391/content?version=2.0', expect.any(Function))
  })

  it('docks as the reading pane in the right region', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')
    const dialog = await quickLook('Delta.pdf')

    fireEvent.click(within(dialog).getByRole('button', { name: 'Open as Reading Pane' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    const pane = await screen.findByRole('region', { name: 'Preview' })
    expect(await within(pane).findByText('Page 1 of 3')).toBeTruthy()
    expect(within(pane).getByRole('heading', { name: 'Delta.pdf' })).toBeTruthy()
  })

  it('opens from the details panel’s Preview and the toolbar’s', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    const panel = await screen.findByRole('region', { name: 'Details' })
    fireEvent.click(await within(panel).findByRole('button', { name: 'Preview' }))
    fireEvent.keyDown(await quickLook('Delta.pdf'), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())

    const toolbar = await screen.findByRole('toolbar', { name: 'Folder Actions' })
    fireEvent.click(within(toolbar).getByRole('button', { name: /Preview/ }))
    await quickLook('Delta.pdf')
  })

  it('closes when the address changes under it, and does not come back when a list mounts', async () => {
    const { router } = await renderApp('/folders/7?sel=10391', routes({ 'GET /v1/documents/recent': { items: docs, offset: 0, limit: 50, total: 7 } }))
    await spaceOn('Delta.pdf')
    await quickLook('Delta.pdf')

    await router.navigate({ to: '/recent/$kind', params: { kind: 'documents' } })
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await screen.findByRole('heading', { name: 'Recent Documents' })
    await router.navigate({ to: '/folders/$id', params: { id: '7' } })
    await row('Delta.pdf')
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  it('stays open as the walk changes the selection in the address', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    await spaceOn('Alpha.pdf')
    fireEvent.keyDown(await quickLook('Alpha.pdf'), { key: 'ArrowRight' })
    await quickLook('Bravo.pdf')
  })

  it('puts the focus on the selected row after docking from the details panel, whose button the pane replaced', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    const panel = await screen.findByRole('region', { name: 'Details' })
    fireEvent.click(await within(panel).findByRole('button', { name: 'Preview' }))
    fireEvent.click(within(await quickLook('Delta.pdf')).getByRole('button', { name: 'Open as Reading Pane' }))
    await screen.findByRole('region', { name: 'Preview' })
    const target = await row('Delta.pdf')
    await waitFor(() => expect(target.contains(window.document.activeElement)).toBe(true))
  })

  it('does not open on a folder', async () => {
    await renderApp('/folders/7', routes({ 'GET /v1/folders/7/children': children([folder({ id: 8, name: 'Drafts' }), ...docs]) }))
    const target = await row('Drafts')
    target.focus()
    fireEvent.keyDown(target, { key: ' ' })
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  it('passes axe', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')
    const dialog = await quickLook('Delta.pdf')
    await within(dialog).findByText('Page 1 of 3')
    await expectNoAxeViolations(window.document.body)
  })

  // Web polish spec 5.3: every icon-only button is named in a tooltip, and Esc still closes Quick Look in one press
  it('names its icon buttons in tooltips', async () => {
    await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')
    const dialog = await quickLook('Delta.pdf')
    for (const name of ['Previous Document', 'Next Document', 'Open as Reading Pane', 'Close Quick Look']) {
      expect(await tooltipOf(within(dialog).getByRole('button', { name }))).toBe(name)
    }
  })

  it("closes on one Esc while the dock button's tooltip shows", async () => {
    await renderApp('/folders/7?sel=10391', routes())
    await spaceOn('Delta.pdf')
    const dialog = await quickLook('Delta.pdf')
    const dock = within(dialog).getByRole('button', { name: 'Open as Reading Pane' })
    act(() => dock.focus())
    await userEvent.keyboard('{Shift>}{Tab}{/Shift}{Tab}')
    expect(window.document.activeElement).toBe(dock)
    expect(await screen.findByRole('tooltip', { hidden: true })).toBeTruthy()
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })
})
