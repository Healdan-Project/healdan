// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useFavorite, type Starred } from '@healdan/shell'
import { IconButton } from '@healdan/ui'
import { t } from '../strings'

/**
 * A star that puts a folder or a document in My Favorites, or takes it out, as the User app's FavoriteStar: the middle's
 * star for the place shown, and the Open page's details' for the document chosen, both in the native windows' words
 */
export function Star({ of }: { of: Starred }) {
  const { favorite, isUnknown, isBusy, toggle } = useFavorite(of)
  return (
    <IconButton
      variant="quiet"
      icon={favorite ? 'starFilled' : 'star'}
      label={t(favorite ? 'helper.star.remove' : 'helper.star.add')}
      isDisabled={isUnknown}
      isPending={isBusy}
      onPress={() => void toggle()}
    />
  )
}
