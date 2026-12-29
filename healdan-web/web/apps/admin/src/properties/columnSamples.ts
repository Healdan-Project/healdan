// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { formatDay, formatSize, formatVersion } from '@healdan/ui'
import { t } from '../strings'

type A = adminComponents['schemas']

// Days, not times, so the row doesn't change with the hour or the reader's time zone
const FILED = '2026-03-02'
const EDITED = '2026-03-16'

/** The columns only an email has a value in */
const EMAIL: readonly string[] = ['from', 'to', 'sent']

/** The columns whose headings and values stand at their cell's end, as the User app's lists draw them */
export function atEnd(id: string, properties: readonly A['PropertyColumn'][]): boolean {
  const type = properties.find((property) => property.id === id)?.type
  return id === 'docNumber' || id === 'version' || id === 'size' || type === 'integer' || type === 'decimal'
}

/**
 * What List Columns' preview holds in each column, by its id: one made-up document of the Class, each value written as the
 * User app's lists write it. It's an email while a column only emails fill is shown, and a Word document otherwise. A List
 * property holds its first choice.
 */
export function sampleOf(one: A['PropertyClass'], shown: readonly string[], custom: readonly A['CustomProperty'][]): Record<string, string> {
  const email = shown.some((id) => EMAIL.includes(id))
  const person = t('admin.settings.properties.columns.sample.person')
  const sample: Record<string, string> = {
    title: t(email ? 'admin.settings.properties.columns.sample.emailTitle' : 'admin.settings.properties.columns.sample.title'),
    docNumber: '10412',
    version: formatVersion(email ? '1.0' : '3.0'),
    author: person,
    edited: formatDay(EDITED),
    matter: t('admin.settings.properties.columns.sample.matter'),
    client: t('admin.settings.properties.columns.sample.client'),
    location: t('admin.settings.properties.columns.sample.location'),
    filed: formatDay(FILED),
    size: formatSize(email ? 48_200 : 214_000),
    type: t(email ? 'filters.type.email' : 'filters.type.word'),
    class: one.name,
    subclass: one.subclasses[0]?.name ?? '',
    typist: t('admin.settings.properties.columns.sample.typist'),
    from: t('admin.settings.properties.columns.sample.from'),
    to: t('admin.settings.properties.columns.sample.to'),
    sent: formatDay(FILED),
  }
  for (const { id, type } of one.propertyColumns) sample[id] = propertySample(type, custom.find((property) => `p.${property.name}` === id), person)
  return sample
}

function propertySample(type: A['PropertyColumn']['type'], property: A['CustomProperty'] | undefined, person: string): string {
  switch (type) {
    case 'date':
      return formatDay(EDITED)
    case 'integer':
      return '12'
    case 'decimal':
      return '1250.5'
    case 'boolean':
      return t('details.yes')
    case 'user':
      return person
    default:
      return property?.choices[0]?.name ?? t('admin.settings.properties.columns.sample.text')
  }
}
