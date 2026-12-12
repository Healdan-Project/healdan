// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link } from '@tanstack/react-router'
import { HelpMenu, TopBar as SharedTopBar, type NavigationButton } from '@healdan/shell'
import { IconButton, t } from '@healdan/ui'
import { SearchBox } from '../search/SearchBox'
import { PersonMenu } from './PersonMenu'
import { REGION_BUTTON, useRightRegion } from './RightRegion'

/**
 * The top bar. In a narrow window it holds the buttons behind which the left pane and the right region fold away, each
 * named for what it opens and saying whether it is open. The bar itself is @healdan/shell's.
 */
export function TopBar({ navigation }: { navigation?: NavigationButton }) {
  const region = useRightRegion()
  return (
    <SharedTopBar
      navigation={navigation}
      brand={(props) => <Link to="/" {...props} />}
      search={<SearchBox />}
      controls={
        <>
          <HelpMenu guide="https://docs.healdan.com/user/" />
          {region.narrow && (
            <IconButton icon="dock" label={t('frame.side')} aria-expanded={region.narrowOpen} onPress={() => region.setNarrowOpen(!region.narrowOpen)} {...{ [REGION_BUTTON]: true }} />
          )}
          <PersonMenu />
        </>
      }
    />
  )
}
