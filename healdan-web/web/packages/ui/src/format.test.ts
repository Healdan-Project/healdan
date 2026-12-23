// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { formatCount, formatDate, formatDateAndTime, formatDateTime, formatDay, formatNumber, formatSize, formatVersion, initials } from './format'

describe('formatDate', () => {
  it("shows today's time", () => {
    const now = new Date()
    now.setHours(9, 42, 0, 0)
    const expected = new Intl.DateTimeFormat(undefined, { hour: 'numeric', minute: '2-digit' }).format(now)
    expect(formatDate(now.toISOString())).toBe(expected)
  })

  it("shows another day's month, day and year", () => {
    const other = new Date(2026, 8, 29, 12, 0)
    const expected = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', year: 'numeric' }).format(other)
    expect(formatDate(other.toISOString())).toBe(expected)
    expect(formatDate(other.toISOString())).toContain('2026')
  })

  it('shows both date and time in formatDateTime', () => {
    const other = new Date(2026, 8, 29, 14, 5)
    const text = formatDateTime(other.toISOString())
    expect(text).toContain('2026')
    expect(text).toMatch(/2:05/)
  })

  it('shows nothing for an empty or invalid value', () => {
    for (const bad of ['', 'not a date']) {
      expect(formatDate(bad)).toBe('')
      expect(formatDateTime(bad)).toBe('')
      expect(formatDateAndTime(bad)).toBeUndefined()
    }
  })

  it('gives the date and the time apart in formatDateAndTime, as formatDateTime writes them', () => {
    const other = new Date(2026, 10, 7, 10, 14)
    const parts = formatDateAndTime(other.toISOString())
    expect(parts?.date).toBe(new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' }).format(other))
    expect(parts?.date).toContain('2026')
    expect(parts?.time).toMatch(/10:14/)
    expect(parts?.time).not.toContain('2026')
  })
})

describe('formatVersion', () => {
  it('writes a version as Healdan numbers it: a whole version alone, a snapshot with its minor number', () => {
    expect(formatVersion('3.0')).toBe('3')
    expect(formatVersion('1.0')).toBe('1')
    expect(formatVersion('2.1')).toBe('2.1')
    expect(formatVersion('10.0')).toBe('10')
    expect(formatVersion('10.10')).toBe('10.10')
  })
})

describe('formatDay', () => {
  it('shows a day as the person reads it, never moved by the time zone', () => {
    expect(formatDay('2026-11-02')).toBe('Nov 2, 2026')
    expect(formatDay('2026-01-01')).toBe('Jan 1, 2026')
  })

  it('shows nothing for what is not a day', () => {
    expect(formatDay('soon')).toBe('')
    expect(formatDay('')).toBe('')
  })
})

describe('formatCount', () => {
  it('groups a count as US English does', () => {
    expect(formatCount(0)).toBe('0')
    expect(formatCount(812)).toBe('812')
    expect(formatCount(3902)).toBe('3,902')
    expect(formatCount(1_234_567)).toBe('1,234,567')
  })
})

describe('formatNumber', () => {
  it('groups a decimal number written as text, with every digit it has', () => {
    expect(formatNumber('500')).toBe('500')
    expect(formatNumber('-2000')).toBe('-2,000')
    expect(formatNumber('1250.12345')).toBe('1,250.12345')
    expect(formatNumber('123456789012345678901234567890')).toBe('123,456,789,012,345,678,901,234,567,890')
    expect(formatNumber('5.')).toBe('5')
    expect(formatNumber('.5')).toBe('0.5')
  })
})

describe('formatSize', () => {
  it('shows a size in the units people read', () => {
    expect(formatSize(0)).toBe('0 B')
    expect(formatSize(512)).toBe('512 B')
    expect(formatSize(1023)).toBe('1,023 B')
    expect(formatSize(1024)).toBe('1 KB')
    expect(formatSize(214_000)).toBe('209 KB')
    expect(formatSize(1_468_006)).toBe('1.4 MB')
    expect(formatSize(10 * 1024 * 1024)).toBe('10 MB')
    expect(formatSize(3 * 1024 ** 3)).toBe('3 GB')
  })

  it('shows nothing for what is not a size', () => {
    expect(formatSize(-1)).toBe('')
    expect(formatSize(Number.NaN)).toBe('')
  })
})

describe('initials', () => {
  it("gives a name's initials: the first letters of its first and last words", () => {
    expect(initials('Helen Ashcombe')).toBe('HA')
    expect(initials('Mary Jane Watson')).toBe('MW')
    expect(initials('Priya')).toBe('P')
    expect(initials('priya nair')).toBe('PN')
    expect(initials(' ')).toBe('')
  })
})
