// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it, vi } from 'vitest'
import { AccessRows, type AccessRowsProps } from './AccessRows'
import type { Grant } from './grants'
import { permissionsOf } from './levels'

const grant = (key: string, name: string, permissions: Grant['permissions'], more: Partial<Grant> = {}): Grant => ({
  key,
  groupId: Number(key.slice(1)),
  userId: null,
  person: false,
  name,
  owner: false,
  permissions,
  ...more,
})

const owners = grant('g1', 'Lease Team – Owners', permissionsOf('full-access', 'folder'))
const property = grant('g2', 'Property Group', permissionsOf('read-write', 'folder'))
const records = grant('g3', 'Records', ['read', 'download', 'print', 'email', 'subscription', 'preview', 'store'])
const chris = grant('u7', 'Chris Doyle', permissionsOf('read-only', 'folder'), { groupId: 70, userId: 7, person: true })

function draw(props: Partial<AccessRowsProps> = {}) {
  const onLevel = vi.fn()
  const onRemove = vi.fn()
  render(<AccessRows name="Drafts" kind="folder" rows={[owners, property, records, chris]} editable onLevel={onLevel} onRemove={onRemove} {...props} />)
  return { onLevel, onRemove, table: screen.getByRole('table', { name: 'Who Can Use Drafts' }) }
}

const options = (select: HTMLElement) => within(select).getAllByRole<HTMLOptionElement>('option')

