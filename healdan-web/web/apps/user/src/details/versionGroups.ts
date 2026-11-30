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
 * The timeline grouped by version, in the order the server gives it (newest first): each group's rows keep that order, and
 * the groups follow their newest rows. A version whose rows aren't together (dates that disagree with the numbers) is still
 * one group, where its newest row stands.
 */
export function groupVersions(rows: readonly VersionView[]): VersionGroup[] {
  const groups: VersionGroup[] = []
  const byMajor = new Map<string, VersionGroup>()
  for (const row of rows) {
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
