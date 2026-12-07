// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { inOrder, type Permission } from './levels'

/**
 * A row of who can use a folder or a document as an editor holds it: a group, or a person, with exactly what it grants.
 * A row the server listed has its group's id, a person's own group's included; a person added here has only their id
 * (P2-R15).
 */
export interface Grant {
  /** `g` and the group's id, or `u` and the person's */
  key: string
  /** The group, or the person's own group; null only for a person added here */
  groupId: number | null
  userId: number | null
  person: boolean
  name: string
  /** The matter's owner's row */
  owner: boolean
  permissions: Permission[]
}

/** A row as both contracts' `AccessRow` gives it, the fields a Grant takes */
export interface ListedRow {
  groupId: number
  userId: number | null
  person: boolean
  name: string
  owner: boolean
  permissions: readonly Permission[]
}

export function grantOf(row: ListedRow): Grant {
  const person = row.person && row.userId !== null
  return {
    key: person ? `u${row.userId}` : `g${row.groupId}`,
    groupId: row.groupId,
    userId: row.userId,
    person,
    name: row.name,
    owner: row.owner,
    permissions: inOrder(row.permissions),
  }
}

/** The rows as the server lists them: groups first, then people, each by name, ignoring case */
export function sortGrants(grants: readonly Grant[]): Grant[] {
  return [...grants].sort((a, b) => Number(a.person) - Number(b.person) || a.name.localeCompare(b.name, 'en', { sensitivity: 'base' }))
}

/** Whether two lists of rows grant the same, row for row */
export function sameGrants(a: readonly Grant[], b: readonly Grant[]): boolean {
  return a.length === b.length && a.every((one, i) => one.key === b[i]!.key && one.permissions.join() === b[i]!.permissions.join())
}

/** The groups and people the rows hold already, which Add Person or Group doesn't offer again */
export function takenBy(rows: readonly Grant[]): { groups: ReadonlySet<number>; people: ReadonlySet<number> } {
  return {
    groups: new Set(rows.filter((row) => !row.person && row.groupId !== null).map((row) => row.groupId!)),
    people: new Set(rows.filter((row) => row.person && row.userId !== null).map((row) => row.userId!)),
  }
}
