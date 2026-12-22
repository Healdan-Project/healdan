// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import type { components } from '@healdan/api'
import { formatDate, t } from '@healdan/ui'
import { PropertyList, type PropertyRow } from '../properties/PropertyList'
import { classDraftOf, shownFields, textOf } from '../properties/propertyValues'

type S = components['schemas']

/** Folder: the folder is the view. Search: the results come from many, so Location says where this one is. */
export type DetailsContext = 'folder' | 'search'

// The fields of an email, which the server fills from the message; a document that isn't one has them empty.
const emailFields = ['emailfrom', 'emailto', 'emailsent', 'emailreceived']

// The profile's own properties, the names of healdan-core's ProfileSchema.BUILT_IN (scripts/built-in-properties.test.mjs
// fails when the two differ); any other is one the firm added on Settings › Properties, which the list shows after them
const builtIn = new Set([
  'client',
  'matter',
  'author',
  'typist',
  'docclass',
  'docsubclass',
  'comments',
  'legacydocnum',
  'emailfrom',
  'emailto',
  'emailcc',
  'emailsubject',
  'emailsent',
  'emailreceived',
  'emailmessageid',
])

/**
 * A document's properties, read only (the form that edits them is `PropertiesForm`): Location in search results; Client, Matter,
 * Class, Subclass, Author, Typist and Date Filed; an email's From, To, Sent and Received; then each property the firm
 * added that applies to the document's Class and has a value, in the order the server lists them. Names and labels come from the properties the server
 * lists, so the firm's own words show.
 */
export function DocumentProperties({
  document,
  fields,
  classWhenBlank,
  context = 'folder',
  locationLink,
}: {
  document: S['DocumentView']
  fields: S['ProfileField'][]
  /** The Class the document has while its Class field is blank */
  classWhenBlank: string
  context?: DetailsContext
  /** Draws Location's folder as a link; the shell has no router, so each app passes its own. Without it Location is the folder's name. */
  locationLink?: (folder: S['DocumentView']['folder']) => ReactNode
}) {
  const byName = new Map(fields.map((field) => [field.name, field]))
  const entries: PropertyRow[] = []
  const labelOf = (name: string, fallback: string) => byName.get(name)?.label ?? fallback
  const add = (name: string) => {
    const field = byName.get(name)
    if (field) entries.push({ label: field.label, value: textOf(field) })
  }

  if (context === 'search') {
    entries.push({
      label: t('details.location'),
      value: locationLink ? locationLink(document.folder) : document.folder.name,
    })
  }
  // Client and Matter come from the document's matter, which names them; the properties hold only their numbers
  const matter = document.matter
  entries.push({ label: labelOf('client', t('details.client')), value: matter ? `${matter.client.number} – ${matter.client.name}` : textOf(byName.get('client')) })
  entries.push({ label: labelOf('matter', t('details.matter')), value: matter ? matter.display : textOf(byName.get('matter')) })
  for (const name of ['docclass', 'docsubclass']) add(name)
  entries.push({ label: labelOf('author', t('details.author')), value: document.author?.displayName ?? textOf(byName.get('author')) })
  add('typist')
  entries.push({ label: t('details.dateFiled'), value: formatDate(document.dateFiled) })
  if (emailFields.some((name) => textOf(byName.get(name)) !== '')) for (const name of emailFields) add(name)
  for (const field of shownFields(fields, classDraftOf(fields), classWhenBlank)) {
    if (builtIn.has(field.name)) continue
    const value = textOf(field)
    if (value !== '') entries.push({ label: field.label, value })
  }

  // The Properties tab names them (DetailsPanel)
  return <PropertyList rows={entries} />
}
