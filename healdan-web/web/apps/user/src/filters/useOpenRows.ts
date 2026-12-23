// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'

const NONE: ReadonlySet<string> = new Set()

/**
 * Which rows of a folder's properties are open, by column id: those with a filter each time the panel comes to `showing`,
 * then as they are opened and closed. A filter set or dropped meanwhile opens and closes none.
 */
export function useOpenRows(filters: Record<string, unknown>, showing: boolean) {
  const [rows, setRows] = useState({ showing: false, open: NONE })
  // During the render, not in an effect, so the counts are asked for once, with the rows that start open among them
  if (showing !== rows.showing) setRows({ showing, open: showing ? new Set(Object.keys(filters)) : rows.open })

  function change(id: string, open: boolean) {
    setRows((prev) => {
      const next = new Set(prev.open)
      if (open) next.add(id)
      else next.delete(id)
      return { ...prev, open: next }
    })
  }

  return { open: rows.open, change }
}
