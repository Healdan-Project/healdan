// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode } from 'react'
import { Icon, type IconName } from '../icons'
import { Button, type ButtonProps } from './Button'
import styles from './IconButton.module.css'
import { describedByWith, useTooltip } from './Tooltip'

export interface IconButtonProps extends Omit<ButtonProps, 'children' | 'aria-label'> {
  icon: IconName
  /** The tooltip, and the button's accessible name unless `name` is given */
  label: string
  /** An accessible name that differs from the tooltip, as Filters' "Filters 2 in Use" */
  name?: string
  /** The key that does the same, shown in the tooltip: "Enter", "Space" */
  keys?: string
  /** Drawn after the icon, as Filters' count */
  badge?: ReactNode
  /** Small is a row's: 26 by 24, with a 15-pixel icon */
  size?: 'regular' | 'small'
}

/**
 * A button that is only an icon, named by a tooltip (web polish spec §5.3): 30 by 28 with a 16-pixel icon. Its label is its
 * accessible name too, so tests and screen readers find it as before.
 */
export function IconButton({ icon, label, name, keys, badge, size = 'regular', 'aria-describedby': own, ...props }: IconButtonProps) {
  const { targetProps, targetRef, tooltip, describedBy } = useTooltip({ label, keys })
  return (
    <span {...targetProps} ref={targetRef} className={`${targetProps.className} ${size === 'small' ? styles.small : styles.regular}`}>
      <Button {...props} aria-label={name ?? label} aria-describedby={describedByWith(own, describedBy)}>
        <Icon name={icon} size={size === 'small' ? 15 : 16} />
        {badge}
      </Button>
      {tooltip}
    </span>
  )
}
