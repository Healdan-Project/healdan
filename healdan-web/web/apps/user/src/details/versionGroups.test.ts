// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { versionRow } from '../test/fakeApi'
import { groupVersions, isComplete, isSave, majorOf } from './versionGroups'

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

  it('leaves out a row that comes again, as one does when a row is added between two pages', () => {
    const groups = groupVersions([row('3.1'), row('3.0'), row('2.1'), row('2.1'), row('2.0')])

    expect(groups.map((g) => [g.major, g.latest.version, g.earlier.map((r) => r.version)])).toEqual([
      ['3', '3.1', ['3.0']],
      ['2', '2.1', ['2.0']],
    ])
  })
})

describe('isComplete', () => {
  it("is whether the version's first row has come", () => {
    const [two, one] = groupVersions([row('2.2'), row('2.1'), row('1.1'), row('1.0')])
    expect(isComplete(two!)).toBe(false)
    expect(isComplete(one!)).toBe(true)
    expect(isComplete(groupVersions([row('3.0')])[0]!)).toBe(true)
    // Dates that disagree with the numbers put 2.0 before 2.1, and the version has still all come
    expect(isComplete(groupVersions([row('2.2'), row('2.0'), row('2.1')])[0]!)).toBe(true)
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
