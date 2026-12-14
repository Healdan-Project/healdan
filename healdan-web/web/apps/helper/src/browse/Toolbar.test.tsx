// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClientProvider } from '@tanstack/react-query'
import { createQueryClient, createSignedOut, ServicesProvider } from '@healdan/shell'
import { describe, expect, it } from 'vitest'
import { fakeApi } from '../test/fakeApi'
import { Toolbar } from './Toolbar'
import { useBrowse, type SearchScope, type Shown } from './useBrowse'

const RECENT_FOLDERS: Shown = { kind: 'recent', of: 'folders' }

/** The top bar over what it shows, which the test reads from the page */
function Bar({ startScope, jump, start }: { startScope: SearchScope; jump: boolean; start: Shown }) {
  const browse = useBrowse(start)
  return (
    <>
      <Toolbar browse={browse} startScope={startScope} jump={jump} />
      <output aria-label="Shown">{JSON.stringify(browse.shown)}</output>
    </>
  )
}

function draw(startScope: SearchScope, jump: boolean, start: Shown = RECENT_FOLDERS) {
  render(
    <ServicesProvider api={fakeApi()} signedOut={createSignedOut()}>
      <QueryClientProvider client={createQueryClient({ retry: false })}>
        <Bar startScope={startScope} jump={jump} start={start} />
      </QueryClientProvider>
    </ServicesProvider>,
  )
}

const shown = () => JSON.parse(screen.getByRole('status', { name: 'Shown' }).textContent!) as Shown
const scope = () => (screen.getByRole('combobox', { name: 'Search In' }) as HTMLSelectElement).value
const search = () => screen.getByRole('searchbox', { name: 'Search' })

describe('The top bar', () => {
  it('starts the search on the scope it is given', () => {
    draw('documents', true)
    expect(scope()).toBe('documents')
  })

  it("goes to a doc # on Enter when it may jump, in the User app's forms, whatever the scope", async () => {
    draw('documents', true)
    await userEvent.type(search(), '#12 v1.0{Enter}')
    expect(shown()).toEqual({ kind: 'jump', ref: '12v1.0' })
    await userEvent.clear(search())
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Search In' }), 'matters')
    await userEvent.type(search(), ' #12.2 {Enter}')
    expect(shown()).toEqual({ kind: 'jump', ref: '12.2' })
  })

  it('searches on Enter for words that are no doc #, when it may jump', async () => {
    draw('documents', true)
    await userEvent.type(search(), '#twelve{Enter}')
    expect(shown()).toEqual({ kind: 'search', scope: 'documents', words: '#twelve' })
  })

  it('says what it searches within, and that it takes a doc # when it may jump', async () => {
    const atDrafts: Shown = { kind: 'folder', id: 112, name: 'Drafts' }
    draw('documents', true, atDrafts)
    await waitFor(() => expect(search().getAttribute('placeholder')).toBe('Search documents within 1.1 – Smoke Matter, or # and a doc number'))
  })

  it('says what it searches within, with no doc #, when it may not jump', async () => {
    draw('folders', false, { kind: 'folder', id: 112, name: 'Drafts' })
    await waitFor(() => expect(search().getAttribute('placeholder')).toBe('Search folders within 1.1 – Smoke Matter'))
  })

  it("searches on Enter for a doc #, as words, when it may not jump (the Save page's)", async () => {
    draw('matters', false)
    await userEvent.type(search(), '#12{Enter}')
    expect(shown()).toEqual({ kind: 'search', scope: 'matters', words: '#12' })
  })
})
