// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'

type VersionView = components['schemas']['VersionView']

/** A version (the major number) and its rows on the timeline, newest first (#303) */
export interface VersionGroup {
  /** The major number, `2` for 2.0 to 2.14 */
  major: string
  /** The group's newest row, which the collapsed row shows */
  latest: VersionView
  /** The group's other rows, newest first */
  earlier: VersionView[]
}

/** A row's version: the number before the dot (`2` for `2.7`), or the whole number when it has none. */
export function majorOf(version: string): string {
  const dot = version.indexOf('.')
  return dot < 0 ? version : version.slice(0, dot)
}

/** Whether the row is a save, rather than a change of properties, a move or a rename that kept the file (`listVersions`) */
export function isSave(row: VersionView): boolean {
  return row.fileVersion === row.version
}

/**
 * Whether all of a version's rows have come: its first one has, `2.0` for version 2, which every version starts with and
 * which the server sends after the rest of it, newest first. It's looked for anywhere in the version, not only last, as
 * the rows are in date order and dates may disagree with the numbers. A version whose first row hasn't come (on a page
 * still to load, or deleted in the Classic Interface) may have more.
 */
export function isComplete(group: VersionGroup): boolean {
  const first = `${group.major}.0`
  return group.latest.version === first || group.earlier.some((row) => row.version === first)
}

/**
 * The timeline grouped by version, in the order the server gives it (newest first): each group's rows keep that order, and
 * the groups follow their newest rows. A version whose rows aren't together (dates that disagree with the numbers) is still
 * one group, where its newest row stands. A row that comes again is left out: pages are asked for by offset, so a row
 * added between two of them moves the next one's start back.
 */
export function groupVersions(rows: readonly VersionView[]): VersionGroup[] {
  const groups: VersionGroup[] = []
  const byMajor = new Map<string, VersionGroup>()
  const seen = new Set<string>()
  for (const row of rows) {
    if (seen.has(row.version)) continue
    seen.add(row.version)
    const major = majorOf(row.version)
    const group = byMajor.get(major)
    if (group) {
      group.earlier.push(row)
    } else {
      const created = { major, latest: row, earlier: [] }
      byMajor.set(major, created)
      groups.push(created)
    }
  }
  return groups
}
