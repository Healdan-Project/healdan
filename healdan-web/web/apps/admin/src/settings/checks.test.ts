// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { problem, settingsFieldProblem } from '../test/fakeApi'
import { fieldSentences } from './checks'

describe('fieldSentences', () => {
  it("gives each field the server's sentence for it, else the catalogue's word for its code", () => {
    const said = fieldSentences(
      settingsFieldProblem({ field: 'removedDays', code: 'out-of-range', detail: 'Removed items are kept from 1 to 365 days.' }, { field: 'largestFileMb', code: 'required', detail: ' ' }),
    )
    expect([...said]).toEqual([
      ['removedDays', 'Removed items are kept from 1 to 365 days.'],
      ['largestFileMb', 'This needs a value.'],
    ])
  })

  it('keeps the first sentence for a field named twice, as fieldErrors keeps the first word', () => {
    const said = fieldSentences(
      settingsFieldProblem({ field: 'deviceMaxDays', code: 'out-of-range', detail: 'The first sentence.' }, { field: 'deviceMaxDays', code: 'out-of-range', detail: 'The second sentence.' }),
    )
    expect(said.get('deviceMaxDays')).toBe('The first sentence.')
  })

  it('says nothing of any refusal but a 422 validation', () => {
    expect(fieldSentences(problem(409, 'refused', 'A rule.')).size).toBe(0)
    expect(fieldSentences(new Error('x')).size).toBe(0)
  })
})
