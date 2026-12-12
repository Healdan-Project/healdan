// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef } from 'react'
import { Icon, IconButton, PlainTable, t, VisuallyHidden } from '@healdan/ui'
import type { Grant } from './grants'
import { LevelPicker, levelLabel } from './LevelPicker'
import { levelOf, type AccessKind, type NamedLevel } from './levels'
import styles from './Access.module.css'

/** The levels each row may be set to, and the folder whose list they follow, by name, which says why the rest are greyed out */
export interface AccessLimit {
  /** The levels the row may be set to; the menu greys out the rest, "More than {parent} allows" */
  allowed: (row: Grant) => readonly NamedLevel[]
  parent: string
}

export interface AccessRowsProps {
  /** The folder's or document's name: the table is "Who Can Use {name}", unless `labelledBy` names it */
  name: string
  /** The id of the heading that names the table instead, where one dialog holds two tables of the same item */
  labelledBy?: string
  /** Whose levels the rows are at: a document's are its own 21 permissions' (spec 9.2) */
  kind: AccessKind
  rows: readonly Grant[]
  /** Each row's level a menu and a Remove, or only listed */
  editable: boolean
  /** A row drawn as text, with no Remove, while the rest can be changed, as a matter's owner's on its own folder */
  locked?: (row: Grant) => boolean
  /** What a folder inside a matter may grant each row: no more than its parent (spec 9.6) */
  limit?: AccessLimit
  /** Custom says how many permissions the row holds, where there's no 25-permission view to see them in */
  countCustom?: boolean
  /** A row set to a named level: the permissions it means are the caller's to give it (`permissionsOf(level, kind)`) */
  onLevel: (row: Grant, level: NamedLevel) => void
  onRemove: (row: Grant) => void
  /** Where the focus goes once the last row that can be removed has been, as Add Person or Group */
  afterLastRemoved?: () => void
  /** Remove greyed out, as while a save is on its way */
  disabled?: boolean
}

/**
 * Who can use a folder or a document (Admin app spec 8.4, User app gaps spec 9.6): each group's and person's level,
 * a menu of the three for each row while it can be changed (`LevelPicker`), and a Remove. Once a row is removed the
 * focus goes to the next row's Remove, or `afterLastRemoved` when none follows, so it isn't lost with the button.
 */
export function AccessRows({ name, labelledBy, kind, rows, editable, locked, limit, countCustom = false, onLevel, onRemove, afterLastRemoved, disabled = false }: AccessRowsProps) {
  const removeButtons = useRef(new Map<string, HTMLButtonElement>())
  // The row whose Remove takes the focus once the rows are drawn without the one removed; null for afterLastRemoved
  const refocus = useRef<string | null | undefined>(undefined)

  useEffect(() => {
    const key = refocus.current
    if (key === undefined) return
    refocus.current = undefined
    if (key === null) afterLastRemoved?.()
    else removeButtons.current.get(key)?.focus()
  })

  function remove(row: Grant) {
    const index = rows.findIndex((one) => one.key === row.key)
    refocus.current =
      rows
        .slice(index + 1)
        .find((one) => !locked?.(one))?.key ?? null
    onRemove(row)
  }

  return (
    <PlainTable className={styles.table} aria-label={labelledBy === undefined ? t('access.title', { name }) : undefined} aria-labelledby={labelledBy} inset headings="medium">
      <thead>
        <tr>
          <th scope="col">{t('access.who')}</th>
          <th scope="col">{t('access.access')}</th>
          {editable && (
            <th scope="col" className={styles.removeCell}>
              <VisuallyHidden>{t('access.removeColumn')}</VisuallyHidden>
            </th>
          )}
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => {
          const level = levelOf(row.permissions, kind)
          const count = countCustom ? row.permissions.length : undefined
          return (
            <tr key={row.key}>
              <th scope="row">
                <span className={styles.who}>
                  <Icon name={row.person ? 'user' : 'usersGroup'} size={14} />
                  {row.name}
                  {row.owner && (
                    <>
                      {' '}
                      <span className={styles.chip}>{t('access.owner')}</span>
                    </>
                  )}
                </span>
              </th>
              {editable && !locked?.(row) ? (
                <>
                  <td>
                    <LevelPicker
                      name={row.name}
                      level={level}
                      count={count}
                      limit={limit && { allowed: limit.allowed(row), parent: limit.parent }}
                      onChange={(next) => onLevel(row, next)}
                    />
                  </td>
                  <td className={styles.removeCell}>
                    <IconButton
                      variant="quiet"
                      isDisabled={disabled}
                      size="small"
                      icon="close"
                      label={t('access.remove', { name: row.name })}
                      ref={(button) => {
                        if (button) removeButtons.current.set(row.key, button)
                        else removeButtons.current.delete(row.key)
                      }}
                      onPress={() => remove(row)}
                    />
                  </td>
                </>
              ) : (
                <>
                  <td>{levelLabel(level, count)}</td>
                  {/* A locked row among rows that can be changed: kept, at the level it's at */}
                  {editable && <td className={styles.removeCell} />}
                </>
              )}
            </tr>
          )
        })}
      </tbody>
    </PlainTable>
  )
}
