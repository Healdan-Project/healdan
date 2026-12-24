// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { compareKeys, textKey, timeKey, type SortKey } from '@healdan/shell'
import type { PropertyColumn } from './propertyColumns'

/**
 * A custom property's value as a sort key, by the server's rules for the property's type: text ignoring case, a number by
 * its amount, a date by its moment, No before Yes, and a person by the name shown. None for no value, or one of another type.
 */
export function propertyKey({ type }: PropertyColumn, value: unknown): SortKey {
  switch (type) {
    case 'string':
      return typeof value === 'string' ? textKey(value) : null
    case 'integer':
    case 'decimal':
      return typeof value === 'number' ? [value] : null
    case 'date':
      return typeof value === 'string' ? timeKey(value) : null
    case 'boolean':
      return typeof value === 'boolean' ? [Number(value)] : null
    case 'user': {
      if (typeof value !== 'object' || value === null) return null
      const { username, displayName } = value as { username?: string; displayName?: string }
      return textKey(displayName || username)
    }
    // A type this app doesn't know, from a later server
    default:
      return null
  }
}

/** Ascending, in the server's order for the property's type. Both values are present: `sortRows` puts a row with none last. */
export function comparePropertyValues(column: PropertyColumn, a: unknown, b: unknown): number {
  return compareKeys(propertyKey(column, a) ?? [], propertyKey(column, b) ?? [])
}
