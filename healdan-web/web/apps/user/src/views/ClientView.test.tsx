// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { sliderOf } from '../test/columns'
import { client, matter, page, problem, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

const main = () => screen.getByRole('main')
const grid = async () => within(main()).findByRole('grid')
const rows = async () => {
  const found = await grid()
  await waitFor(() => expect(within(found).queryByText('Loading…')).toBeNull())
  return within(found).getAllByRole('row').slice(1)
}
const titles = async () => (await rows()).map((row) => within(row).getByRole('rowheader').textContent)

// Client 7, whose number is also in another client's name
const orchard = client({ id: 7, number: 7, name: 'Orchard Lane Dairy' })
const orchardRoutes: Routes = {
  'GET /v1/clients/recent': [{ number: 7, name: 'Orchard Lane Dairy' }],
  'GET /v1/clients/7': orchard,
  'GET /v1/clients/7/matters': page([
    matter({ id: 71, number: 1, folderId: 710, display: '7.1 – Milk Contract', name: 'Milk Contract', client: orchard }),
    matter({ id: 72, number: 2, folderId: 720, display: '7.2 – Barn Lease', name: 'Barn Lease', client: orchard }),
  ]),
}

describe("A client's page", () => {
  it("is headed by the client's name and lists its matters, without a search", async () => {
    const { api } = await renderApp('/clients/7', orchardRoutes)
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Orchard Lane Dairy' })).toBeTruthy()
    expect(within(main()).getByText('Client 7')).toBeTruthy()
    expect(await titles()).toEqual(['7.1 – Milk Contract', '7.2 – Barn Lease'])
    const headings = within(await grid()).getAllByRole('columnheader')
    expect(headings.map((h) => h.textContent)).toEqual(['Matter'])
    // Resized, as every list is
    expect(sliderOf(headings[0]!)).toBeTruthy()
    expect(api.callsTo('GET /v1/clients/7/matters')[0]?.query).toEqual({ offset: 0, limit: 100 })
    expect(api.callsTo('GET /v1/search')).toEqual([])
  })

  it('opens a matter at its workspace, and Back returns to the client', async () => {
    const { router } = await renderApp('/clients/7', orchardRoutes)
    const [row] = await rows()
    fireEvent.keyDown(row!, { key: 'Enter' })
    fireEvent.keyUp(row!, { key: 'Enter' })
    await waitFor(() => expect(router.history.location.pathname).toBe('/app/folders/710'))
    act(() => router.history.back())
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Orchard Lane Dairy' })).toBeTruthy()
  })

  it("has a matter's right-click menu on each row", async () => {
    await renderApp('/clients/7', orchardRoutes)
    const [row] = await rows()
    fireEvent.contextMenu(row!)
    expect(await screen.findByRole('menu')).toBeTruthy()
  })

  it('is not found for a client the server does not give, and for what is no number', async () => {
    const { router, api } = await renderApp('/clients/4004', {
      'GET /v1/clients/4004': problem(404, 'not-found'),
      'GET /v1/clients/4004/matters': problem(404, 'not-found'),
    })
    expect(await screen.findByText("Not found, or you can't see it.")).toBeTruthy()
    expect(api.callsTo('GET /v1/clients/4004')).toHaveLength(1)
    await act(() => router.navigate({ to: '/clients/$number', params: { number: 'abc' } }))
    expect(await screen.findByText("Not found, or you can't see it.")).toBeTruthy()
    expect(api.callsTo('GET /v1/clients/abc')).toEqual([])
  })

  it('says a failure, and tries again', async () => {
    let failing = true
    await renderApp('/clients/7', {
      ...orchardRoutes,
      'GET /v1/clients/7': () => {
        if (failing) throw problem(500, 'internal')
        return orchard
      },
    })
    const again = await within(main()).findByRole('button', { name: 'Try Again' })
    failing = false
    fireEvent.click(again)
    expect(await within(main()).findByRole('heading', { level: 1, name: 'Orchard Lane Dairy' })).toBeTruthy()
  })

  it('has no accessibility violations', async () => {
    const { view } = await renderApp('/clients/7', orchardRoutes)
    await rows()
    await expectNoAxeViolations(view.container)
  })
})
