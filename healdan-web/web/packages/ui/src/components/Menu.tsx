// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactNode, Ref } from 'react'
import {
  Menu as AriaMenu,
  MenuItem as AriaMenuItem,
  MenuTrigger,
  Popover,
  Separator,
  type MenuItemProps as AriaMenuItemProps,
} from 'react-aria-components'
import { Icon, type IconName } from '../icons'
import { Button, type ButtonProps } from './Button'
import { IconButton } from './IconButton'
import styles from './Menu.module.css'
import { Tooltip } from './Tooltip'

export interface MenuProps {
  /** What the button that opens the menu shows, unless it is an icon button (`icon`) */
  label?: ReactNode
  /** The button is an icon button with this icon, named by `tooltip` (or `aria-label`), as a toolbar's More */
  icon?: IconName
  /** An icon button's size: small is a row's, as a tree row's ⋯ */
  size?: 'regular' | 'small'
  /** The button's accessible name, when its label is only an icon. */
  'aria-label'?: string
  /** The button's face (Button's variants) */
  variant?: ButtonProps['variant']
  /** The button doesn't open the menu */
  isDisabled?: boolean
  /** Drawn after an icon button's icon, as the small chevron of one that says it opens a menu */
  badge?: ReactNode
  /** What describes an icon button, as the sentences saying why some of its items are greyed out */
  'aria-describedby'?: string
  /** The icon button itself, for a page that gives it the focus back */
  buttonRef?: Ref<HTMLButtonElement>
  /** A tooltip on the button, for one that is only an icon: its words are the button's name, as a rule */
  tooltip?: string
  /** The key that does the same, shown in the tooltip */
  keys?: string
  children: ReactNode
}

export function Menu({ label, icon, size, children, tooltip, keys, badge, buttonRef, 'aria-describedby': describedBy, ...rest }: MenuProps) {
  const name = rest['aria-label']
  const trigger = icon ? (
    <IconButton ref={buttonRef} icon={icon} size={size} label={tooltip ?? name ?? ''} name={name} keys={keys} badge={badge} aria-describedby={describedBy} variant={rest.variant} isDisabled={rest.isDisabled} />
  ) : tooltip ? (
    <Tooltip label={tooltip} keys={keys}>
      <Button {...rest}>{label}</Button>
    </Tooltip>
  ) : (
    <Button {...rest}>{label}</Button>
  )
  return (
    <MenuTrigger>
      {trigger}
      <Popover className={styles.popover}>
        <AriaMenu className={styles.menu}>{children}</AriaMenu>
      </Popover>
    </MenuTrigger>
  )
}

export function MenuItem({ icon, children, textValue, ...props }: Omit<AriaMenuItemProps, 'className' | 'style'> & { icon?: IconName }) {
  if (!icon) return <AriaMenuItem {...props} className={styles.item} textValue={textValue}>{children}</AriaMenuItem>

  const withIcon = (label: ReactNode) => <><Icon name={icon} className={styles.itemIcon} />{label}</>
  return (
    <AriaMenuItem {...props} className={styles.item} textValue={textValue ?? (typeof children === 'string' ? children : undefined)}>
      {typeof children === 'function' ? (values) => withIcon(children(values)) : withIcon(children)}
    </AriaMenuItem>
  )
}

/** A line between a menu's groups of items */
export function MenuSeparator() {
  return <Separator className={styles.separator} />
}
