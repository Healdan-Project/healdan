// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Outlet, useRouterState } from '@tanstack/react-router'
import { useId } from 'react'
import { FrameLayout, SignedOut } from '@healdan/shell'
import { t } from '@healdan/ui'
import { AccessProvider } from '../access/AccessProvider'
import { OpenInAppProvider } from '../actions/OpenInAppState'
import { ReleaseProvider } from '../actions/ReleaseProvider'
import { ReindexProvider } from '../actions/useReindex'
import { DetailsTabProvider } from '../details/DetailsTab'
import { FilingProvider } from '../filing/FilingProvider'
import { OrganisingProvider } from '../organising/OrganisingProvider'
import { QuickLookProvider } from '../preview/QuickLookState'
import { useSignedOut } from '../services'
import { LeftPane } from './LeftPane'
import { PaneFrame, PaneSplitter } from './PaneWidths'
import { RightRegionProvider } from './RightRegion'
import { StorageBanner } from './StorageBanner'
import { TopBar } from './TopBar'
import styles from './Frame.module.css'

// The top bar, the left pane and the main area, which holds the route's view. Once a request has said the person is
// signed out, nothing else is worth showing. In a wide window a divider between the left pane and the main area resizes the
// pane (PaneWidths.tsx). In a narrow window the left pane folds away behind a button of the top bar and opens over the list
// (spec 5), where Esc closes it and following a link in it does too.
export function Frame() {
  const signedOut = useSignedOut()
  if (signedOut) return <SignedOut />
  return (
    <RightRegionProvider>
      <QuickLookProvider>
        <OpenInAppProvider>
          <FilingProvider>
            <OrganisingProvider>
              <ReleaseProvider>
                <ReindexProvider>
                  <AccessProvider>
                    <DetailsTabProvider>
                      <Layout />
                    </DetailsTabProvider>
                  </AccessProvider>
                </ReindexProvider>
              </ReleaseProvider>
            </OrganisingProvider>
          </FilingProvider>
        </OpenInAppProvider>
      </QuickLookProvider>
    </RightRegionProvider>
  )
}

function Layout() {
  const pathname = useRouterState({ select: (s) => s.location.pathname })
  const paneId = useId()
  return (
    <FrameLayout
      pathname={pathname}
      root={(props) => <PaneFrame {...props} />}
      topBar={(navigation) => <TopBar navigation={navigation} />}
      pane={<LeftPane />}
      paneId={paneId}
      mainClassName={styles.main}
    >
      {/* At the main area's edge, and in its landmark, as all content is; drawn over the pane's edge (Frame.module.css) */}
      <PaneSplitter name="left" aria-label={t('frame.resize', { name: t('pane.label') })} controls={paneId} className={styles.splitter} />
      <StorageBanner />
      <Outlet />
    </FrameLayout>
  )
}
