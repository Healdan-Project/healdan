// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { appliesTo } from '@healdan/shell'
import { t } from '../strings'

type A = adminComponents['schemas']

/** The Classes a property applies to as words, in the Classes' own order: Every Class, their names, or No Class */
export function appliesToText(property: A['CustomProperty'], classes: A['PropertyClass'][]): string {
  if (property.classes === null) return t('admin.settings.properties.property.everyClass')
  const names = classes.map((one) => one.name).filter((name) => appliesTo(property, name))
  return names.length === 0 ? t('admin.settings.properties.property.noClass') : names.join(', ')
}

/** How many documents and folders of these Classes hold a value of the property */
export const heldIn = (property: A['CustomProperty'], classes: string[]): number => classes.reduce((sum, name) => sum + (property.heldByClass[name] ?? 0), 0)

/** How many hold a value hidden from them, their Class being one the property doesn't apply to */
export const hiddenCount = (property: A['CustomProperty']): number =>
  heldIn(
    property,
    Object.keys(property.heldByClass).filter((name) => !appliesTo(property, name)),
  )
