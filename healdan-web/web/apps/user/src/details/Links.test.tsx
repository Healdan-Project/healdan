// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { RouterProvider } from '@tanstack/react-router'
import { describe, expect, it, vi } from 'vitest'
import type { components } from '@healdan/api'
import { ToastRegion } from '@healdan/ui'
import { expectNoAxeViolations } from '../test/axe'
import { document, problem, type Routes } from '../test/fakeApi'
import { renderPreview } from '../test/renderPreview'
import { testRouter } from '../test/renderWithRouter'
import { keys } from '../queries'
import { Links } from './Links'

type S = components['schemas']

// An engrossment filed with an email, and copied from a precedent
const lease = document({ docNumber: 52, name: 'Lease – Engrossment.docx' })
const email = document({ docNumber: 51, name: 'RE: Engrossment for signature.eml' })
const precedent = document({ docNumber: 12, name: 'Lease – Precedent (Retail).docx' })
const LIST = 'GET /v1/documents/52/links'
const REMOVE = 'DELETE /v1/documents/52/links/*'

function linksPage(items: S['LinkView'][], canRemove = true, total = items.length): S['LinksPage'] {
  return { items, offset: 0, limit: 200, total, canRemove }
}

const two: S['LinkView'][] = [
  { id: 701, kind: 'attached-to', document: email },
  { id: 702, kind: 'copied-from', document: precedent },
]

/**
 * The links under a router, the server's list being `listed` until a remove takes one out. `remove` answers in place of
 * the server: a problem it gives is thrown, and the link is taken out of the list when it gives none, or as it calls `drop`.
 */
async function setup({
  listed = two,
  canRemove = true,
  remove,
  onEmpty,
  total,
}: { listed?: S['LinkView'][]; canRemove?: boolean; remove?: (drop: () => void) => unknown; onEmpty?: () => void; total?: number } = {}) {
  let now = listed
  const routes: Routes = {
    [LIST]: () => linksPage(now, canRemove, total ?? now.length),
    [REMOVE]: async ({ params }: { params: string[] }) => {
      const drop = () => (now = now.filter((link) => link.id !== Number(params[0])))
      const answer = await remove?.(drop)
      if (answer instanceof Error) throw answer
      drop()
    },
  }
  const router = testRouter(
    <>
      <ToastRegion />
      {/* Something stable before the section, as Edit Properties is in the Properties tab */}
      <button type="button" id="top">
        Top
      </button>
      <Links document={lease} onEmpty={onEmpty} />
    </>,
  )
  await router.load()
  // `takeOut` takes a link out of the server's list, as someone else's remove would
  return { ...renderPreview(<RouterProvider router={router} />, routes), takeOut: (id: number) => (now = now.filter((link) => link.id !== id)) }
}

/** An answer that comes when the test says */
function held() {
  let answer: (value: unknown) => void = () => {}
  const promise = new Promise((resolve) => (answer = resolve))
  return { route: () => promise, answer: (value: unknown) => answer(value) }
}

const section = () => screen.findByRole('group', { name: /^Links/ })
const question = () => screen.findByRole('dialog', { name: 'Remove this link?' })

