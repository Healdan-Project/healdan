// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { components } from '@healdan/api'
import { children, document as doc, folder, problem, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { correspondence, pleadings, routes, row, select, toolbar } from './testing'

type S = components['schemas']

// Copy To… (user app gaps spec 7.4): each item its own call, one after another; a toast that says where the copy went, with
// Show; what was refused in Refusals; and a folder's copy, whose one request can take a while, shown working until it answers.

interface Sent {
  path: string
  body: unknown
}

/** Routes whose copies answer as the server does, recording each request's path and body; `over` answers first */
function copyRoutes(over: Routes = {}) {
  const sent: Sent[] = []
  let next = 10600
  const base = routes({
    'GET /v1/folders/110/children': children([correspondence, pleadings]),
    'GET /v1/folders/113': pleadings,
    'GET /v1/folders/113/children': children([]),
    'POST /v1/documents/*/copy': ({ params, body }: { params: string[]; body?: unknown }) => {
      sent.push({ path: `/v1/documents/${params[0]}/copy`, body })
      const copy = doc({ docNumber: next++, name: 'Copy', folder: { id: 113, name: 'Pleadings', kind: 'folder' } })
      return { document: copy, linked: (body as { link?: boolean }).link === true } satisfies S['DocumentCopy']
    },
    ...over,
  })
  return { ...base, sent }
}

/** Opens Copy To… from More, chooses Pleadings in matter 1001.1, ticks the box when asked, and presses Copy Here */
async function copyToPleadings(title: string, { link = false, from = 'more' }: { link?: boolean; from?: 'more' | RegExp } = {}) {
  if (from === 'more') await userEvent.click(within(await toolbar()).getByRole('button', { name: 'More' }))
  else fireEvent.contextMenu(await row(from))
  await userEvent.click(await screen.findByRole('menuitem', { name: 'Copy To…' }))
  const dialog = await screen.findByRole('dialog', { name: title })
  await userEvent.click(await within(dialog).findByRole('button', { name: /1001\.1 – Charter Dispute/ }))
  await userEvent.click(await within(dialog).findByRole('button', { name: /^Pleadings/ }))
  await within(dialog).findByRole('heading', { name: 'Folders in Pleadings' })
  if (link) await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Link the copy to the original' }))
  const here = within(dialog).getByRole('button', { name: 'Copy Here' })
  await waitFor(() => expect(here.hasAttribute('disabled')).toBe(false))
  return here
}

/** The toast whose Show is the one asked for */
async function toastWith(href: string) {
  const show = (await screen.findAllByRole('link', { name: 'Show' })).find((one) => one.getAttribute('href') === href)
  expect(show, `a toast with Show to ${href}`).toBeTruthy()
  return show!.closest('[role="status"]')!.textContent
}

describe('Copy To…, for documents', () => {
  it('copies each document with its own call, in turn, and says where the copy went, with Show', async () => {
    const { all, sent } = copyRoutes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    await userEvent.click(await copyToPleadings('Copy "Lease.docx" to…'))

    await waitFor(() => expect(sent).toEqual([{ path: '/v1/documents/10432/copy', body: { folderId: 113, link: false } }]))
    expect(await toastWith('/app/doc/10600')).toBe('Copied to Pleadings as # 10600 Show')
    // The copy leaves what was copied where it was
    expect(await row(/Lease/)).toBeTruthy()
  })

  it('sends the box ticked, and says when the copy was made without its link', async () => {
    const { all, sent } = copyRoutes({
      'POST /v1/documents/*/copy': ({ body }: { body?: unknown }) => {
        sent.push({ path: 'copy', body })
        return { document: doc({ docNumber: 10650, name: 'Lease.docx' }), linked: false }
      },
    })
    await renderApp('/folders/7', all)
    await select(/Lease/)
    await userEvent.click(await copyToPleadings('Copy "Lease.docx" to…', { link: true }))

    await waitFor(() => expect(sent.map((one) => one.body)).toEqual([{ folderId: 113, link: true }]))
    expect(await toastWith('/app/doc/10650')).toBe('Copied to Pleadings as # 10650. The copy was made without its link. Show')
  })

  it('makes two calls in order, and names what was refused in Refusals while the other is copied', async () => {
    const refusal = problem(403, 'forbidden')
    ;(refusal.body as Record<string, unknown>).cause = 'no-download'
    const { all, sent } = copyRoutes()
    // Added last, so it answers before the route for every document
    all['POST /v1/documents/10432/copy'] = ({ body }: { body?: unknown }) => {
      sent.push({ path: '/v1/documents/10432/copy', body })
      return refusal
    }
    await renderApp('/folders/7', all)
    await select(/Lease/, /Plan/)
    await userEvent.click(await copyToPleadings('Copy 2 Documents to…'))

    await waitFor(() => expect(sent.map((one) => one.path)).toEqual(['/v1/documents/10432/copy', '/v1/documents/10433/copy']))
    const dialog = await screen.findByRole('dialog', { name: "Some Documents Weren't Copied" })
    expect(within(dialog).getAllByRole('listitem').map((one) => one.textContent)).toEqual([
      "Lease.docx: You don't have permission to download it, so it can't be copied.",
    ])
    expect(await toastWith('/app/doc/10600')).toBe('Copied to Pleadings as # 10600 Show')
  })

  it('says a refusal of Write on the folder in the copy\'s words', async () => {
    const refusal = problem(403, 'forbidden')
    ;(refusal.body as Record<string, unknown>).cause = 'no-write'
    const { all } = copyRoutes({ 'POST /v1/documents/*/copy': refusal })
    await renderApp('/folders/7', all)
    await select(/Lease/)
    await userEvent.click(await copyToPleadings('Copy "Lease.docx" to…'))
    const dialog = await screen.findByRole('dialog', { name: "Some Documents Weren't Copied" })
    expect(within(dialog).getByRole('listitem').textContent).toBe("Lease.docx: You don't have permission to add documents there.")
  })

  it('sends each call once when Copy Here is pressed twice', async () => {
    const { all, sent } = copyRoutes()
    await renderApp('/folders/7', all)
    await select(/Lease/)
    const here = await copyToPleadings('Copy "Lease.docx" to…')
    fireEvent.click(here)
    fireEvent.click(here)
    await screen.findAllByRole('link', { name: 'Show' })
    expect(sent).toHaveLength(1)
  })
})

describe('Copy To…, for a folder', () => {
  const answer = (over: Partial<S['FolderCopy']> = {}): S['FolderCopy'] => ({
    folder: folder({ id: 160, name: 'Drafts' }),
    folders: 2,
    documents: 5,
    leftOut: 0,
    failed: [],
    ...over,
  })

  it("shows it's working while its one request runs, then says what it made, with Show to the new folder", async () => {
    let finish: (value: S['FolderCopy']) => void = () => {}
    const sent: unknown[] = []
    const { all } = copyRoutes({
      'POST /v1/folders/8/copy': ({ body }: { body?: unknown }) => {
        sent.push(body)
        return new Promise<S['FolderCopy']>((resolve) => (finish = resolve))
      },
    })
    await renderApp('/folders/7', all)
    await userEvent.click(await copyToPleadings('Copy "Drafts" to…', { from: /Drafts/ }))

    expect(await screen.findByRole('progressbar', { name: 'Copying Drafts to Pleadings…' })).toBeTruthy()
    expect(sent).toEqual([{ folderId: 113, link: false }])
    finish(answer({ leftOut: 2 }))
    await waitFor(() => expect(screen.queryByRole('progressbar')).toBeNull())
    expect(await toastWith('/app/folders/160')).toBe('Copied Drafts to Pleadings: 2 folders, 5 documents. 2 were left out. Show')
  })

  it('counts one folder and one document as one', async () => {
    const { all } = copyRoutes({ 'POST /v1/folders/8/copy': answer({ folders: 1, documents: 1 }) })
    await renderApp('/folders/7', all)
    await userEvent.click(await copyToPleadings('Copy "Drafts" to…', { from: /Drafts/ }))
    expect(await toastWith('/app/folders/160')).toBe('Copied Drafts to Pleadings: 1 folder, 1 document Show')
  })

  it("names what failed inside it, by the server's sentence, after the toast", async () => {
    const failed = [
      { name: 'Old.docx', detail: 'The file of document #1 is missing from storage.' },
      { name: 'Note.txt', detail: "It was copied, but couldn't be linked to the document it was copied from." },
    ]
    const { all } = copyRoutes({ 'POST /v1/folders/8/copy': answer({ documents: 4, failed }) })
    await renderApp('/folders/7', all)
    await userEvent.click(await copyToPleadings('Copy "Drafts" to…', { from: /Drafts/ }))
    const dialog = await screen.findByRole('dialog', { name: 'Not Everything Was Copied as Asked' })
    expect(within(dialog).getAllByRole('listitem').map((one) => one.textContent)).toEqual([
      'Old.docx: The file of document #1 is missing from storage.',
      "Note.txt: It was copied, but couldn't be linked to the document it was copied from.",
    ])
    expect(await toastWith('/app/folders/160')).toBe('Copied Drafts to Pleadings: 2 folders, 4 documents Show')
  })

  it("says a folder too large to copy, and one the person can't add or write to, in the copy's words", async () => {
    const noWrite = problem(403, 'forbidden')
    ;(noWrite.body as Record<string, unknown>).cause = 'no-write'
    const noAdd = problem(403, 'forbidden')
    ;(noAdd.body as Record<string, unknown>).cause = 'no-add'
    const answers = [problem(413, 'too-large'), noWrite, noAdd]
    const { all } = copyRoutes({ 'POST /v1/folders/8/copy': () => answers.shift() })
    await renderApp('/folders/7', all)
    const said: string[] = []
    for (let i = 0; i < 3; i++) {
      await userEvent.click(await copyToPleadings('Copy "Drafts" to…', { from: /Drafts/ }))
      const dialog = await screen.findByRole('dialog', { name: "Some Items Weren't Copied" })
      said.push(within(dialog).getByRole('listitem').textContent ?? '')
      await userEvent.click(within(dialog).getByRole('button', { name: 'Close' }))
      await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    }
    expect(said).toEqual([
      'Drafts: That folder holds more documents than can be copied at once. Copy the folders inside it one at a time.',
      "Drafts: You don't have permission to add documents there.",
      "Drafts: You don't have permission to add folders there.",
    ])
  })
})
