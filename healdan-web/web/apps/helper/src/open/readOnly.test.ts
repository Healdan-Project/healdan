// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { engagement, lease, minutes, versionRow } from '../test/fakeApi'
import { opensReadOnly, readOnlyWhy, versionToSend } from './readOnly'

const OFFICE = ['.docx', '.xlsx', '.pptx', '.odt']

describe('Opening read-only', () => {
  // The helper pages' Review Focus 2: after a Properties save the newest row holds the current file under a newer number
  it('a row holding the current file opens it for editing', () => {
    const document = { ...engagement, version: '1.3', fileVersion: '1.2' }
    const row = versionRow('1.3', '1.2', 'event.changed')
    expect(versionToSend(document, row)).toBeNull()
    expect(readOnlyWhy(document, row.fileVersion, OFFICE)).toBeNull()
  })

  it('an older file version is read-only and is sent', () => {
    const document = { ...engagement, version: '1.3', fileVersion: '1.2' }
    const row = versionRow('1.1')
    expect(versionToSend(document, row)).toBe('1.1')
    expect(readOnlyWhy(document, row.fileVersion, OFFICE)).toBe('older')
  })

  it('sends no version when none is picked', () => {
    expect(versionToSend(engagement, null)).toBeNull()
    expect(readOnlyWhy(engagement, null, OFFICE)).toBeNull()
  })

  it('a PDF opens read-only unless .pdf is editable', () => {
    expect(opensReadOnly('Board minutes.pdf', OFFICE)).toBe(true)
    expect(readOnlyWhy(minutes, null, OFFICE)).toBe('defaultApp')
    expect(opensReadOnly('Board minutes.pdf', [...OFFICE, '.pdf'])).toBe(false)
    expect(readOnlyWhy(minutes, null, [...OFFICE, '.pdf'])).toBeNull()
  })

  it('reads the extension in lower case, and takes a name with none, or ending in a dot, as one that opens read-only', () => {
    expect(opensReadOnly('MINUTES.PDF', ['.pdf'])).toBe(false)
    expect(opensReadOnly('Lease.v2.DOCX', OFFICE)).toBe(false)
    expect(opensReadOnly('Notes', OFFICE)).toBe(true)
    expect(opensReadOnly('Notes.', OFFICE)).toBe(true)
  })

  it('a document the person may not edit opens read-only; one someone holds is left to the helper, as its window does', () => {
    expect(readOnlyWhy({ ...engagement, canEdit: false }, null, OFFICE)).toBe('mayNotEdit')
    // A hold says who has it on its own line; the helper opens it read-only when the time comes
    expect(readOnlyWhy(lease, null, OFFICE)).toBeNull()
    // One the helper can't open at all opens neither way: the page says so instead
    expect(readOnlyWhy({ ...engagement, canEdit: false, canOpen: false }, null, OFFICE)).toBeNull()
  })

  it('says an older version first, then that the person may not edit it, then the default app', () => {
    const pdf = { ...minutes, canEdit: false }
    expect(readOnlyWhy(pdf, '1.0', OFFICE)).toBe('older')
    expect(readOnlyWhy(pdf, null, OFFICE)).toBe('mayNotEdit')
  })
})
