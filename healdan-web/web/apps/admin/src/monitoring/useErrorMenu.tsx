// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { MenuItem, MenuSeparator, toast, type ItemMenu } from '@healdan/ui'
import { useById } from '../lists/useRowMenu'
import { t } from '../strings'
import { useRefusalFor } from '../strings/refusals'
import { errorChanged, errorKeys, isGone, markError } from './errorQueries'

type A = adminComponents['schemas']

/**
 * A fault's right-click menu in the Errors list: Open, its details below the list, greyed out while they're open, and the
 * details' Mark Resolved or Reopen, whichever applies. Neither takes anything away, so neither asks.
 */
export function useErrorMenu(errors: readonly A['ErrorRow'][], openId: number | undefined, onOpen: (key: string) => void): ItemMenu {
  const api = useApi()
  const queryClient = useQueryClient()
  const refusalFor = useRefusalFor()
  const byId = useById(errors)

  async function mark({ id, resolved }: A['ErrorRow']) {
    try {
      await errorChanged(queryClient, await markError(api, id, !resolved))
    } catch (error) {
      // A fault the server no longer has leaves the list, and its details, when open, say so
      if (isGone(error)) void queryClient.invalidateQueries({ queryKey: errorKeys.errors })
      toast(isGone(error) ? t('admin.errors.gone') : refusalFor(error))
    }
  }

  return {
    label: (key) => t('menu.for', { name: byId.get(key)?.message.split('\n')[0] ?? '' }),
    items: (key) => {
      const row = byId.get(key)
      if (row === undefined) return undefined
      return (
        <>
          <MenuItem id="open" icon="arrowRight" isDisabled={row.id === openId} onAction={() => onOpen(key)}>
            {t('admin.rowMenu.open')}
          </MenuItem>
          <MenuSeparator />
          <MenuItem id="mark" icon={row.resolved ? 'arrowBackUp' : 'check'} onAction={() => void mark(row)}>
            {t(row.resolved ? 'admin.errors.reopen' : 'admin.errors.resolve')}
          </MenuItem>
        </>
      )
    },
  }
}
