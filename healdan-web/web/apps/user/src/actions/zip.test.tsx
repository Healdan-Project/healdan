// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { components } from '@healdan/api'
import { addRow, drafts, lease, letter, plan, routes, row, select, toolbar } from '../organising/testing'
import { children, problem, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { ZIP_MOST, zipRule } from './download'
import { launchDownload } from './launch'

type S = components['schemas']

// Download as ZIP (user app gaps spec 8.4): the toolbar's Download icon, for several items or a folder, asks the server what
// the archive would hold first, then starts it as one more download through the hidden frame, and says what it took.

beforeEach(() => vi.mocked(launchDownload).mockClear())

const download = async (name: string) => within(await toolbar()).getByRole('button', { name })

/** Routes whose ZIP plan answers `plan`, or what `over` gives it */
function zipRoutes(answer: S['ZipPlan'] | unknown = { name: 'Documents.zip', documents: 3, bytes: 4096, leftOut: 0 }, over: Routes = {}) {
  return routes({ 'GET /v1/zip/plan': answer, ...over }).all
}

describe('the Download icon', () => {
  it('downloads one document as it always has, with no plan asked for', async () => {
    const { api } = await renderApp('/folders/7', zipRoutes())
    await select(/Lease/)
    await userEvent.click(await download('Download'))

    expect(launchDownload).toHaveBeenCalledExactlyOnceWith('/api/v1/documents/10432/content', expect.any(Function))
    expect(api.callsTo('GET /v1/zip/plan')).toHaveLength(0)
  })

  it('is Download as ZIP for several, asks for the plan, then starts the ZIP with the same query and says what it took', async () => {
    const { api } = await renderApp('/folders/7', zipRoutes())
    await select(/Letter/, /Plan/)
    const button = await download('Download as ZIP')
    expect(button.hasAttribute('disabled')).toBe(false)
    await userEvent.click(button)

    await waitFor(() => expect(launchDownload).toHaveBeenCalledOnce())
    const numbers = [letter, lease, plan].map((one) => String(one.docNumber))
    expect(api.callsTo('GET /v1/zip/plan').map((call) => call.query)).toEqual([{ doc: numbers }])
    expect(launchDownload).toHaveBeenCalledWith(`/api/v1/zip?${numbers.map((n) => `doc=${n}`).join('&')}`, expect.any(Function), expect.any(Function))
    expect(await screen.findByText('Downloaded Documents.zip: 3 documents')).toBeTruthy()
  })

  it('takes a folder with the documents, each folder by its id', async () => {
    const { api } = await renderApp('/folders/7', zipRoutes())
    await select(/Lease/)
    await addRow(/Drafts/)
    await userEvent.click(await download('Download as ZIP'))

    await waitFor(() => expect(launchDownload).toHaveBeenCalledOnce())
    expect(api.callsTo('GET /v1/zip/plan').map((call) => call.query)).toEqual([{ doc: ['10432'], folder: ['8'] }])
    expect(launchDownload).toHaveBeenCalledWith('/api/v1/zip?doc=10432&folder=8', expect.any(Function), expect.any(Function))
  })

  it('says how many were left out, as the plan counts them', async () => {
    await renderApp('/folders/7', zipRoutes({ name: 'Documents.zip', documents: 2, bytes: 4096, leftOut: 1 }))
    await select(/Letter/, /Plan/)
    await userEvent.click(await download('Download as ZIP'))

    expect(await screen.findByText("Downloaded Documents.zip: 2 documents. 1 was left out, as you can't download it.")).toBeTruthy()
  })

  it('is greyed out with a folder the person has no Export on, and its name says why', async () => {
    const noExport = { ...drafts, canExport: false }
    const { api } = await renderApp('/folders/7', zipRoutes(undefined, { 'GET /v1/folders/7/children': children([noExport, letter, lease, plan]) }))
    await select(/Lease/)
    await addRow(/Drafts/)

    const button = await download('Download as ZIP: you need the Export permission on Drafts')
    expect(button.hasAttribute('disabled')).toBe(true)
    expect(api.callsTo('GET /v1/zip/plan')).toHaveLength(0)
  })

  it("says the plan's refusal in its own words, and starts nothing", async () => {
    const tooLarge = problem(413, 'too-large', 'A ZIP can take at most 1,000 documents, and this selection holds more that you can download.')
    await renderApp('/folders/7', zipRoutes(tooLarge))
    await select(/Letter/, /Plan/)
    await userEvent.click(await download('Download as ZIP'))

    expect(await screen.findByText('A ZIP can take at most 1,000 documents, and this selection holds more that you can download.')).toBeTruthy()
    expect(launchDownload).not.toHaveBeenCalled()
  })

  it('shows the signed-out page, and nothing else, when the plan finds the session has ended', async () => {
    await renderApp('/folders/7', zipRoutes(problem(401, 'unauthenticated')))
    await select(/Letter/, /Plan/)
    await userEvent.click(await download('Download as ZIP'))

    // The API client hands the 401 to the signed-out state, whose page says so itself: no toast says it again
    expect(await screen.findByRole('heading', { level: 1, name: "You've been signed out." })).toBeTruthy()
    expect(screen.queryByRole('region', { name: 'Notifications' })).toBeNull()
    expect(launchDownload).not.toHaveBeenCalled()
  })

  it('says something went wrong when the plan gets no answer, and starts nothing', async () => {
    await renderApp(
      '/folders/7',
      zipRoutes(() => {
        throw new TypeError('Failed to fetch')
      }),
    )
    await select(/Letter/, /Plan/)
    await userEvent.click(await download('Download as ZIP'))

    expect(await screen.findByText('Something went wrong.')).toBeTruthy()
    expect(screen.queryByText(/^Downloaded/)).toBeNull()
    expect(launchDownload).not.toHaveBeenCalled()
  })

  it("says a refusal the ZIP's frame shows, as the app says a download's", async () => {
    await renderApp('/folders/7', zipRoutes())
    await select(/Letter/, /Plan/)
    await userEvent.click(await download('Download as ZIP'))
    await waitFor(() => expect(launchDownload).toHaveBeenCalledOnce())

    // What launchDownload hands on when the server answers the frame a problem in place of the archive
    const onRefused = vi.mocked(launchDownload).mock.lastCall?.[2]
    act(() => onRefused?.(problem(503, 'storage-unreachable')))
    expect(await screen.findByText('Files are unavailable for now. Try again in a few minutes.')).toBeTruthy()
  })
})

describe('Download as ZIP in the menus', () => {
  it("is a folder row's, after Copy To…, and downloads the folder alone", async () => {
    const { api } = await renderApp('/folders/7', zipRoutes({ name: 'Drafts.zip', documents: 11, bytes: 4096, leftOut: 0 }))
    fireEvent.contextMenu(await row(/Drafts/))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Download as ZIP' }))

    await waitFor(() => expect(launchDownload).toHaveBeenCalledOnce())
    expect(api.callsTo('GET /v1/zip/plan').map((call) => call.query)).toEqual([{ folder: ['8'] }])
    expect(launchDownload).toHaveBeenCalledWith('/api/v1/zip?folder=8', expect.any(Function), expect.any(Function))
    expect(await screen.findByText('Downloaded Drafts.zip: 11 documents')).toBeTruthy()
  })

  it("is greyed out on a folder's menu without Export, named by why", async () => {
    await renderApp('/folders/7', zipRoutes(undefined, { 'GET /v1/folders/7/children': children([{ ...drafts, canExport: false }, letter, lease, plan]) }))
    fireEvent.contextMenu(await row(/Drafts/))
    const item = await screen.findByRole('menuitem', { name: 'Download as ZIP: you need the Export permission on Drafts' })
    expect(item.getAttribute('aria-disabled')).toBe('true')
  })
  it("is in a matter's own folder's heading ⋯, which has no Move To… or Delete, so the matter can be downloaded whole", async () => {
    const { api } = await renderApp('/folders/110', zipRoutes({ name: 'Charter Dispute.zip', documents: 40, bytes: 4096, leftOut: 0 }, { 'GET /v1/folders/110/children': children([]) }))
    fireEvent.click(await within(screen.getByRole('main')).findByRole('button', { name: 'More for 1001.1 – Charter Dispute' }))
    expect(within(await screen.findByRole('menu')).getAllByRole('menuitem').map((one) => one.textContent)).toEqual(['Rename', 'Download as ZIP', 'Permissions…'])
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Download as ZIP' }))

    await waitFor(() => expect(launchDownload).toHaveBeenCalledOnce())
    expect(api.callsTo('GET /v1/zip/plan').map((call) => call.query)).toEqual([{ folder: ['110'] }])
  })
})

describe('zipRule', () => {
  const documents = (count: number) => Array.from({ length: count }, (_, i) => ({ docNumber: 10000 + i, canOpen: true }))

  it(`takes up to ${ZIP_MOST} items, and says to select fewer or their folder beyond`, () => {
    expect(zipRule({ documents: documents(ZIP_MOST), folders: [] })).toEqual({ label: 'Download as ZIP', isDisabled: false })
    expect(zipRule({ documents: documents(ZIP_MOST), folders: [{ id: 8, name: 'Drafts', kind: 'folder', canExport: true }] })).toEqual({
      label: 'Download as ZIP: select 200 or fewer, or their folder',
      isDisabled: true,
    })
  })

  it('names the first folder without Export', () => {
    const folders = [
      { id: 8, name: 'Drafts', kind: 'folder' as const, canExport: true },
      { id: 9, name: 'Old Drafts', kind: 'folder' as const, canExport: false },
    ]
    expect(zipRule({ documents: [], folders })).toEqual({ label: 'Download as ZIP: you need the Export permission on Old Drafts', isDisabled: true })
  })

  it('leaves a search folder out, as the server does, and is greyed out when nothing else could go in', () => {
    const search = { id: 20, name: 'Unsigned', kind: 'searchFolder' as const, canExport: false }
    expect(zipRule({ documents: documents(1), folders: [search] })).toEqual({ label: 'Download as ZIP', isDisabled: false })
    expect(zipRule({ documents: [], folders: [search] })).toEqual({ label: 'Download as ZIP', isDisabled: true })
    expect(zipRule({ documents: [{ docNumber: 1, canOpen: false }, { docNumber: 2, canOpen: false }], folders: [] })).toEqual({ label: 'Download as ZIP', isDisabled: true })
  })
})
