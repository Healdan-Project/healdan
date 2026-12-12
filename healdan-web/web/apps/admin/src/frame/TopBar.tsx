// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { HelpMenu, Mark, PersonMenu, useMe } from '@healdan/shell'
import { IconButton, MenuItem } from '@healdan/ui'
import { personChanged } from '../people/queries'
import { t } from '../strings'
import { FindBox } from './FindBox'
import styles from './TopBar.module.css'

/** The Admin Guide, which Help opens */
export const ADMIN_GUIDE = 'https://docs.healdan.com/admin/the-admin-app/'

/** The pane's button: where the focus goes back to when Esc closes the pane */
export const NAVIGATION_BUTTON = 'data-navigation-button'

export interface NavigationButton {
  open: boolean
  onToggle: () => void
}

/**
 * The top bar (spec 7.1): Healdan's mark, Healdan and an Admin tag, which go to the Dashboard; the find; Help and the
 * person's menu, which has Open Healdan, the way back to the User app, just before Classic Interface, as the User app's
 * has Admin there (changed after the first version: #342), and the shell's Change Password…, after which the person's own
 * page and its devices are asked for again, as the change signed those out. In a narrow window it starts with the button
 * behind which the left pane folds away.
 */
export function TopBar({ navigation }: { navigation?: NavigationButton }) {
  const queryClient = useQueryClient()
  const meId = useMe().data?.id
  return (
    <header className={styles.bar}>
      {navigation && (
        <span className={styles.controls}>
          <IconButton variant="quiet" icon="menu" label={t('frame.navigation')} aria-expanded={navigation.open} onPress={navigation.onToggle} {...{ [NAVIGATION_BUTTON]: true }} />
        </span>
      )}
      <Link className={styles.brand} to="/">
        <span className={styles.markTile}>
          <Mark />
        </span>
        <span>{t('app.name')}</span> <span className={styles.adminTag}>{t('admin.app.tag')}</span>
      </Link>
      <FindBox />
      <div className={`${styles.right} ${styles.controls}`}>
        <HelpMenu guide={ADMIN_GUIDE} label={t('admin.help.guide')} />
        <PersonMenu
          admin
          otherApp={
            <MenuItem id="openHealdan" icon="arrowUpRight" href="/app/">
              {t('admin.frame.openHealdan')}
            </MenuItem>
          }
          onPasswordChanged={() => meId !== undefined && personChanged(queryClient, meId, { devices: true })}
        />
      </div>
    </header>
  )
}
