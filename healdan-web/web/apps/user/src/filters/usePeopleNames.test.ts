// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { renderHook } from '@testing-library/react'
import { expect, it } from 'vitest'
import { document } from '../test/fakeApi'
import type { Hit } from '../views/useListing'
import { usePeopleNames } from './usePeopleNames'

it("usePeopleNames names a row's people, and passes over a null", () => {
  const properties = { approver: { username: 'pnair', displayName: 'Priya Nair' }, reviewer: null }
  // The contract has no null, so the types don't either
  const rows = [document({ properties: properties as unknown as Extract<Hit, { type: 'document' }>['properties'] })]
  expect([...renderHook(() => usePeopleNames(rows, undefined)).result.current]).toEqual([['pnair', 'Priya Nair']])
})
