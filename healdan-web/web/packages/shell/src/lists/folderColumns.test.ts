// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { setLabels } from '@healdan/ui'
import adminSchema from '../../../api/src/admin-schema.d.ts?raw'
import schema from '../../../api/src/schema.d.ts?raw'
import { FOLDER_COLUMN_IDS, folderColumnNames, STANDARD_FOLDER_COLUMNS } from './folderColumns'

/** The members of the `BuiltInListColumn` union in a generated schema file, in its order */
function members(text: string): string[] {
  const line = text.split('\n').find((one) => /^\s*BuiltInListColumn: "/.test(one))
  if (!line) throw new Error('No BuiltInListColumn')
  return [...line.matchAll(/"(\w+)"/g)].map((match) => match[1]!)
}

describe('the folder list columns', () => {
  it('are the BuiltInListColumn members of both generated schemas', () => {
    expect([...FOLDER_COLUMN_IDS]).toEqual(members(schema))
    expect([...FOLDER_COLUMN_IDS]).toEqual(members(adminSchema))
  })

  it('start with the standard five', () => {
    expect([...STANDARD_FOLDER_COLUMNS]).toEqual(['title', 'docNumber', 'version', 'author', 'edited'])
    expect(FOLDER_COLUMN_IDS.slice(0, 5)).toEqual(STANDARD_FOLDER_COLUMNS)
  })

  it('are named one each, From as From, and Matter as the firm says it', () => {
    setLabels({ matter: 'Case', matters: 'Cases' })
    const names = folderColumnNames()
    expect(names.map((one) => one.id)).toEqual([...FOLDER_COLUMN_IDS])
    expect(names.find((one) => one.id === 'from')?.name).toBe('From')
    expect(names.find((one) => one.id === 'matter')?.name).toBe('Case')
    setLabels({ matter: 'Matter', matters: 'Matters' })
  })
})
