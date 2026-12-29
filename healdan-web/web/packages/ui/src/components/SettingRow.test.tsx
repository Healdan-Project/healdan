// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { typedNumber } from '../typedNumber'
import { SettingNumber, SettingRow, SettingSelect, SettingsSection, SettingSwitch } from './SettingRow'

const describedAs = (element: Element) => (element.getAttribute('aria-describedby') ?? '').split(' ').map((id) => document.getElementById(id)?.textContent)

describe('SettingRow', () => {
  it('names its control by the label, and describes it by the unit, the hint and the problem, in that order', async () => {
    const { container } = render(
      <SettingsSection title="Passwords">
        <SettingRow label="Minimum Length" hint="At least 8." unit="characters" error="Use 8 or more.">
          {(control) => <SettingNumber control={control} value={4} onChange={() => undefined} />}
        </SettingRow>
      </SettingsSection>,
    )
    const box = screen.getByRole('textbox', { name: 'Minimum Length' })
    expect(describedAs(box)).toEqual(['characters', 'At least 8.', 'Use 8 or more.'])
    expect(box.getAttribute('aria-invalid')).toBe('true')
    expect(screen.getByRole('region', { name: 'Passwords' })).toBeTruthy()
    expect(screen.getByRole('heading', { level: 2, name: 'Passwords' })).toBeTruthy()
    await expectNoAxeViolations(container)
  })

  it('keeps a number as typed while it is the value, in the unit the field shows', async () => {
    const user = userEvent.setup()
    const sent: number[] = []
    function Row() {
      const [value, setValue] = useState(1024)
      return (
        <SettingRow label="Size">
          {(control) => (
            <SettingNumber
              control={control}
              value={value}
              scale={1024}
              onChange={(next) => {
                sent.push(next)
                setValue(next)
              }}
            />
          )}
        </SettingRow>
      )
    }
    render(<Row />)
    const box = screen.getByRole<HTMLInputElement>('textbox', { name: 'Size' })
    expect(box.value).toBe('1')
    await user.type(box, '.50')
    expect(box.value).toBe('1.50')
    expect(sent.at(-1)).toBe(1536)
  })

  it('draws a switch and a pick from a list, named by their rows', () => {
    render(
      <>
        <SettingRow label="Offer It">{(control) => <SettingSwitch control={control} checked onChange={() => undefined} />}</SettingRow>
        <SettingRow label="Class">{(control) => <SettingSelect control={control} value="b" options={[{ value: 'a', label: 'A' }, { value: 'b', label: 'B' }]} onChange={() => undefined} />}</SettingRow>
      </>,
    )
    expect(screen.getByRole<HTMLInputElement>('switch', { name: 'Offer It' }).checked).toBe(true)
    expect(screen.getByRole<HTMLSelectElement>('combobox', { name: 'Class' }).value).toBe('b')
  })
})

describe('typedNumber', () => {
  it('reads digits with at most one decimal point, and nothing else', () => {
    expect([' 12 ', '1.5', '.5'].map(typedNumber)).toEqual([12, 1.5, 0.5])
    expect(['', '-1', '1e3', '0x10', '1,000', '1.2.3'].map(typedNumber).every(Number.isNaN)).toBe(true)
  })
})
