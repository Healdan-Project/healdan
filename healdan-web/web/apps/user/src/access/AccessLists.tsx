// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId } from 'react'
import type { components } from '@healdan/api'
import { AccessRows, grantOf, sortGrants, type Grant, type NamedLevel } from '@healdan/shell'
import { t } from '@healdan/ui'
import styles from './access.module.css'

type S = components['schemas']

export interface AccessListsProps {
  access: S['DocumentAccessView']
  /** The document's exceptions as they are shown: the server's, or the dialog's while they're changed */
  exceptions: readonly Grant[]
  /** The exceptions' levels as menus, each with Remove */
  editable?: boolean
  onLevel?: (row: Grant, level: NamedLevel) => void
  onRemove?: (row: Grant) => void
  afterLastRemoved?: () => void
  disabled?: boolean
}

/**
 * Who can use a document (spec 9.1, 9.6): **From the Folder {name}**, what its folder grants, which only the folder's own
 * Permissions… changes, at a folder's levels; then **Exceptions for This Document**, its own rows, at a document's
 * levels, or "None". Each table is named by its heading, so the two aren't one name twice to a screen reader. The
 * Access tab shows them, and the dialog with the exceptions editable.
 */
export function AccessLists({ access, exceptions, editable = false, onLevel = () => {}, onRemove = () => {}, afterLastRemoved, disabled }: AccessListsProps) {
  const folderHeading = useId()
  const exceptionsHeading = useId()
  return (
    <>
      <h3 id={folderHeading} className={styles.heading}>
        {t('access.fromFolder', { name: access.folder.name })}
      </h3>
      {access.rows.length > 0 ? (
        <AccessRows name={access.folder.name} labelledBy={folderHeading} kind="folder" rows={sortGrants(access.rows.map(grantOf))} editable={false} countCustom onLevel={() => {}} onRemove={() => {}} />
      ) : (
        <p className={styles.none}>{t('access.none')}</p>
      )}
      <h3 id={exceptionsHeading} className={styles.heading}>
        {t('access.exceptions')}
      </h3>
      {exceptions.length > 0 ? (
        <AccessRows
          name={access.folder.name}
          labelledBy={exceptionsHeading}
          kind="document"
          rows={exceptions}
          editable={editable}
          countCustom
          onLevel={onLevel}
          onRemove={onRemove}
          afterLastRemoved={afterLastRemoved}
          disabled={disabled}
        />
      ) : (
        <p className={styles.none}>{t('access.none')}</p>
      )}
    </>
  )
}
