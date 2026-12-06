// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { formatDateAndTime, ToastRegion } from '@healdan/ui'
import { expectNoAxeViolations } from '../test/axe'
import { document, page, problem, versionRow, type Routes } from '../test/fakeApi'
import { renderPreview } from '../test/renderPreview'
import { keys } from '../queries'
import { ConfirmRestore } from './ConfirmRestore'

const lease = document({ docNumber: 10431, name: 'Lease – Engrossment.docx', version: '3.0', fileVersion: '3.0' })
const two = versionRow({ version: '2.0', fileVersion: '2.0', date: '2026-10-21T16:02:00Z', by: { id: 8, name: 'Chris Doyle' } })
const RESTORE = 'POST /v1/documents/10431/versions/2.0/restore'
const restored = document({ ...lease, version: '4.0', fileVersion: '4.0' })

function setup(routes: Routes = {}, row = two) {
  const onClose = vi.fn()
  const view = renderPreview(
    <>
      <ToastRegion />
      <ConfirmRestore document={lease} row={row} onClose={onClose} />
    </>,
    routes,
  )
  return { ...view, onClose }
}

/** An answer that comes when the test says */
function held() {
  let answer: (value: unknown) => void = () => {}
  const promise = new Promise((resolve) => (answer = resolve))
  return { route: () => promise, answer: (value: unknown) => answer(value) }
}

const dialog = () => screen.findByRole('dialog', { name: 'Restore Version 2?' })

describe('ConfirmRestore', () => {
  it('says which version, who saved it and when, the number it becomes, and that the others stay', async () => {
    setup()
    const asked = await dialog()

    const { date, time } = formatDateAndTime('2026-10-21T16:02:00Z')!
    expect(asked.textContent).toContain(`Version 2 of Lease – Engrossment.docx, saved by Chris Doyle on ${date} at ${time}, becomes Version 4.`)
    expect(asked.textContent).toContain('The other versions stay as they are.')
    expect(within(asked).getAllByRole('button').map((button) => button.textContent)).toEqual(['Restore', 'Cancel'])
    await expectNoAxeViolations(asked)
  })

  it('leaves out who and when where the row has neither', async () => {
    setup({}, versionRow({ ...two, by: null, date: null }))

    expect((await dialog()).textContent).toContain('Version 2 of Lease – Engrossment.docx becomes Version 4. The other versions stay as they are.')
  })

  it('restores once, however often Restore is pressed while it is on its way, then says so and closes', async () => {
    const answer = held()
    const { api, queryClient, onClose } = setup({ [RESTORE]: answer.route })
    queryClient.setQueryData(keys.document(10431), lease)
    queryClient.setQueryData(keys.versions(10431), { pages: [page([two])], pageParams: [0] })
    const button = within(await dialog()).getByRole('button', { name: 'Restore' })

    fireEvent.click(button)
    fireEvent.click(button)
    await waitFor(() => expect(button.getAttribute('aria-disabled')).toBe('true'))
    await userEvent.click(button)
    expect(api.callsTo(RESTORE)).toHaveLength(1)
    // Held while it's on its way: Cancel and Esc do nothing
    expect(within(await dialog()).getByRole('button', { name: 'Cancel' }).hasAttribute('disabled')).toBe(true)
    await userEvent.keyboard('{Escape}')
    expect(onClose).not.toHaveBeenCalled()

    answer.answer(restored)
    expect(await screen.findByText('Restored Version 2 as Version 4')).toBeTruthy()
    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(1))
    // The Versions tab shows the new version: the document and its timeline are asked again
    expect(queryClient.getQueryState(keys.document(10431))?.isInvalidated).toBe(true)
    expect(queryClient.getQueryState(keys.versions(10431))?.isInvalidated).toBe(true)
    expect(api.callsTo(RESTORE)).toHaveLength(1)
  })

  it("shows a 409's own sentence, and stays open to try again or cancel", async () => {
    const refusal = 'Document #10431 is checked out to Jamie Clarke. Check it in or release it first.'
    const { api, onClose } = setup({ [RESTORE]: problem(409, 'checked-out', refusal) })
    const asked = await dialog()

    await userEvent.click(within(asked).getByRole('button', { name: 'Restore' }))

    expect((await within(asked).findByRole('alert')).textContent).toBe(refusal)
    expect(onClose).not.toHaveBeenCalled()
    expect(screen.queryByText(/^Restored/)).toBeNull()
    const button = within(asked).getByRole('button', { name: 'Restore' })
    await waitFor(() => expect(button.getAttribute('aria-disabled')).toBeNull())
    await userEvent.click(button)
    await waitFor(() => expect(api.callsTo(RESTORE)).toHaveLength(2))

    await userEvent.click(within(asked).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(1))
  })

  it("says any other failure in the catalogue's words, never the server's", async () => {
    setup({ [RESTORE]: problem(503, 'storage-unreachable') })
    const asked = await dialog()

    await userEvent.click(within(asked).getByRole('button', { name: 'Restore' }))

    expect((await within(asked).findByRole('alert')).textContent).toBe('Files are unavailable for now. Try again in a few minutes.')
    expect(screen.queryByText(/server sentence/)).toBeNull()
  })

  it('restores nothing on Cancel', async () => {
    const { api, onClose } = setup()

    await userEvent.click(within(await dialog()).getByRole('button', { name: 'Cancel' }))

    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(1))
    expect(api.callsTo(RESTORE)).toHaveLength(0)
  })
})
