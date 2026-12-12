// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState, type ReactNode } from 'react'
import { ApiError } from '@healdan/api'
import { Menu, MenuItem, clearToasts, initials, t, toast } from '@healdan/ui'
import { useMe } from '../queries'
import { useApi } from '../services'
import { ChangePassword } from './ChangePassword'
import { useMessageFor } from './messages'
import { goTo } from './navigate'
import styles from './PersonMenu.module.css'

export interface PersonMenuProps {
  /** The app's own items, after the person's name */
  children?: ReactNode
  /** The link to the other app (the User app's Admin, the Admin app's Open Healdan), just before Classic Interface */
  otherApp?: ReactNode
  /**
   * Whether the person is an administrator, who alone has Classic Interface: the server sends anyone else who opens it to
   * the User app (user app gaps spec 10.5). The Admin app, which only administrators see, passes `true`; the User app
   * passes `me.admin`.
   */
  admin?: boolean
  /** After the person changes their password, for what the app shows of their devices, which the change signed out */
  onPasswordChanged?: () => void
}

/**
 * The person's menu: their name, the app's own items (`children`), Change Password… for an account whose password is
 * Healdan's own (`hasPassword`; not one a sign-in provider holds), the link to the other app, Classic Interface for an
 * administrator (`admin`) and Sign Out. Change Password… opens its dialog beside the menu (ChangePassword).
 */
export function PersonMenu({ children, otherApp, admin = false, onPasswordChanged }: PersonMenuProps) {
  const api = useApi()
  const messageFor = useMessageFor()
  const me = useMe().data
  const name = me?.name ?? ''
  const [changing, setChanging] = useState(false)

  async function signOut() {
    try {
      await api.send('DELETE', '/v1/session')
    } catch (error) {
      // Already signed out (401: no session) is the goal reached. Anything else leaves the person signed in, so say so:
      // the route refusing the request is 403 web-session-refused, not a 401, for this reason.
      if (!(error instanceof ApiError && error.status === 401)) {
        toast(messageFor(error))
        return
      }
    }
    clearToasts()
    goTo('/signin/?signed-out')
  }

  return (
    <>
      <Menu
        variant="quiet"
        tooltip={name || t('person.menu')}
        label={
          <>
            <span className={styles.avatar} aria-hidden="true">
              {initials(name)}
            </span>
            {/* The button's name is its content, so it can't differ from what shows (an aria-label that does fails WCAG 2.5.3). */}
            <span className={styles.visuallyHidden}>{name || t('person.menu')}</span>
          </>
        }
      >
        {name && (
          <MenuItem id="name" isDisabled>
            {name}
          </MenuItem>
        )}
        {children}
        {me?.hasPassword === true && (
          <MenuItem id="changePassword" icon="key" onAction={() => setChanging(true)}>
            {t('person.changePassword')}
          </MenuItem>
        )}
        {otherApp}
        {admin && (
          <MenuItem id="classic" icon="dashboard" href="/frontend.jsp">
            {t('person.classic')}
          </MenuItem>
        )}
        <MenuItem id="signOut" icon="logout" onAction={() => void signOut()}>
          {t('person.signOut')}
        </MenuItem>
      </Menu>
      {changing && <ChangePassword onClose={() => setChanging(false)} onChanged={onPasswordChanged} />}
    </>
  )
}