describe('AccessRows', () => {
  it("lists each group's and person's level, under Person or Group and Access", () => {
    const { table } = draw({ editable: false })
    expect(within(table).getAllByRole('columnheader').map((one) => one.textContent)).toEqual(['Person or Group', 'Access'])
    const rows = within(table).getAllByRole('row').slice(1)
    expect(rows.map((row) => [within(row).getByRole('rowheader').textContent, row.querySelector('td')!.textContent])).toEqual([
      ['Lease Team – Owners', 'Full Access'],
      ['Property Group', 'Read/Write'],
      ['Records', 'Custom'],
      ['Chris Doyle', 'Read Only'],
    ])
    expect(within(table).queryAllByRole('combobox')).toEqual([])
    expect(within(table).queryAllByRole('button')).toEqual([])
  })

  it('sets a row to a named level, the permissions it means left to the caller', async () => {
    const { onLevel, table } = draw()
    await userEvent.selectOptions(within(table).getByRole('combobox', { name: 'Access for Property Group' }), 'read-only')
    expect(onLevel).toHaveBeenCalledWith(property, 'read-only')
  })

  it('offers a Custom row its own permissions to keep, the three levels, and Remove, saying how many it holds', async () => {
    const { onLevel, onRemove, table } = draw({ countCustom: true })
    const select = within(table).getByRole('combobox', { name: 'Access for Records' })
    expect(options(select).map((one) => one.textContent)).toEqual(['Read Only', 'Read/Write', 'Full Access', 'Custom (7 permissions)'])
    expect((select as HTMLSelectElement).value).toBe('custom')
    // A row at a named level isn't offered Custom
    expect(options(within(table).getByRole('combobox', { name: 'Access for Chris Doyle' })).map((one) => one.textContent)).toEqual(['Read Only', 'Read/Write', 'Full Access'])
    await userEvent.selectOptions(select, 'read-write')
    expect(onLevel).toHaveBeenCalledWith(records, 'read-write')
    await userEvent.click(within(table).getByRole('button', { name: 'Remove Records' }))
    expect(onRemove).toHaveBeenCalledWith(records)
  })

  it('says one permission in the singular', () => {
    const { table } = draw({ editable: false, countCustom: true, rows: [grant('g9', 'Readers', ['read'])] })
    expect(within(table).getAllByRole('row')[1]!.querySelector('td')!.textContent).toBe('Custom (1 permission)')
  })

  it("greys out a level the parent doesn't allow, saying so, and it can't be chosen", async () => {
    const { onLevel, table } = draw({ limit: { parent: '1002.1', allowed: (row) => (row.key === 'g2' ? ['read-only', 'read-write'] : ['read-only', 'read-write', 'full-access']) } })
    const select = within(table).getByRole('combobox', { name: 'Access for Property Group' })
    const full = options(select).find((one) => one.value === 'full-access')!
    expect(full.disabled).toBe(true)
    expect(full.textContent).toBe('Full Access (More than 1002.1 allows)')
    expect(options(select).filter((one) => one.disabled)).toEqual([full])
    // A browser doesn't let a greyed-out option be chosen
    await userEvent.selectOptions(select, 'full-access')
    expect((select as HTMLSelectElement).value).toBe('read-write')
    expect(onLevel).not.toHaveBeenCalled()
    // Another row the parent allows Full Access isn't greyed
    expect(options(within(table).getByRole('combobox', { name: 'Access for Chris Doyle' })).some((one) => one.disabled)).toBe(false)
  })

  it('takes its name from a heading where one is given, as a dialog with two tables does', () => {
    render(
      <>
        <h3 id="exceptions">Exceptions for This Document</h3>
        <AccessRows name="Lease.docx" labelledBy="exceptions" kind="document" rows={[chris]} editable={false} onLevel={() => {}} onRemove={() => {}} />
      </>,
    )
    const table = screen.getByRole('table', { name: 'Exceptions for This Document' })
    expect(table.hasAttribute('aria-label')).toBe(false)
  })

  it("doesn't grey out the level a row is at, though the parent wouldn't allow it, so it can be kept", async () => {
    const { onLevel, table } = draw({ limit: { parent: '1002.1', allowed: (row) => (row.key === 'g2' ? [] : ['read-only', 'read-write', 'full-access']) } })
    const select = within(table).getByRole('combobox', { name: 'Access for Property Group' })
    expect((select as HTMLSelectElement).value).toBe('read-write')
    expect(options(select).map((one) => [one.textContent, one.disabled])).toEqual([
      ['Read Only (More than 1002.1 allows)', true],
      ['Read/Write', false],
      ['Full Access (More than 1002.1 allows)', true],
    ])
    await userEvent.selectOptions(select, 'full-access')
    expect(onLevel).not.toHaveBeenCalled()
  })

  it("draws a locked row's level as text, with nothing to remove it by", () => {
    const { table } = draw({ locked: (row) => row.key === 'g1' })
    expect(within(table).queryByRole('combobox', { name: 'Access for Lease Team – Owners' })).toBeNull()
    expect(within(table).queryByRole('button', { name: 'Remove Lease Team – Owners' })).toBeNull()
    expect(within(table).getByRole('button', { name: 'Remove Property Group' })).toBeTruthy()
  })

  it("moves the focus to the next row's Remove once a row is removed, and to the caller's when none follows", async () => {
    const after = vi.fn()
    function Removing() {
      const [rows, setRows] = useState([property, records])
      return <AccessRows name="Drafts" kind="folder" rows={rows} editable onLevel={() => {}} onRemove={(row) => setRows(rows.filter((one) => one !== row))} afterLastRemoved={after} />
    }
    render(<Removing />)
    await userEvent.click(screen.getByRole('button', { name: 'Remove Property Group' }))
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Remove Records' }))
    expect(after).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: 'Remove Records' }))
    expect(after).toHaveBeenCalledTimes(1)
  })

  it("shows a document's levels by its own 21 permissions", () => {
    const { table } = draw({ kind: 'document', editable: false, rows: [grant('g2', 'Property Group', permissionsOf('read-write', 'document')), grant('g4', 'Partners', permissionsOf('full-access', 'folder'))] })
    expect(within(table).getAllByRole('row').slice(1).map((row) => row.querySelector('td')!.textContent)).toEqual(['Read/Write', 'Custom'])
  })

  it('marks the owner', () => {
    const { table } = draw({ editable: false, rows: [{ ...owners, name: 'Tom Reeve', person: true, owner: true }] })
    expect(within(table).getAllByRole('rowheader')[0]!.textContent).toBe('Tom Reeve Owner')
  })
})
