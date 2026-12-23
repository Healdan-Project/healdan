// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { QueryClient, QueryObserver } from '@tanstack/react-query'
import { describe, expect, it } from 'vitest'
import { keys } from '../queries'
import { document, messageView } from '../test/fakeApi'
import { invalidateDocumentLists, markDocumentListsStale, showDocument } from './refresh'

describe('invalidateDocumentLists', () => {
  // Each read of a message reads the whole email on the server, so only a message that shows a changed document is read again
  it('marks a filed email\'s message stale when it shows a changed document as an attachment\'s copy, and no other', async () => {
    const client = new QueryClient()
    const message = messageView()
    const savedAs = (docNumber: number | null) => ({ ...message, attachments: message.attachments.map((one, i) => (i === 0 ? { ...one, docNumber } : one)) })
    client.setQueryData(keys.message(10500, '1.0'), savedAs(10432))
    client.setQueryData(keys.message(10501, '1.0'), savedAs(10999))
    client.setQueryData(keys.message(10502, '1.0'), savedAs(null))

    await invalidateDocumentLists(client, [10432, 10433])
    expect(client.getQueryState(keys.message(10500, '1.0'))?.isInvalidated).toBe(true)
    expect(client.getQueryState(keys.message(10501, '1.0'))?.isInvalidated).toBe(false)
    expect(client.getQueryState(keys.message(10502, '1.0'))?.isInvalidated).toBe(false)
  })

  it('asks again for a message on show without waiting for it, as it reads the whole email on the server', async () => {
    const client = new QueryClient()
    const message = messageView()
    const key = keys.message(10500, '1.0')
    client.setQueryData(key, { ...message, attachments: [{ ...message.attachments[0]!, docNumber: 10432 }] })
    // On show, and its server never answering
    const unsubscribe = new QueryObserver(client, { queryKey: key, queryFn: () => new Promise<never>(() => {}), staleTime: Infinity }).subscribe(() => {})

    await invalidateDocumentLists(client, [10432])
    expect(client.getQueryState(key)?.fetchStatus).toBe('fetching')
    unsubscribe()
  })

  it('looks only at data with attachments under messages', async () => {
    const client = new QueryClient()
    client.setQueryData(['messages', 10500, 'parts'], { parts: [] })
    await expect(invalidateDocumentLists(client, [10432])).resolves.toBeDefined()
  })

  // A folder deleted or restored took documents the page can't name
  it('marks every message that shows an attachment\'s copy stale for a folder\'s change, and no other', async () => {
    const client = new QueryClient()
    const message = messageView()
    const savedAs = (docNumber: number | null) => ({ ...message, attachments: message.attachments.map((one, i) => (i === 0 ? { ...one, docNumber } : one)) })
    client.setQueryData(keys.message(10500, '1.0'), savedAs(10432))
    client.setQueryData(keys.message(10502, '1.0'), savedAs(null))

    await invalidateDocumentLists(client, 'any')
    expect(client.getQueryState(keys.message(10500, '1.0'))?.isInvalidated).toBe(true)
    expect(client.getQueryState(keys.message(10502, '1.0'))?.isInvalidated).toBe(false)
  })

  it('leaves every message alone when no document is named', async () => {
    const client = new QueryClient()
    const message = messageView()
    client.setQueryData(keys.message(10500, '1.0'), { ...message, attachments: [{ ...message.attachments[0]!, docNumber: 10432 }] })

    await invalidateDocumentLists(client)
    expect(client.getQueryState(keys.message(10500, '1.0'))?.isInvalidated).toBe(false)
  })
})

describe('markDocumentListsStale', () => {
  // A tree with many folders open would ask for each on the return after Open in App
  it("marks what shows a document's state stale, but not My Matters' folders", () => {
    const client = new QueryClient()
    const marked = [keys.document(10431), keys.versions(10431), keys.children(7, {}), keys.recentDocuments, keys.recentMatters, keys.search({ q: 'charter' }), keys.trash('mine')]
    for (const key of [...marked, keys.subfolders(7)]) client.setQueryData(key, {})

    markDocumentListsStale(client)
    expect(marked.map((key) => client.getQueryState(key)?.isInvalidated)).toEqual(marked.map(() => true))
    expect(client.getQueryState(keys.subfolders(7))?.isInvalidated).toBe(false)
  })
})

describe('showDocument', () => {
  it("shows a change's answer, with the custom properties the page had when it has none", () => {
    const client = new QueryClient()
    const shown = () => client.getQueryData(keys.document(10388))
    const renamed = document({ name: 'Renamed.pdf' })
    // Nothing to keep
    showDocument(client, renamed)
    expect(shown()).toEqual(renamed)
    client.setQueryData(keys.document(10388), document({ properties: { region: 'North' } }))
    showDocument(client, renamed)
    expect(shown()).toEqual({ ...renamed, properties: { region: 'North' } })
    // An answer that has them, even none, is the newer
    showDocument(client, document({ properties: {} }))
    expect(shown()).toEqual(document({ properties: {} }))
  })
})
