// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useRef } from 'react'
import { t } from '../strings'
import { Button } from './Button'
import { IconButton } from './IconButton'
import styles from './Filters.module.css'

/** A filter in use, as its chip says it: "Store: Archive" */
export interface FilterChip {
  /** What it's removed by; each chip's own */
  id: string
  /** The filter's name */
  name: string
  /** What it's set to; none for one that's only on or off, whose name says it all */
  text?: string
}

export interface FilterChipsProps {
  /** The filters in use, in the pane's order; nothing is drawn with none */
  chips: readonly FilterChip[]
  onRemove: (id: string) => void
  onClear: () => void
  /** Where the focus goes when no chip is left to take it: the funnel, which the chips are the filters of */
  onEmpty: () => void
}

/** A chip for each filter in use, above the list, so a filter that hides rows is never out of sight. */
export function FilterChips({ chips, onRemove, onClear, onEmpty }: FilterChipsProps) {
  const buttons = useRef(new Map<string, HTMLButtonElement>())
  if (chips.length === 0) return null

  // The chip dropped is gone from the page, taking focus with it: it goes to the next chip's ×, else the previous
  // one's, else (with none left) to the funnel (spec section 5).
  function drop(index: number) {
    const heir = chips[index + 1] ?? chips[index - 1]
    if (heir) buttons.current.get(heir.id)?.focus()
    else onEmpty()
    onRemove(chips[index]!.id)
  }

  return (
    <div role="group" aria-label={t('filters.inUse')} className={styles.filterChips}>
      {chips.map(({ id, name, text }, index) => (
        <span key={id} className={styles.filterChip}>
          <span>{text === undefined ? name : t('filters.chip', { name, text })}</span>
          <IconButton
            ref={(button) => {
              if (button) buttons.current.set(id, button)
              else buttons.current.delete(id)
            }}
            variant="quiet"
            size="small"
            icon="close"
            label={t('filters.remove', { name })}
            onPress={() => drop(index)}
          />
        </span>
      ))}
      <Button
        variant="quiet"
        onPress={() => {
          onEmpty()
          onClear()
        }}
      >
        <span className={styles.filterChipsClear}>{t('filters.clearAll')}</span>
      </Button>
    </div>
  )
}
