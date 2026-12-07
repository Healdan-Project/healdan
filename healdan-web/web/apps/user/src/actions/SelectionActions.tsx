// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { ButtonGroup, t } from '@healdan/ui'
import type { MovingFolder } from './folders'
import { useSelection } from '../selection'
import { ActionIconButton } from './ActionControls'
import { MoreMenu } from './MoreMenu'
import { useDocumentActions } from './useDocumentActions'

/**
 * The toolbar's buttons for the selected document (spec 6.1), icons joined in one group (web polish spec 5.2): Open
 * (Enter), Preview (Space) and Check Out, all disabled with none or several selected; Download, which for several, or with
 * a folder, is Download as ZIP of all of them (user app gaps spec 8.4); then More (⋯), which acts on `selected` (the one
 * document by default) and the folders selected with them. Release… takes Check Out's place when everything selected is
 * the person's own check-out. A row's right-click menu offers the same actions, from the same rules (useDocumentActions).
 */
export function SelectionActions({
  document,
  selected = document ? [document] : [],
  folders = [],
}: {
  document: components['schemas']['DocumentView'] | undefined
  selected?: components['schemas']['DocumentView'][]
  folders?: readonly MovingFolder[]
}) {
  // Preview follows the address, as Space does: its document may not be among the rows drawn yet
  const { selected: inAddress } = useSelection()
  const actions = useDocumentActions({ document, documents: selected, folders, preview: inAddress })
  return (
    <ButtonGroup>
      <ActionIconButton action={actions.open} keys={t('keys.enter')} />
      <ActionIconButton action={actions.preview} keys={t('keys.space')} />
      <ActionIconButton action={actions.download} />
      <ActionIconButton action={actions.release ?? actions.checkOut} />
      <MoreMenu actions={actions} isDisabled={selected.length + folders.length === 0} />
    </ButtonGroup>
  )
}
