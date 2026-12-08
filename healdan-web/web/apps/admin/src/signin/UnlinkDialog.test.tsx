// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import type { adminComponents } from '@healdan/api'
import { createQueryClient, createSignedOut, MessagesProvider, ServicesProvider } from '@healdan/shell'
import { ToastRegion } from '@healdan/ui'
import { problemLookup } from '../strings'
import { expectNoAxeViolations } from '../test/axe'
import { fakeApi, problem, type Routes } from '../test/fakeApi'
import { UnlinkDialog, type UnlinkPerson } from './UnlinkDialog'

type A = adminComponents['schemas']

const helen: UnlinkPerson = { id: 5, name: 'Helen Ashcombe', email: 'helen.ashcombe@ashcombe-reeve.example', devices: 2 }
const authentik: A['ProviderBrief'] = { id: 'authentik', label: 'Sign In with Authentik' }

/** The dialog alone, as a person's page draws it */
function renderDialog(routes: Routes, person: UnlinkPerson = helen) {
  const api = fakeApi(routes)
  const queryClient = createQueryClient({ retry: false })
  const onDone = vi.fn()
  const view = render(
    <ServicesProvider api={api} signedOut={createSignedOut()}>
      <QueryClientProvider client={queryClient}>
        <MessagesProvider lookup={problemLookup}>
          <UnlinkDialog person={person} provider={authentik} onDone={onDone} />
          <ToastRegion />
        </MessagesProvider>
      </QueryClientProvider>
    </ServicesProvider>,
  )
  return { api, queryClient, onDone, view }
}

describe('Unlink', () => {
  it("names the person, their address and their devices, and what stays, as a person's page asks it", async () => {
    const { view } = renderDialog({})
    const question = screen.getByRole('alertdialog', { name: 'Unlink Helen Ashcombe from Authentik?' })
    expect(question.textContent).toContain('Helen Ashcombe will sign in with a password from now on.')
    expect(question.textContent).toContain(
      'Healdan emails a temporary password to helen.ashcombe@ashcombe-reeve.example, signs out the 2 devices they use and removes their API keys. Their documents and groups stay as they are.',
    )
    await expectNoAxeViolations(view.baseElement)
  })

  it('unlinks, says the password was emailed, and is done', async () => {
    const { api, onDone } = renderDialog({ 'POST /v1/admin/users/5/unlink': { userId: 5, username: 'helen', name: 'Helen Ashcombe', temporaryPassword: null } satisfies A['UnlinkedPerson'] })
    await userEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Unlink' }))
    await waitFor(() => expect(onDone).toHaveBeenCalledTimes(1))
    expect(api.callsTo('POST /v1/admin/users/5/unlink')).toHaveLength(1)
    expect(await screen.findByText('Unlinked Helen Ashcombe. Their temporary password was emailed to them.')).toBeTruthy()
  })

  it("keeps the question open with the refusal, as for someone unlinked meanwhile", async () => {
    // In the server's words, SignInAdmin's sentence
    const { onDone } = renderDialog({ 'POST /v1/admin/users/5/unlink': problem(409, 'not-linked', "That account isn't linked to a sign-in provider.") })
    await userEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Unlink' }))
    expect((await within(screen.getByRole('alertdialog')).findByRole('alert')).textContent).toBe("That account isn't linked to a sign-in provider.")
    expect(onDone).not.toHaveBeenCalled()
  })

  it('is done at Cancel, having sent nothing', async () => {
    const { api, onDone } = renderDialog({})
    await userEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Cancel' }))
    expect(onDone).toHaveBeenCalledTimes(1)
    expect(api.callsTo('POST /v1/admin/users/5/unlink')).toHaveLength(0)
  })
})
