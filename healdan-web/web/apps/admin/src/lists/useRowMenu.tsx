// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useNavigate } from '@tanstack/react-router'
import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useApi } from '@healdan/shell'
import { MenuItem, overlaysOpened, toast, type ItemMenu } from '@healdan/ui'
import { menuGaveFocusBack } from '../focus'
import { t } from '../strings'
import { useRefusalFor } from '../strings/refusals'

/** A list's right-click menu (issue #341): what its Table's `contextMenu` takes, and the dialogs its items open, drawn beside the list */
export interface RowMenu {
  contextMenu: ItemMenu
  dialogs: ReactNode
}

export interface RowDialog<D> {
  /** What a menu item opened, or undefined */
  dialog: D | undefined
  open: (dialog: D) => void
  /**
   * Opens what `read` gives, once it has come: a question names what the row's item holds now, which the list may have read
   * a while ago or not at all. A failure is a toast, as the row has nowhere to say it, and nothing opens. An answer that
   * comes after something else was opened, the page's own dialogs and another menu included, or after the list has gone,
   * is dropped.
   */
  openOnce: (read: () => Promise<D>) => void
  close: () => void
}

/** The one dialog a list's menus have open. Every one that deletes asks first: no menu item deletes by itself. */
export function useRowDialog<D>(): RowDialog<D> {
  const refusalFor = useRefusalFor()
  const [dialog, setDialog] = useState<D>()
  const turn = useRef(0)
  useEffect(
    () => () => {
      turn.current += 1
    },
    [],
  )
  return {
    dialog,
    open: (next) => {
      turn.current += 1
      setDialog(() => next)
    },
    openOnce: (read) => {
      const mine = ++turn.current
      const before = overlaysOpened()
      const wanted = () => mine === turn.current && before === overlaysOpened()
      read().then(
        async (next) => {
          await menuGaveFocusBack()
          if (wanted()) setDialog(() => next)
        },
        (error: unknown) => wanted() && toast(refusalFor(error)),
      )
    },
    close: () => setDialog(undefined),
  }
}

/** Reads one thing afresh, however lately it was read, into the cache its page reads too */
export function useReadAfresh(): <T>(queryKey: readonly unknown[], path: string) => Promise<T> {
  const api = useApi()
  const queryClient = useQueryClient()
  return useCallback(
    <T,>(queryKey: readonly unknown[], path: string) => queryClient.fetchQuery({ queryKey, queryFn: ({ signal }) => api.get<T>(path, undefined, { signal }), staleTime: 0 }),
    [api, queryClient],
  )
}

/** A list's rows by their keys, which are their items' ids */
export function useById<T extends { id: number }>(items: readonly T[]): ReadonlyMap<string, T> {
  return useMemo(() => new Map(items.map((item) => [String(item.id), item])), [items])
}

/** Open, first in each menu: the row's page, as Enter opens it */
export function OpenItem({ href }: { href: string }) {
  const navigate = useNavigate()
  return (
    <MenuItem id="open" icon="arrowRight" onAction={() => void navigate({ href })}>
      {t('admin.rowMenu.open')}
    </MenuItem>
  )
}
