// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { describe, expect, it } from 'vitest'
import { holderLine } from './holds'

type S = components['schemas']

const ME = 1

function hold(by: number | null, name: string | null, device?: string, kind: S['HoldView']['kind'] = 'checkout'): S['HoldView'] {
  return {
    kind,
    by: by === null ? null : { id: by, name },
    since: '2026-12-09T10:00:00Z',
    device: device === undefined ? null : { id: 'device-1', name: device, app: 'LibreOffice' },
    heldOn: device === undefined ? null : { name: device, app: 'LibreOffice' },
  }
}

// The native window's words (the helper's Holds.Text and its HoldsAndTimesTests), capitalised, as the line starts with them
describe('The holder line', () => {
  it("says who holds a document, in the native window's words", () => {
    expect(holderLine(hold(ME, 'Robert Example', 'Healdan Helper on MacBook'), ME)).toBe('Checked out to you on MacBook')
    // From the web page: no device
    expect(holderLine(hold(ME, 'Robert Example'), ME)).toBe('Checked out to you')
    expect(holderLine(hold(2, 'Jane Smith'), ME)).toBe('Checked out to Jane Smith')
    expect(holderLine(hold(null, null), ME)).toBe('Checked out to someone')
    expect(holderLine(hold(2, null), ME)).toBe('Checked out to someone')
    expect(holderLine(hold(2, 'Jane Smith', undefined, 'lock'), ME)).toBe('Locked by Jane Smith')
    expect(holderLine(hold(ME, 'Robert Example', undefined, 'lock'), ME)).toBe('Locked by you')
    expect(holderLine(null, ME)).toBeUndefined()
  })

  it("reads every hold as someone's while the person isn't known yet", () => {
    expect(holderLine(hold(ME, 'Robert Example', 'Healdan Helper on MacBook'), undefined)).toBe('Checked out to Robert Example')
  })

  it("names the computer as the native window does: without the helper's prefix, or another computer for none", () => {
    expect(holderLine(hold(ME, 'Robert Example', '  Healdan Helper on  Studio Mac '), ME)).toBe('Checked out to you on Studio Mac')
    expect(holderLine(hold(ME, 'Robert Example', 'Word on Desk PC'), ME)).toBe('Checked out to you on Word on Desk PC')
    expect(holderLine(hold(ME, 'Robert Example', 'Healdan Helper on '), ME)).toBe('Checked out to you on Healdan Helper on')
    expect(holderLine(hold(ME, 'Robert Example', '  '), ME)).toBe('Checked out to you on another computer')
  })
})
