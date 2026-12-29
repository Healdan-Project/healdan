// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createColumnLayouts } from '@healdan/shell'
import { adminPreferences } from '../preferences'

// The Admin app's kinds of list and the columns each starts with. Their layouts are kept in this browser as
// `healdan.admin.columns.<kind>`, by the rules every app shares (@healdan/shell's createColumnLayouts).

/** The lists whose columns are chosen */
export type ChosenKind = 'matters' | 'users' | 'clients'
/**
 * Every list whose columns resize. A client's and a Store's matters, the audit trail wherever it's drawn, a group's members
 * and the stuck files wherever they're drawn are kinds of their own, and so are a sign-in provider's linked people,
 * Checked Out, Signed In and the templates in the Trash.
 */
export type ListKind =
  | ChosenKind
  | 'clientMatters'
  | 'storeMatters'
  | 'groups'
  | 'groupMembers'
  | 'stores'
  | 'backends'
  | 'templates'
  | 'errors'
  | 'audit'
  | 'stuckFiles'
  | 'linkedPeople'
  | 'checkouts'
  | 'sessions'
  | 'deletedTemplates'

const DEFAULT_SHOWN: Record<ChosenKind, string[]> = {
  matters: ['number', 'name', 'client', 'store', 'owner', 'template', 'documents', 'bytes', 'lastActivity'],
  users: ['name', 'username', 'groups', 'signsInWith', 'status', 'lastSignIn', 'devices'],
  clients: ['number', 'name', 'matters', 'documents', 'lastActivity'],
}

export const { useListWidths, useListColumns } = createColumnLayouts<ListKind, ChosenKind>({ preferences: adminPreferences, defaults: DEFAULT_SHOWN })
