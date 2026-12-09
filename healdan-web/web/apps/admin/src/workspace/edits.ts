// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react'

/** Where a panel of the chosen folder stands: nothing changed, changed and unsaved, or its save on its way */
export type EditState = 'clean' | 'dirty' | 'saving'

/** What a panel tells the Workspace Editor of its state, under the panel's own name (`access`, `values`, `rule`) */
export type ReportEdit = (part: string, state: EditState) => void

export const EditsContext = createContext<ReportEdit | null>(null)

/**
 * Tells the Workspace Editor where the panel stands, as it changes, and that it's clean once it goes, so the editor can
 * ask before another folder is chosen over an unsaved change, and wait for a save on its way.
 */
export function useEditState(part: string, dirty: boolean, saving: boolean) {
  const report = useContext(EditsContext)
  const state: EditState = saving ? 'saving' : dirty ? 'dirty' : 'clean'
  useEffect(() => {
    report?.(part, state)
  }, [report, part, state])
  useEffect(() => () => report?.(part, 'clean'), [report, part])
}

/**
 * Hears a part's report after the page has taken it in: the part, where it stood before, where it stands now, and where
 * every part that isn't clean stands now
 */
export type AfterEdit = (part: string, was: EditState | undefined, state: EditState, all: EditState[]) => void

/** Where a page's parts stand, which it gives them through EditsContext and its Leave question (LeavePageQuestion) */
export interface EditParts {
  /** What each part calls through EditsContext as it changes (useEditState); the same function for the page's life */
  report: ReportEdit
  /** Where the parts stand together: a save on its way, else a change unsaved, else nothing */
  standing: EditState
  /** Whether any part is unsaved or saving at this moment, read when the page would be left, as a report can come first */
  changing: () => boolean
  /** Where each part that isn't clean stands, at this moment */
  states: () => EditState[]
  /** Forgets every part's change, as when the page drops them: a folder that went, or Discard Changes on another's choice */
  clear: () => void
}

/**
 * A page's parts that each save on their own (a person's groups, a Store's Who Can See It, the Workspace Editor's panels,
 * Sign-In's options, a Settings page): each reports through EditsContext, and the page asks before it's left over any
 * that's unsaved. `after`, read at each report, hears it once it's taken in, as the Workspace Editor's choice of another
 * folder waits for a save.
 */
export function useEditParts(after?: AfterEdit): EditParts {
  const parts = useRef(new Map<string, EditState>())
  const [standing, setStanding] = useState<EditState>('clean')
  const heard = useRef(after)
  useEffect(() => {
    heard.current = after
  })
  const report = useCallback((part: string, state: EditState) => {
    const was = parts.current.get(part)
    if (state === 'clean') parts.current.delete(part)
    else parts.current.set(part, state)
    const all = [...parts.current.values()]
    setStanding(all.includes('saving') ? 'saving' : all.length > 0 ? 'dirty' : 'clean')
    heard.current?.(part, was, state, all)
  }, [])
  const changing = useCallback(() => parts.current.size > 0, [])
  const states = useCallback(() => [...parts.current.values()], [])
  const clear = useCallback(() => {
    parts.current.clear()
    setStanding('clean')
  }, [])
  return { report, standing, changing, states, clear }
}
