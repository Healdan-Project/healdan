// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { PluralForms } from '@healdan/ui'

// The helper's pages' own strings, over @healdan/ui's shared catalogue, so the other apps never download them. US
// English; labels in Title Case. Every key starts helper.
export const helperEnUS = {
  'helper.save.title': 'Save to Healdan',
} as const satisfies Record<`helper.${string}`, string>

export const helperPlurals = {} as const satisfies Record<`helper.${string}`, PluralForms>

export type HelperStringKey = keyof typeof helperEnUS
export type HelperPluralKey = keyof typeof helperPlurals
