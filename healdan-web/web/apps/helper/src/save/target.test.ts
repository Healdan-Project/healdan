// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { documents, drafts, folder, letter, workspace } from '../test/fakeApi'
import { finalName, nameProblem, noFormatsLine, startingName, targetOf, whySaveIsOff } from './target'

const shownDocuments = { kind: 'folder', id: documents.id, name: documents.name } as const

describe('The target folder', () => {
  it('is the folder selected, over the folder shown', () => {
    expect(targetOf(shownDocuments, { kind: 'folder', folder: drafts }, documents)).toBe(drafts)
  })

  it('is the folder shown when a document is selected, which no new document goes in', () => {
    expect(targetOf(shownDocuments, { kind: 'document', document: letter }, documents)).toBe(documents)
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
  const ready = { target: drafts, form: 'ready', app: 'LibreOffice', name: 'Engagement letter', formats: ['odt'], format: 'odt', missing: [], signedOut: false } as const

  it('says nothing when the document can be saved', () => {
    expect(whySaveIsOff(ready)).toBeNull()
  })

  it('says each reason, the first that applies', () => {
    const all = { signedOut: true, app: 'LibreOffice', formats: [], format: null, target: null, form: 'loading', name: '', missing: [{ label: 'Document Type' }] } as const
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

  it('says a name the helper won\'t file in its words, before a required field', () => {
    expect(whySaveIsOff({ ...ready, name: 'Leases/2026', missing: [{ label: 'Document Type' }] })).toBe("A name can't contain / or \\.")
  })

  it('names the app that offered no formats, or none when the helper names none', () => {
    expect(noFormatsLine('LibreOffice')).toBe("LibreOffice didn't say which formats it can save in.")
    expect(noFormatsLine('Word')).toBe("Word didn't say which formats it can save in.")
    expect(noFormatsLine(' ')).toBe("The app didn't say which formats it can save in.")
    expect(whySaveIsOff({ ...ready, app: 'Excel', formats: [] })).toBe("Excel didn't say which formats it can save in.")
  })
})

// The helper's own cases (Healdan.Helper.Core.Tests: SaveNewTests' NamesAreChecked, ANameMustFitWithItsExtension and
// ANameTypedWithAnOfferedFormatsExtensionLosesIt, and SavePageBridgeTests' BadSaves), so the page refuses what it refuses
describe("The helper's rule for a name", () => {
  const characters = "A name can't contain / or \\."
  const tooLong = 'The name is too long: at most 255 characters with its extension.'
  it.each([
    ['', 'Give the document a name.'],
    ['   ', 'Give the document a name.'],
    ['A/B', characters],
    ['A\\B', characters],
    ['Tab\there', characters],
    ['Leases/2026', characters],
    ['Leases\\2026', characters],
    ['Lease\u0007', characters],
    ['Lease\nagreement', characters],
    ['Lease\u007f', characters],
    ['Lease\u0085', characters],
    ['Lease agreement', null],
    ['Re: A – Ünïcødé', null],
  ])('checks %j', (name, problem) => {
    expect(nameProblem(name, 'odt', ['odt', 'docx'])).toBe(problem)
  })

  it('counts the extension in the length', () => {
    expect(nameProblem('a'.repeat(251), 'odt', ['odt'])).toBeNull() // 255 with ".odt"
    expect(nameProblem('a'.repeat(252), 'odt', ['odt'])).toBe(tooLong)
    expect(nameProblem('a'.repeat(250), 'docx', ['docx'])).toBeNull()
    expect(nameProblem('a'.repeat(251), 'docx', ['docx'])).toBe(tooLong)
  })

  it('refuses an offered extension alone, as the helper does a save of one', () => {
    for (const typed of ['.docx', ' .ODT ']) expect(nameProblem(finalName(typed, ['odt', 'docx']), 'odt', ['odt', 'docx'])).toBe('Give the document a name.')
    expect(nameProblem(finalName('.pdf', ['odt', 'docx']), 'odt', ['odt', 'docx'])).toBeNull()
  })
})

describe("The document's name", () => {
  it('drops an extension of the formats offered, as the format adds its own, and the spaces around it', () => {
    expect(finalName(' Lease.docx ', ['odt', 'docx'])).toBe('Lease')
    expect(finalName('Lease.DOCX', ['odt', 'docx'])).toBe('Lease')
    expect(finalName('Lease.pdf', ['odt', 'docx'])).toBe('Lease.pdf')
  })

  it("keeps an offered extension alone, as the helper's does, which the rule refuses", () => {
    expect(finalName('.docx', ['odt', 'docx'])).toBe('.docx')
    expect(whySaveIsOff({ target: drafts, form: 'ready', app: 'LibreOffice', name: finalName('.docx', ['odt', 'docx']), formats: ['odt', 'docx'], format: 'odt', missing: [], signedOut: false })).toBe(
      'Give the document a name.',
    )
  })

  it('drops one extension only, the first offered format it ends with, as the helper does', () => {
    expect(finalName('Lease.odt.docx', ['odt', 'docx'])).toBe('Lease.odt')
    expect(finalName('Lease', ['odt', 'docx'])).toBe('Lease')
  })

  it("starts, for Save as New Document, as the original's name without its extension", () => {
    expect(startingName('Letter to Jane Smith.odt')).toBe('Letter to Jane Smith')
    expect(startingName('Notes')).toBe('Notes')
    expect(startingName('.profile')).toBe('.profile')
  })
})
