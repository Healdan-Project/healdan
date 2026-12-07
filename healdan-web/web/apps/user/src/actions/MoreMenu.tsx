// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Menu, MenuSeparator, t } from '@healdan/ui'
import { ActionItem } from './ActionControls'
import type { DocumentActions } from './useDocumentActions'

/**
 * The toolbar's More (spec 6.1): Rename, Permissions… and Copy Link for one document, Move To…, Copy To… and Delete for any number of
 * them. Rename edits the title in place; Move To…, Copy To… and Delete ask first. Unlock comes first when everything selected is a lock
 * the person may take off, as the toolbar's own Check Out stays where it is. Disabled with nothing selected.
 */
export function MoreMenu({ actions, isDisabled }: { actions: DocumentActions; isDisabled: boolean }) {
  return (
    <Menu icon="dots" aria-label={t('organising.more')} tooltip={t('organising.more')} isDisabled={isDisabled}>
      {actions.unlock && (
        <>
          <ActionItem action={actions.unlock} />
          <MenuSeparator />
        </>
      )}
      <ActionItem action={actions.rename} />
      <ActionItem action={actions.move} />
      <ActionItem action={actions.copy} />
      <ActionItem action={actions.delete} />
      <MenuSeparator />
      <ActionItem action={actions.permissions} />
      <ActionItem action={actions.copyLink} />
    </Menu>
  )
}
