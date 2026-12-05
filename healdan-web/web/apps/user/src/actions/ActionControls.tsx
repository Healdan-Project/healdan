// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { IconButton, MenuItem } from '@healdan/ui'
import type { DocumentAction, LinkAction } from './useDocumentActions'

/**
 * A toolbar's or the details' icon button for an action (web polish spec 5.2): its icon, named by its label in a tooltip,
 * with the key that does the same, disabled by the action's own rule, and pending while it runs, so the focus stays on it
 * (a disabled button loses the focus in Chromium)
 */
export function ActionIconButton({ action, keys }: { action: DocumentAction; keys?: string }) {
  return <IconButton icon={action.icon ?? 'document'} label={action.label} keys={keys} isDisabled={action.isDisabled} isPending={action.isPending} onPress={action.perform} />
}

/**
 * A menu's item for an action, More's and a right-click menu's alike, disabled while the action runs; a link opens in a
 * new tab. Nothing for none.
 */
export function ActionItem({ action }: { action: DocumentAction | LinkAction | undefined }) {
  if (!action) return null
  if ('href' in action) {
    return (
      <MenuItem id={action.id} icon={action.icon} href={action.href} target="_blank" rel="noopener" isDisabled={action.isDisabled}>
        {action.label}
      </MenuItem>
    )
  }
  return (
    <MenuItem id={action.id} icon={action.icon} isDisabled={action.isDisabled || action.isPending === true} onAction={action.perform}>
      {action.label}
    </MenuItem>
  )
}
