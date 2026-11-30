// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { versionRow } from '../test/fakeApi'
import { groupVersions, isSave, majorOf } from './versionGroups'

const row = (version: string, fileVersion = version) => versionRow({ version, fileVersion, kind: version.endsWith('.0') ? 'version' : 'snapshot' })

describe('groupVersions', () => {
  it('puts each version first, with its earlier rows under it, newest first', () => {
    const groups = groupVersions([row('3.0'), row('2.2'), row('2.1', '2.0'), row('2.0'), row('1.0')])

    expect(groups.map((g) => [g.major, g.latest.version, g.earlier.map((r) => r.version)])).toEqual([
      ['3', '3.0', []],
      ['2', '2.2', ['2.1', '2.0']],
      ['1', '1.0', []],
    ])
  })

  it('keeps a version together where its newest row stands, should the dates disagree with the numbers', () => {
    const groups = groupVersions([row('2.1'), row('1.1'), row('2.0'), row('1.0')])

    expect(groups.map((g) => [g.major, g.latest.version, g.earlier.map((r) => r.version)])).toEqual([
      ['2', '2.1', ['2.0']],
      ['1', '1.1', ['1.0']],
    ])
  })

  it('has no groups for no rows', () => {
    expect(groupVersions([])).toEqual([])
  })
})

describe('majorOf', () => {
  it('is the number before the dot', () => {
    expect(majorOf('2.14')).toBe('2')
    expect(majorOf('10.0')).toBe('10')
    expect(majorOf('7')).toBe('7')
  })
})

describe('isSave', () => {
  it('is a row whose file is its own', () => {
    expect(isSave(row('2.1'))).toBe(true)
    expect(isSave(row('2.1', '2.0'))).toBe(false)
  })
})
