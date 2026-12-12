// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { HelpMenu, PersonMenu, TopBar as SharedTopBar, useMe, type NavigationButton } from '@healdan/shell'
import { MenuItem } from '@healdan/ui'
import { personChanged } from '../people/queries'
import { t } from '../strings'
import { FindBox } from './FindBox'

/** The Admin Guide, which Help opens */
export const ADMIN_GUIDE = 'https://docs.healdan.com/admin/the-admin-app/'

/**
 * The top bar (spec 7.1): Healdan's mark, Healdan and an Admin tag, which go to the Dashboard; the find; Help and the
 * person's menu, which has Open Healdan, the way back to the User app, just before Sign Out, as the User app's has Admin
 * there (changed after the first version: #342), and the shell's Change Password…, after which the person's own page and
 * its devices are asked for again, as the change signed those out. In a narrow window it starts with the button
 * behind which the left pane folds away. The bar itself is @healdan/shell's.
 */
export function TopBar({ navigation }: { navigation?: NavigationButton }) {
  const queryClient = useQueryClient()
  const meId = useMe().data?.id
  return (
    <SharedTopBar
      navigation={navigation}
      brand={(props) => <Link to="/" {...props} />}
      tag={t('admin.app.tag')}
      search={<FindBox />}
      controls={
        <>
          <HelpMenu guide={ADMIN_GUIDE} label={t('admin.help.guide')} />
          <PersonMenu
            otherApp={
              <MenuItem id="openHealdan" icon="arrowUpRight" href="/app/">
                {t('admin.frame.openHealdan')}
              </MenuItem>
            }
            onPasswordChanged={() => meId !== undefined && personChanged(queryClient, meId, { devices: true })}
          />
        </>
      }
    />
  )
}
