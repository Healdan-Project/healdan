// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ReactElement, ReactNode } from 'react'
import { Icon, type IconName } from '../icons'
import buttonStyles from './Button.module.css'
import styles from './IconButton.module.css'
import { useTooltip } from './Tooltip'

/** What an icon link gives the app's link: spread them onto it, with the link's own place */
export interface IconLinkProps {
  className: string
  'aria-label': string
  children: ReactNode
}

export interface IconLinkOptions {
  icon: IconName
  /** The tooltip, and the link's accessible name */
  label: string
  /** Draws the link, an `<a>` or the app's router's, from the props given, so this package needs no router */
  link: (props: IconLinkProps) => ReactElement
}

/**
 * A link that looks like an IconButton, for what goes somewhere rather than does something, as a matter's Open in Healdan:
 * a new tab, a copied address and the browser's own menu work on it. It joins a ButtonGroup as an IconButton does.
 */
export function IconLink({ icon, label, link }: IconLinkOptions) {
  const { targetProps, targetRef, tooltip } = useTooltip({ label })
  return (
    <span {...targetProps} ref={targetRef} className={`${targetProps.className} ${styles.regular}`}>
      {link({ className: `${buttonStyles.button} ${buttonStyles.secondary} ${styles.link}`, 'aria-label': label, children: <Icon name={icon} size={16} /> })}
      {tooltip}
    </span>
  )
}
