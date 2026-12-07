// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { components } from '@healdan/api'
import { expectNoAxeViolations } from '../test/axe'
import { detailsRoutes, letter } from '../test/details'
import { children, folder, problem, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { accessRow, documentAccess } from './testing'

type S = components['schemas']

const ACCESS = 'GET /v1/documents/10388/access'

function routes(over: Routes = {}): Routes {
  return {
    'GET /v1/folders/7': folder({ id: 7, name: 'Correspondence' }),
    'GET /v1/folders/7/children': children([letter]),
    ...detailsRoutes(letter),
    [ACCESS]: documentAccess(),
    ...over,
  }
}

const details = () => screen.findByRole('region', { name: 'Details' })

/** The details' Access tab, once its lists have come */
async function accessTab() {
  const panel = await details()
  await userEvent.click(await within(panel).findByRole('tab', { name: 'Access' }))
  const tab = within(panel).getByRole('tabpanel', { name: 'Access' })
  await within(tab).findByRole('heading', { name: /From the Folder/ })
  return tab
}

const listed = (table: HTMLElement) =>
  within(table)
    .getAllByRole('row')
    .slice(1)
    .map((row) => [within(row).getByRole('rowheader').textContent, row.querySelector('td')!.textContent])

describe('the Access tab', () => {
  it("is third, after Properties and Versions, and lists the folder's rows and the document's exceptions, each table named by its heading", async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    await within(panel).findByRole('tab', { name: 'Versions (3)' })
    expect(within(panel).getAllByRole('tab').map((one) => one.textContent)).toEqual(['Properties', 'Versions (3)', 'Access'])
    expect(within(panel).getByRole('tablist', { name: 'Properties, Versions and Access' })).toBeTruthy()
    const tab = await accessTab()
    expect(within(tab).getAllByRole('heading').map((one) => one.textContent)).toEqual(['From the Folder Correspondence', 'Exceptions for This Document'])
    expect(listed(within(tab).getByRole('table', { name: 'From the Folder Correspondence' }))).toEqual([
      ['Lease Team – Owners Owner', 'Full Access'],
      ['Property Group', 'Read/Write'],
    ])
    // A document's levels: its Read Only, and a person's own row
    expect(listed(within(tab).getByRole('table', { name: 'Exceptions for This Document' }))).toEqual([
      ['Property Group', 'Read Only'],
      ['Chris Doyle', 'Read Only'],
    ])
    // Only listed here: the dialog changes them
    expect(within(tab).queryAllByRole('combobox')).toEqual([])
    expect(within(tab).getByRole('button', { name: 'Change…' })).toBeTruthy()
    await expectNoAxeViolations(panel)
  })

  it('says None for a document with no exceptions', async () => {
    await renderApp('/folders/7?sel=10388', routes({ [ACCESS]: documentAccess({ exceptions: [] }) }))
    const tab = await accessTab()
    expect(within(tab).getByText('None')).toBeTruthy()
    expect(within(tab).getAllByRole('table').map((one) => one.getAttribute('aria-labelledby') && document.getElementById(one.getAttribute('aria-labelledby')!)?.textContent)).toEqual([
      'From the Folder Correspondence',
    ])
  })

  it('offers Change… only to someone who may change them', async () => {
    await renderApp('/folders/7?sel=10388', routes({ [ACCESS]: documentAccess({ canChange: false }) }))
    const tab = await accessTab()
    expect(within(tab).getAllByRole('table')).toHaveLength(2)
    expect(within(tab).queryByRole('button', { name: 'Change…' })).toBeNull()
  })

  it('says so when they can’t be read', async () => {
    await renderApp('/folders/7?sel=10388', routes({ [ACCESS]: problem(500, 'server-error') }))
    const panel = await details()
    await userEvent.click(await within(panel).findByRole('tab', { name: 'Access' }))
    expect(await within(panel).findByText("Who can use it isn't available right now.")).toBeTruthy()
  })

  it("opens the dialog from Change…, and shows what was saved there once it's closed, the focus back on Change…", async () => {
    let now = documentAccess()
    const { api } = await renderApp(
      '/folders/7?sel=10388',
      routes({
        [ACCESS]: () => now,
        'PUT /v1/documents/10388/access': ({ body }: { body?: unknown }) => {
          const sent = (body as { exceptions: S['Grant'][] }).exceptions
          now = documentAccess({ exceptions: sent.filter((one) => one.groupId === 2).map(() => accessRow(2, 'Property Group', 'read-write', { kind: 'document' })) })
          return now
        },
      }),
    )
    const tab = await accessTab()
    const change = within(tab).getByRole('button', { name: 'Change…' })
    await userEvent.click(change)
    const dialog = await screen.findByRole('dialog', { name: 'Who Can Use Letter from Dunmere Pryce.pdf' })
    await userEvent.selectOptions(await within(dialog).findByRole('combobox', { name: 'Access for Property Group' }), 'read-write')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove Chris Doyle' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(api.callsTo('PUT /v1/documents/10388/access')).toHaveLength(1)
    await waitFor(() => expect(listed(within(tab).getByRole('table', { name: 'Exceptions for This Document' }))).toEqual([['Property Group', 'Read/Write']]))
    // Shown from the save's answer: the tab's read and the dialog's, and none after, the one the lists' refresh starts called off
    expect(api.callsTo(ACCESS).filter((call) => !call.signal?.aborted)).toHaveLength(2)
    await waitFor(() => expect(document.activeElement).toBe(within(tab).getByRole('button', { name: 'Change…' })))
  })
})
