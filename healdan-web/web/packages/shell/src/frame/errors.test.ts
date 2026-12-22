// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { ApiError } from '@healdan/api'
import { fieldErrors, isLostRequest, messageFor } from './errors'

// The shared catalogue's messages, for every code the User app's contract lists, are the User app's errors.test.ts.
describe("messageFor with an app's own catalogue", () => {
  const own = new Map([
    ['problems.only-here', 'A message only this app has.'],
    ['problems.not-found', 'Not found here.'],
  ])
  const catalogue = (key: string) => own.get(key)

  it("takes a code's message from the app's catalogue first", () => {
    expect(messageFor(new ApiError(409, 'only-here', 'server text', {}), catalogue)).toBe('A message only this app has.')
    expect(messageFor(new ApiError(404, 'not-found', 'server text', {}), catalogue)).toBe('Not found here.')
  })

  it("falls back to the shared catalogue for a code the app's lacks", () => {
    expect(messageFor(new ApiError(403, 'forbidden', 'x', {}), catalogue)).toBe("You don't have permission to do that.")
  })

  it('says Something went wrong for a code neither has, and for anything that is no problem', () => {
    expect(messageFor(new ApiError(500, 'no-such-code', 'secret detail', {}), catalogue)).toBe('Something went wrong.')
    expect(messageFor(new TypeError('Failed to fetch'), catalogue)).toBe('Something went wrong.')
  })

  it("takes Something went wrong from the app's catalogue when it has its own", () => {
    const unknown = (key: string) => (key === 'problems.unknown' ? 'Not that.' : undefined)
    expect(messageFor(new ApiError(500, 'no-such-code', 'x', {}), unknown)).toBe('Not that.')
    expect(messageFor(undefined, unknown)).toBe('Not that.')
  })
})

describe('fieldErrors', () => {
  it('says that a property is not for the Class', () => {
    const refusal = new ApiError(422, 'validation', 'x', { code: 'validation', fields: [{ field: 'invoiceno', code: 'not-for-class', detail: 'x' }] })
    expect(fieldErrors(refusal).get('invoiceno')).toBe("This property doesn't apply to the Class.")
  })

  it("says a field's too-many in general words, which fit any route, never one screen's limit", () => {
    const refusal = new ApiError(422, 'validation', 'x', { code: 'validation', fields: [{ field: 'items', code: 'too-many' }] })
    expect(fieldErrors(refusal).get('items')).toBe("That's more than can be taken at once.")
  })
})

// A request that got no answer from the server: the network failed, or a gateway between gave up and answered with a page of
// its own, while the server may still be at work on it
describe('isLostRequest', () => {
  it('is true for a network failure and a gateway that answered instead of the server', () => {
    expect(isLostRequest(new TypeError('Failed to fetch'))).toBe(true)
    for (const status of [502, 503, 504]) expect(isLostRequest(new ApiError(status, 'server-error', 'Gateway Timeout', '<html>'))).toBe(true)
  })

  it("is false for the server's own answers, a 503 among them", () => {
    expect(isLostRequest(new ApiError(503, 'storage-unreachable', 'x', {}))).toBe(false)
    expect(isLostRequest(new ApiError(500, 'server-error', 'x', {}))).toBe(false)
    expect(isLostRequest(new ApiError(409, 'refused', 'x', {}))).toBe(false)
    expect(isLostRequest(new Error('something else'))).toBe(false)
  })
})
