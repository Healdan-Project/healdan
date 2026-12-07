// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createContext, useContext, useRef, useState, type ReactNode } from 'react'
import type { components } from '@healdan/api'
import { t } from '@healdan/ui'
import type { DocumentAction } from '../actions/useDocumentActions'
import { AccessDialog, type AccessTarget } from './AccessDialog'

export type { AccessTarget } from './AccessDialog'

interface Access {
  /** Opens Who Can Use {name} for a document or a folder */
  open: (target: AccessTarget) => void
}

const Context = createContext<Access | null>(null)

export function useAccess(): Access {
  const access = useContext(Context)
  if (!access) throw new Error('useAccess needs an AccessProvider')
  return access
}

/**
 * Every permissions dialog of the User app (user app gaps spec 9.6): the Access tab's Change…, More's and a document's
 * menu's Permissions…, and a folder's three menus' open the one dialog, drawn here, in the frame, so it goes with the
 * frame once the person is signed out. Each opening is a dialog of its own, which asks the server again.
 */
export function AccessProvider({ children }: { children: ReactNode }) {
  const [open, setOpen] = useState<{ target: AccessTarget; asked: number }>()
  const asked = useRef(0)
  const value: Access = { open: (target) => setOpen({ target, asked: ++asked.current }) }
  return (
    <Context.Provider value={value}>
      {children}
      {open && <AccessDialog key={open.asked} target={open.target} onClose={() => setOpen(undefined)} />}
    </Context.Provider>
  )
}

/** The folders the dialog takes: a matter's own folder and the folders inside it, never a Store or a search folder */
export function hasAccessDialog(kind: components['schemas']['FolderView']['kind']): boolean {
  return kind === 'folder' || kind === 'matter'
}

/**
 * Permissions…, for one folder of a kind the dialog takes, in its three menus (spec 9.6); nothing for any other. Always
 * enabled: someone without the Security permission sees the same dialog with no controls.
 */
export function usePermissionsAction(folder: { id: number; name: string; kind: components['schemas']['FolderView']['kind'] } | undefined): DocumentAction | undefined {
  const access = useAccess()
  if (!folder || !hasAccessDialog(folder.kind)) return undefined
  return { id: 'permissions', label: t('access.menu'), icon: 'shieldLock', isDisabled: false, perform: () => access.open({ kind: 'folder', id: folder.id, name: folder.name }) }
}