describe('Links', () => {
  it('draws nothing for a document with no links', async () => {
    const { api, container } = await setup({ listed: [] })

    await waitFor(() => expect(api.callsTo(LIST)).toHaveLength(1))
    await act(async () => {})
    expect(screen.queryByRole('group')).toBeNull()
    expect(screen.queryByText(/^Links/)).toBeNull()
    expect(container.querySelector('ul')).toBeNull()
  })

  it('heads the section with the count, and links each row to the other document with its # and kind', async () => {
    const { api } = await setup()
    const links = await section()

    expect(within(links).getByRole('heading', { level: 3 }).textContent).toBe('Links (2)')
    const rows = within(links).getAllByRole('listitem')
    expect(rows).toHaveLength(2)
    const first = within(rows[0]!).getByRole('link', { name: 'RE: Engrossment for signature.eml' })
    expect(first.getAttribute('href')).toBe('/app/doc/51')
    expect(rows[0]!.textContent).toContain('# 51 · Attached to')
    expect(within(rows[1]!).getByRole('link', { name: 'Lease – Precedent (Retail).docx' }).getAttribute('href')).toBe('/app/doc/12')
    expect(rows[1]!.textContent).toContain('# 12 · Copied from')
    // Asked for once, up to the server's limit
    expect(api.callsTo(LIST)[0]?.query).toEqual({ limit: 200 })
    await expectNoAxeViolations(links)
  })

  it('names each kind of link', async () => {
    const kinds: S['LinkView']['kind'][] = ['attachment', 'attached-to', 'copied-from', 'copy', 'linked']
    await setup({ listed: kinds.map((kind, i) => ({ id: 800 + i, kind, document: document({ docNumber: 60 + i, name: `Doc ${i}.pdf` }) })) })
    const rows = within(await section()).getAllByRole('listitem')

    expect(rows.map((row) => row.textContent)).toEqual([
      'Doc 0.pdf# 60 · Attachment',
      'Doc 1.pdf# 61 · Attached to',
      'Doc 2.pdf# 62 · Copied from',
      'Doc 3.pdf# 63 · Copy',
      'Doc 4.pdf# 64 · Linked',
    ])
  })

  it('offers Remove on each row only to someone who may remove the links', async () => {
    await setup()
    const links = await section()
    expect(within(links).getAllByRole('button').map((button) => button.getAttribute('aria-label'))).toEqual([
      'Remove link to RE: Engrossment for signature.eml (# 51)',
      'Remove link to Lease – Precedent (Retail).docx (# 12)',
    ])
  })

  it('offers no Remove without the right to remove them', async () => {
    await setup({ canRemove: false })
    const links = await section()

    expect(within(links).getAllByRole('listitem')).toHaveLength(2)
    expect(within(links).queryByRole('button')).toBeNull()
  })

  it('asks first, then removes the link once, and the row goes', async () => {
    const answer = held()
    const { api, queryClient } = await setup({ remove: answer.route })
    const links = await section()
    // The email's own links and its message, as its details and reading pane would have them
    const others = [keys.links(51), keys.message(51, '1.0'), keys.message(52, '1.0')]
    for (const key of others) queryClient.setQueryData(key, {})

    await userEvent.click(within(links).getByRole('button', { name: 'Remove link to RE: Engrossment for signature.eml (# 51)' }))
    const asked = await question()
    expect(asked.textContent).toContain('The link between Lease – Engrossment.docx and RE: Engrossment for signature.eml goes. Both documents stay as they are.')
    expect(within(asked).getAllByRole('button').map((button) => button.textContent)).toEqual(['Remove Link', 'Cancel'])
    expect(api.callsTo(REMOVE)).toHaveLength(0)
    await expectNoAxeViolations(asked)

    const button = within(asked).getByRole('button', { name: 'Remove Link' })
    fireEvent.click(button)
    fireEvent.click(button)
    // Held while it's on its way: Cancel and Esc do nothing
    await waitFor(() => expect(within(asked).getByRole('button', { name: 'Cancel' }).hasAttribute('disabled')).toBe(true))
    await userEvent.keyboard('{Escape}')
    expect(screen.getByRole('dialog', { name: 'Remove this link?' })).toBeTruthy()
    expect(api.callsTo(REMOVE)).toHaveLength(1)
    expect(api.callsTo(REMOVE)[0]?.path).toBe('/v1/documents/52/links/701')

    answer.answer(undefined)
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(await screen.findByText('Removed the link to RE: Engrossment for signature.eml')).toBeTruthy()
    await waitFor(() => expect(within(links).getAllByRole('listitem')).toHaveLength(1))
    expect(within(links).queryByText('RE: Engrossment for signature.eml')).toBeNull()
    // Both ends' links are asked again, and the email's message, which offers Save to Matter for its attachment again
    for (const key of others) expect(queryClient.getQueryState(key)?.isInvalidated).toBe(true)
    await waitFor(() => expect(api.callsTo(LIST)).toHaveLength(2))
    expect(api.callsTo(REMOVE)).toHaveLength(1)
  })

  it('moves the focus to the next row once a row has gone', async () => {
    await setup()
    const links = await section()

    await userEvent.click(within(links).getByRole('button', { name: 'Remove link to RE: Engrossment for signature.eml (# 51)' }))
    await userEvent.click(within(await question()).getByRole('button', { name: 'Remove Link' }))

    await waitFor(() => expect(globalThis.document.activeElement?.textContent).toBe('Lease – Precedent (Retail).docx'))
  })

  it('draws nothing once the last link is removed', async () => {
    await setup({ listed: [two[0]!] })
    const links = await section()

    await userEvent.click(within(links).getByRole('button', { name: 'Remove link to RE: Engrossment for signature.eml (# 51)' }))
    await userEvent.click(within(await question()).getByRole('button', { name: 'Remove Link' }))

    await waitFor(() => expect(screen.queryByRole('group', { name: /^Links/ })).toBeNull())
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  it("shows a refusal's own sentence in the question, and stays open to try again or cancel", async () => {
    const refusal = 'You may not remove the links of document #52.'
    const { api } = await setup({ remove: () => problem(403, 'forbidden', refusal) })

    await userEvent.click(within(await section()).getByRole('button', { name: 'Remove link to Lease – Precedent (Retail).docx (# 12)' }))
    const asked = await question()
    await userEvent.click(within(asked).getByRole('button', { name: 'Remove Link' }))

    expect((await within(asked).findByRole('alert')).textContent).toBe(refusal)
    expect(screen.queryByText(/^Removed the link/)).toBeNull()
    const button = within(asked).getByRole('button', { name: 'Remove Link' })
    await waitFor(() => expect(button.getAttribute('aria-disabled')).toBeNull())
    await userEvent.click(button)
    await waitFor(() => expect(api.callsTo(REMOVE)).toHaveLength(2))

    await userEvent.click(within(asked).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it('closes the question on a link someone else removed first, says so, and asks for the links again', async () => {
    // Someone else removed it meanwhile: the server's list no longer has it
    const { api } = await setup({
      remove: (drop) => {
        drop()
        return problem(404, 'not-found', 'Document #52 has no link 701.')
      },
    })
    await userEvent.click(within(await section()).getByRole('button', { name: 'Remove link to RE: Engrossment for signature.eml (# 51)' }))
    await userEvent.click(within(await question()).getByRole('button', { name: 'Remove Link' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(await screen.findByText('That link is no longer there for you.')).toBeTruthy()
    // In the catalogue's words, never the server's, and not as removed here
    expect(screen.queryByText('Document #52 has no link 701.')).toBeNull()
    expect(screen.queryByText(/^Removed the link/)).toBeNull()
    await waitFor(() => expect(api.callsTo(LIST)).toHaveLength(2))
    const links = await section()
    await waitFor(() => expect(within(links).getAllByRole('listitem')).toHaveLength(1))
    // The row it held has gone with its Remove, so the focus takes its place, not the page
    await waitFor(() => expect(globalThis.document.activeElement?.textContent).toBe('Lease – Precedent (Retail).docx'))
  })

  it("keeps the focus off the page once the last link has gone: it goes where the section's owner says", async () => {
    const onEmpty = vi.fn(() => globalThis.document.getElementById('top')?.focus())
    await setup({ listed: [two[0]!], onEmpty })

    await userEvent.click(within(await section()).getByRole('button', { name: 'Remove link to RE: Engrossment for signature.eml (# 51)' }))
    await userEvent.click(within(await question()).getByRole('button', { name: 'Remove Link' }))

    await waitFor(() => expect(screen.queryByRole('group', { name: /^Links/ })).toBeNull())
    await waitFor(() => expect(globalThis.document.activeElement?.id).toBe('top'))
    expect(onEmpty).toHaveBeenCalledTimes(1)
  })

  it('moves the focus once a link someone else removed has gone, the last one too', async () => {
    const onEmpty = vi.fn(() => globalThis.document.getElementById('top')?.focus())
    const answer = held()
    const { api } = await setup({
      listed: [two[0]!],
      onEmpty,
      remove: async (drop) => {
        drop()
        await answer.route()
        return problem(404, 'not-found', 'Document #52 has no link 701.')
      },
    })
    await userEvent.click(within(await section()).getByRole('button', { name: 'Remove link to RE: Engrossment for signature.eml (# 51)' }))
    await userEvent.click(within(await question()).getByRole('button', { name: 'Remove Link' }))
    answer.answer(undefined)

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await waitFor(() => expect(api.callsTo(LIST)).toHaveLength(2))
    await waitFor(() => expect(screen.queryByRole('group', { name: /^Links/ })).toBeNull())
    await waitFor(() => expect(globalThis.document.activeElement?.id).toBe('top'))
    expect(onEmpty).toHaveBeenCalledTimes(1)
  })

  it('gives the focus to the first row when the link left the list while its question was open', async () => {
    const { api, container, queryClient, takeOut } = await setup({ remove: () => problem(404, 'not-found', 'Document #52 has no link 701.') })
    await userEvent.click(within(await section()).getByRole('button', { name: 'Remove link to RE: Engrossment for signature.eml (# 51)' }))
    const asked = await question()
    // Asked again meanwhile, as a return to the window does, the list no longer has it: someone else removed it
    takeOut(701)
    await act(() => queryClient.invalidateQueries({ queryKey: keys.links(52) }))
    // Hidden from the accessibility tree behind the question, so its rows are counted as elements
    await waitFor(() => expect(api.callsTo(LIST)).toHaveLength(2))
    await waitFor(() => expect(container.querySelectorAll('li')).toHaveLength(1))

    await userEvent.click(within(asked).getByRole('button', { name: 'Remove Link' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await waitFor(() => expect(globalThis.document.activeElement?.textContent).toBe('Lease – Precedent (Retail).docx'))
  })

  it('says how many are shown when the document has more links than one request gives', async () => {
    await setup({ total: 250 })
    const links = await section()

    expect(within(links).getByRole('heading', { level: 3 }).textContent).toBe('Links (250)')
    expect(links.textContent).toContain('The first 2 of 250 links are shown.')
  })

  it("says any other failure in the catalogue's words, never the server's", async () => {
    await setup({ remove: () => problem(503, 'storage-unreachable') })

    await userEvent.click(within(await section()).getByRole('button', { name: 'Remove link to RE: Engrossment for signature.eml (# 51)' }))
    const asked = await question()
    await userEvent.click(within(asked).getByRole('button', { name: 'Remove Link' }))

    expect((await within(asked).findByRole('alert')).textContent).toBe('Files are unavailable for now. Try again in a few minutes.')
  })

  it('removes nothing on Cancel', async () => {
    const { api } = await setup()

    await userEvent.click(within(await section()).getByRole('button', { name: 'Remove link to RE: Engrossment for signature.eml (# 51)' }))
    await userEvent.click(within(await question()).getByRole('button', { name: 'Cancel' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(api.callsTo(REMOVE)).toHaveLength(0)
    expect(within(await section()).getAllByRole('listitem')).toHaveLength(2)
  })
})
