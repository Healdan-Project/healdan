// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen, within } from '@testing-library/react'
import type { components } from '@healdan/api'
import { formatDay } from '@healdan/ui'
import { describe, expect, it } from 'vitest'
import { document, field, letter, propertiesOf } from '../test/details'
import css from '../properties/properties.module.css?raw'
import { DocumentProperties } from './DocumentProperties'

type S = components['schemas']

// The Properties tab names the list (DetailsPanel), so it's found by its first label
const listed = async () => (await screen.findAllByRole('term'))[0]!.closest('dl') as HTMLElement
const folderLink = (folder: { id: number; name: string }) => <a href={`/app/folders/${folder.id}`}>{folder.name}</a>

describe('DocumentProperties', () => {
  it('starts with Location in search results, drawn as the app draws its link to the folder', async () => {
    render(<DocumentProperties document={letter} classWhenBlank="Letters" fields={propertiesOf()} context="search" locationLink={folderLink} />)

    const list = await listed()
    expect(within(list).getAllByRole('term')[0]!.textContent).toBe('Location')
    const link = within(list).getByRole('link', { name: 'Correspondence' })
    expect(link.getAttribute('href')).toBe('/app/folders/111')
  })

  it('says Location in words when the app gives no link, as the shell has no router', async () => {
    render(<DocumentProperties document={letter} classWhenBlank="Letters" fields={propertiesOf()} context="search" />)

    const list = await listed()
    expect(within(list).getAllByRole('term')[0]!.textContent).toBe('Location')
    expect(within(list).getByText('Correspondence')).toBeTruthy()
    expect(within(list).queryByRole('link')).toBeNull()
  })

  it('has no Location in a folder, where the folder is the view', async () => {
    render(<DocumentProperties document={letter} classWhenBlank="Letters" fields={propertiesOf()} context="folder" />)

    const list = await listed()
    expect(within(list).queryByText('Location')).toBeNull()
    expect(within(list).queryByRole('link')).toBeNull()
  })

  it("shows what a property has not got as None, and leaves out what isn't in the list", async () => {
    const bare = document({ docNumber: 1, matter: null, author: null })
    render(
      <DocumentProperties document={bare} classWhenBlank="Letters" fields={propertiesOf({ docsubclass: null, author: null }).filter((f) => f.name !== 'typist')} context="folder" />,
    )

    const list = await listed()
    const value = (label: string) => within(list).getByText(label).nextElementSibling?.textContent
    expect(value('Subclass')).toBe('None')
    expect(value('Author')).toBe('None')
    expect(within(list).queryByText('Typist')).toBeNull()
  })

  it('shows who a user property is when it has no name, and None only when there is no user', async () => {
    const bare = document({ docNumber: 1, author: { username: 'jclarke', displayName: 'jclarke' } })
    render(<DocumentProperties document={bare} classWhenBlank="Letters" fields={propertiesOf({ author: { id: 3, name: null }, typist: { id: 5, name: null } })} context="folder" />)

    const list = await listed()
    const value = (label: string) => within(list).getByText(label).nextElementSibling?.textContent
    // The Author is the document's, which the server names by its username when it has no name
    expect(value('Author')).toBe('jclarke')
    expect(value('Typist')).toBe('Unnamed User')
  })

  it('styles the Location link as a link with the shared focus outline', () => {
    expect(css).toMatch(/\.property a\s*{[^}]*color: var\(--hd-accent-text\)/)
    expect(css).toMatch(/\.property a:focus-visible\s*{[^}]*outline: var\(--hd-focus-outline\)/)
  })

  it('shows each property the firm added that has a value, after the built-in ones, in the order listed', async () => {
    const custom = (name: string, label: string, type: S['ProfileField']['type'], value: S['ProfileField']['value']) =>
      field({ name, label, type, value, source: value === null ? null : 'local' })
    const fields = [
      ...propertiesOf(),
      custom('reviewdate', 'Review Date', 'date', '2026-12-09T00:00:00Z'),
      custom('fee', 'Fee', 'decimal', 1250.5),
      custom('memo', 'Memo', 'string', null),
      custom('privileged', 'Privileged', 'boolean', false),
      custom('reviewer', 'Reviewer', 'user', { id: 7, name: 'Sam Okafor' }),
    ]
    render(<DocumentProperties document={letter} classWhenBlank="Letters" fields={fields} context="folder" />)

    const list = await listed()
    const terms = within(list).getAllByRole('term').map((term) => term.textContent)
    expect(terms.slice(-4)).toEqual(['Review Date', 'Fee', 'Privileged', 'Reviewer'])
    expect(terms.indexOf('Review Date')).toBeGreaterThan(terms.indexOf('Date Filed'))
    const value = (label: string) => within(list).getByText(label).nextElementSibling?.textContent
    expect(value('Review Date')).toBe(formatDay('2026-12-09'))
    expect(value('Fee')).toBe('1250.5')
    expect(value('Privileged')).toBe('No')
    expect(value('Reviewer')).toBe('Sam Okafor')
    // One with no value isn't listed, nor a built-in one the list leaves out
    expect(within(list).queryByText('Memo')).toBeNull()
    expect(within(list).queryByText('Comments')).toBeNull()
    expect(within(list).queryByText('Legacy Doc #')).toBeNull()
  })

  it("draws a firm-added property only for the document's Class", async () => {
    const invoiceNo = field({ name: 'invoiceno', label: 'Invoice No', value: 'INV-7', source: 'local', classes: ['Invoice'] })
    const { rerender } = render(<DocumentProperties document={letter} classWhenBlank="Invoice" fields={[...propertiesOf(), invoiceNo]} />)
    let list = await listed()
    expect(within(list).queryByText('Invoice No')).toBeNull()

    // A document with no Class of its own counts as classWhenBlank
    rerender(<DocumentProperties document={letter} classWhenBlank="Invoice" fields={[...propertiesOf({ docclass: null }), invoiceNo]} />)
    list = await listed()
    expect(within(list).getByText('Invoice No')).toBeTruthy()
  })

  it('shows no email field for a document that has none of them', async () => {
    render(<DocumentProperties document={letter} classWhenBlank="Letters" fields={propertiesOf()} context="folder" />)

    const list = await listed()
    for (const label of ['From', 'To', 'Sent', 'Received']) expect(within(list).queryByText(label)).toBeNull()
  })
})
