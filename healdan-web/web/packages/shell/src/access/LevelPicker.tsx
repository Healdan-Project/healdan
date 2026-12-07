// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { plural, SelectField, t } from '@healdan/ui'
import { NAMED_LEVELS, type Level, type NamedLevel } from './levels'

/** A level's name; Custom with how many permissions the row holds when `count` is given */
export function levelLabel(level: Level, count?: number): string {
  return level === 'custom' && count !== undefined ? plural('access.custom', count) : t(`access.level.${level}`)
}

export interface LevelPickerProps {
  /** The group's or person's name, which names the menu for a screen reader */
  name: string
  level: Level
  /** How many permissions a Custom row holds, said beside Custom; left out, Custom is said alone */
  count?: number
  /** The named levels the row may be set to; the others are greyed out, saying why (`parent`). All three when left out */
  allowed?: readonly NamedLevel[]
  /** What the row may not go beyond: the parent folder, by name */
  parent?: string
  onChange: (level: NamedLevel) => void
}

/**
 * A row's Access menu: the three levels, and the row's own permissions while it's Custom, which choosing it again keeps
 * as they are. A level the parent doesn't grant is in the menu greyed out, "More than {parent} allows", so the menu
 * says why it isn't offered (User app gaps spec 9.6).
 */
export function LevelPicker({ name, level, count, allowed, parent, onChange }: LevelPickerProps) {
  const options = NAMED_LEVELS.map((one) => {
    const greyed = allowed !== undefined && !allowed.includes(one)
    const label = levelLabel(one)
    return { value: one, label: greyed ? t('access.greyed', { level: label, why: t('access.moreThan', { parent: parent ?? '' }) }) : label, disabled: greyed }
  })
  return (
    <SelectField
      label={t('access.levelFor', { name })}
      labelHidden
      value={level}
      options={[...options, ...(level === 'custom' ? [{ value: 'custom', label: levelLabel('custom', count) }] : [])]}
      onChange={(value) => {
        const named = NAMED_LEVELS.find((one) => one === value)
        if (named !== undefined && (allowed === undefined || allowed.includes(named))) onChange(named)
      }}
    />
  )
}
