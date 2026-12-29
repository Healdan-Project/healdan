// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Outlet, useRouterState } from '@tanstack/react-router'
import { FiltersProvider, FrameLayout, NoAdminAccess, SignedOut, useSignedOut } from '@healdan/shell'
import { useRefused } from '../access'
import { adminPreferences } from '../preferences'
import { LeftPane } from './LeftPane'
import { TopBar } from './TopBar'
import styles from './Frame.module.css'

/**
 * The top bar, the left pane and the main area, which holds the route's view (spec 7.1). Once a call has said the person
 * is signed out (a 401), or no longer an administrator (`403 admins-only`, access.tsx), nothing else is worth showing:
 * the frame and every screen in it go, and with them their polls.
 */
export function Frame() {
  const signedOut = useSignedOut()
  const refused = useRefused()
  if (signedOut) return <SignedOut />
  if (refused) return <NoAdminAccess />
  return <Layout />
}

/** The left pane's width, as Frame.module.css has it, which a list's Filters pane leaves room for */
const LEFT_WIDTH = 232

// The shared layout, with a left pane of a fixed width (Frame.module.css): in a narrow window it folds away behind a button
// of the top bar and opens over the main area, where Esc closes it and following a link in it does too.
function Layout() {
  const pathname = useRouterState({ select: (s) => s.location.pathname })
  return (
    <FrameLayout pathname={pathname} className={styles.frame} topBar={(navigation) => <TopBar navigation={navigation} />} pane={<LeftPane />}>
      <FiltersProvider preferences={adminPreferences} leftWidth={LEFT_WIDTH}>
        <Outlet />
      </FiltersProvider>
    </FrameLayout>
  )
}
