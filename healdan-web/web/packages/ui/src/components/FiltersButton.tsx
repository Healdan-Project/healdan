// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { Ref } from 'react'
import { t } from '../strings'
import { IconButton } from './IconButton'
import styles from './Filters.module.css'

export interface FiltersButtonProps {
  /** Filters are showing in the right region */
  open: boolean
  /** How many filters are in use */
  active: number
  onPress: () => void
  ref?: Ref<HTMLButtonElement>
}

/**
 * The funnel at the toolbar's right end, named Filters in its tooltip (web polish spec 5.2). Its badge counts the filters
 * in use, so they show even with the panel closed; its name then reads "Filters 2 in Use", which holds the number the eye
 * sees (WCAG 2.5.3).
 */
export function FiltersButton({ open, active, onPress, ref }: FiltersButtonProps) {
  return (
    <IconButton
      ref={ref}
      icon="filter"
      label={t('filters.button')}
      name={active > 0 ? t('filters.buttonInUse', { n: active }) : undefined}
      aria-pressed={open}
      badge={active > 0 ? <span className={styles.filtersBadge}>{active}</span> : undefined}
      onPress={onPress}
    />
  )
}
