// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, renderHook, waitFor } from '@testing-library/react'
import { QueryClientProvider } from '@tanstack/react-query'
import { createElement, type ReactNode } from 'react'
import { createQueryClient, createSignedOut, ServicesProvider } from '@healdan/shell'
import { describe, expect, it } from 'vitest'
import { documents, drafts, fakeApi, letter, workspace } from '../test/fakeApi'
import { navPlaceOf, useBrowse, type Shown } from './useBrowse'

function browse(start: Shown) {
  const api = fakeApi()
  const client = createQueryClient({ retry: false })
  const wrapper = ({ children }: { children: ReactNode }) =>
    createElement(ServicesProvider, { api, signedOut: createSignedOut(), children: createElement(QueryClientProvider, { client }, children) })
  return renderHook(() => useBrowse(start), { wrapper }).result
}

const recentFolders: Shown = { kind: 'recent', of: 'folders' }
const atDocuments: Shown = { kind: 'folder', id: documents.id, name: 'Documents' }
const atDrafts: Shown = { kind: 'folder', id: drafts.id, name: 'Drafts' }
const atMatter: Shown = { kind: 'matter', id: workspace.id, name: '1.1 – Smoke Matter' }

describe('Browsing', () => {
  it('starts where it is told, with nothing selected and nowhere to go back or forward to', () => {
    const result = browse(recentFolders)
    expect(result.current.shown).toEqual(recentFolders)
    expect(result.current.selected).toBeNull()
    expect([result.current.canBack, result.current.canForward, result.current.canUp]).toEqual([false, false, false])
  })

  it('goes back to the first of two places opened, and forward to the second', () => {
    const result = browse(recentFolders)
    act(() => result.current.open(atDocuments))
    act(() => result.current.open(atDrafts))
    act(() => result.current.back())
    expect(result.current.shown).toEqual(atDocuments)
    expect(result.current.canForward).toBe(true)
    act(() => result.current.forward())
    expect(result.current.shown).toEqual(atDrafts)
    expect(result.current.canForward).toBe(false)
    act(() => result.current.back())
    act(() => result.current.back())
    expect(result.current.shown).toEqual(recentFolders)
    expect(result.current.canBack).toBe(false)
  })

  it('keeps a place apart from the document it names to select there, which Back and another place forget', () => {
    const result = browse(recentFolders)
    act(() => result.current.open({ ...atDocuments, select: letter.docNumber }))
    expect(result.current.shown).toEqual(atDocuments)
    expect(result.current.toSelect).toBe(letter.docNumber)
    act(() => result.current.back())
    expect(result.current.toSelect).toBeNull()
    act(() => result.current.forward())
    act(() => result.current.open({ ...atDocuments, select: letter.docNumber }))
    // The same place again goes nowhere new, and keeps what was selected until the list selects the document
    expect(result.current.canForward).toBe(false)
    act(() => result.current.select({ kind: 'folder', folder: drafts }))
    act(() => result.current.open({ ...atDocuments, select: letter.docNumber }))
    expect(result.current.selected).toEqual({ kind: 'folder', folder: drafts })
    act(() => result.current.selectedAsAsked())
    act(() => result.current.open(atDrafts))
    expect(result.current.toSelect).toBeNull()
    expect(result.current.selected).toBeNull()
  })

  it('forgets the places ahead when another is opened after going back', () => {
    const result = browse(recentFolders)
    act(() => result.current.open(atDocuments))
    act(() => result.current.back())
    act(() => result.current.open(atMatter))
    expect(result.current.canForward).toBe(false)
  })

  it('selects a folder, and forgets it on going elsewhere', () => {
    const result = browse(atDocuments)
    act(() => result.current.select({ kind: 'folder', folder: drafts }))
    expect(result.current.selected).toEqual({ kind: 'folder', folder: drafts })
    act(() => result.current.open(atMatter))
    expect(result.current.selected).toBeNull()
    act(() => result.current.select({ kind: 'folder', folder: drafts }))
    act(() => result.current.back())
    expect(result.current.selected).toBeNull()
  })

  it('selects a document, which the Open page opens, and forgets it on going elsewhere', () => {
    const result = browse(atDocuments)
    act(() => result.current.select({ kind: 'document', document: letter }))
    expect(result.current.selected).toEqual({ kind: 'document', document: letter })
    act(() => result.current.open(atDrafts))
    expect(result.current.selected).toBeNull()
  })

  it("goes to a doc #, which isn't a folder and has nowhere up", () => {
    const result = browse(atDocuments)
    act(() => result.current.open({ kind: 'jump', ref: '12v1.0' }))
    expect(result.current.shown).toEqual({ kind: 'jump', ref: '12v1.0' })
    expect(result.current.folder).toBeUndefined()
    expect(result.current.canUp).toBe(false)
    act(() => result.current.back())
    expect(result.current.shown).toEqual(atDocuments)
  })

  it("goes to a client, which isn't a folder, has nowhere up and isn't a place of the left pane's", () => {
    const atClient: Shown = { kind: 'client', number: 1, name: 'Smoke Client' }
    const result = browse(atDocuments)
    act(() => result.current.open(atClient))
    expect(result.current.shown).toEqual(atClient)
    expect(result.current.folder).toBeUndefined()
    expect(result.current.canUp).toBe(false)
    expect(navPlaceOf(atClient)).toBeUndefined()
    expect(navPlaceOf(atDocuments)).toEqual(atDocuments)
    act(() => result.current.back())
    expect(result.current.shown).toEqual(atDocuments)
  })

  it("goes up from a folder to its parent, from a matter's first folder to the matter, and no higher", async () => {
    const result = browse(atDrafts)
    await waitFor(() => expect(result.current.canUp).toBe(true))
    expect(result.current.folder).toEqual(drafts)
    act(() => result.current.up())
    expect(result.current.shown).toEqual(atDocuments)
    await waitFor(() => expect(result.current.folder).toEqual(documents))
    act(() => result.current.up())
    expect(result.current.shown).toEqual(atMatter)
    await waitFor(() => expect(result.current.folder).toEqual(workspace))
    expect(result.current.canUp).toBe(false)
  })

  it("can't go up from a list", () => {
    const result = browse({ kind: 'search', scope: 'matters', words: 'smoke' })
    expect(result.current.canUp).toBe(false)
    act(() => result.current.up())
    expect(result.current.shown).toEqual({ kind: 'search', scope: 'matters', words: 'smoke' })
  })
})
