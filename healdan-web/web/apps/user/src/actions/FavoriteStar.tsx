// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useFavorite, type Starred } from '@healdan/shell'
import { Button, Icon, Tooltip } from '@healdan/ui'
import styles from './actions.module.css'

// Moved to @healdan/shell, for the apps to share, and re-exported here for its importers
export { useFavorite, type Favorite, type Starred } from '@healdan/shell'

/**
 * The star of a folder (beside its name) or of a document (beside its name in the details): in My Favorites or not
 * (spec 4, 6.1), named in a tooltip (web polish spec 5.3). While its change runs it's pending, not disabled: it takes no
 * press, and keeps the focus, which Chromium moves off a disabled button.
 */
export function FavoriteStar({ what, add, remove }: { what: Starred; add: string; remove: string }) {
  const { favorite, isUnknown, isBusy, toggle } = useFavorite(what)
  return (
    <Tooltip label={favorite ? remove : add}>
      <Button variant="quiet" aria-label={favorite ? remove : add} isDisabled={isUnknown} isPending={isBusy} onPress={() => void toggle()}>
        <span className={favorite ? styles.starred : styles.star}>
          <Icon name={favorite ? 'starFilled' : 'star'} size={18} />
        </span>
      </Button>
    </Tooltip>
  )
}
