// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { documents, drafts, folder, workspace } from '../test/fakeApi'
import { finalName, startingName, targetOf, whySaveIsOff } from './target'

const shownDocuments = { kind: 'folder', id: documents.id, name: documents.name } as const

describe('The target folder', () => {
  it('is the folder selected, over the folder shown', () => {
    expect(targetOf(shownDocuments, drafts, documents)).toBe(drafts)
  })

  it('is the folder shown when nothing is selected', () => {
    expect(targetOf(shownDocuments, null, documents)).toBe(documents)
  })

  it('is none for a matter or a list shown with nothing selected', () => {
    expect(targetOf({ kind: 'matter', id: workspace.id, name: '1.1 – Smoke Matter' }, null, workspace)).toBeNull()
    expect(targetOf({ kind: 'recent', of: 'folders' }, null, undefined)).toBeNull()
    expect(targetOf({ kind: 'search', scope: 'folders', words: 'smoke' }, null, undefined)).toBeNull()
  })

  it("is none while the folder shown isn't known, or is another's", () => {
    expect(targetOf(shownDocuments, null, undefined)).toBeNull()
    expect(targetOf(shownDocuments, null, drafts)).toBeNull()
  })
})

describe('Why Save is off', () => {
  const ready = { target: drafts, form: 'ready', name: 'Engagement letter', formats: ['odt'], missing: [], signedOut: false } as const

  it('says nothing when the document can be saved', () => {
    expect(whySaveIsOff(ready)).toBeNull()
  })

  it('says each reason, the first that applies', () => {
    const all = { signedOut: true, formats: [], target: null, form: 'loading', name: '', missing: [{ label: 'Document Type' }] } as const
    expect(whySaveIsOff(all)).toBe('Healdan Helper is no longer signed in. Close this window and save again.')
    expect(whySaveIsOff({ ...all, signedOut: false })).toBe("LibreOffice didn't say which formats it can save in.")
    expect(whySaveIsOff({ ...all, signedOut: false, formats: ['odt'] })).toBe('Choose a folder to file the document in.')
    expect(whySaveIsOff({ ...all, signedOut: false, formats: ['odt'], target: drafts })).toBe('Loading the properties…')
    expect(whySaveIsOff({ ...all, signedOut: false, formats: ['odt'], target: drafts, form: 'failed' })).toBe("The properties couldn't be read from Healdan. Try again in a moment.")
    expect(whySaveIsOff({ ...all, signedOut: false, formats: ['odt'], target: drafts, form: 'ready' })).toBe('Give the document a name.')
    expect(whySaveIsOff({ ...ready, missing: [{ label: 'Document Type' }, { label: 'Author' }] })).toBe('Fill in Document Type.')
  })

  it("won't save into a folder that can't take documents: a matter's own, a search folder, or one without the right", () => {
    for (const target of [workspace, folder(drafts.path, { kind: 'searchFolder', canFile: false }), folder(drafts.path, { canFile: false })]) {
      expect(whySaveIsOff({ ...ready, target })).toBe('Choose a folder to file the document in.')
    }
  })

  it('counts a name of spaces alone as none', () => {
    expect(whySaveIsOff({ ...ready, name: '   ' })).toBe('Give the document a name.')
  })
})

describe("The document's name", () => {
  it('drops an extension of the formats offered, as the format adds its own, and the spaces around it', () => {
    expect(finalName(' Lease.docx ', ['odt', 'docx'])).toBe('Lease')
    expect(finalName('Lease.DOCX', ['odt', 'docx'])).toBe('Lease')
    expect(finalName('Lease.pdf', ['odt', 'docx'])).toBe('Lease.pdf')
  })

  it('is none when it is an offered extension alone', () => {
    expect(finalName('.docx', ['odt', 'docx'])).toBe('')
    expect(whySaveIsOff({ target: drafts, form: 'ready', name: finalName('.docx', ['odt', 'docx']), formats: ['odt', 'docx'], missing: [], signedOut: false })).toBe('Give the document a name.')
  })

  it("starts, for Save as New Document, as the original's name without its extension", () => {
    expect(startingName('Letter to Jane Smith.odt')).toBe('Letter to Jane Smith')
    expect(startingName('Notes')).toBe('Notes')
    expect(startingName('.profile')).toBe('.profile')
  })
})
