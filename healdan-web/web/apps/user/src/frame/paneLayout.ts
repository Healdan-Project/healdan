// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

// How wide the panes beside the list are drawn in a wide window, from what the person chose by dragging their dividers
// (or the defaults), and how far each divider may go. The list takes the rest, and is never squeezed for them: on a small
// window the panes' limits shrink instead. In a narrow window the panes fold away, and none of this applies.

import { MAIN_MIN, RIGHT, rightLimits, within, type Limits } from '@healdan/shell'

// The right region's own numbers are every app's, so they're the shell's (sideWidths.ts)
export { MAIN_MIN, RIGHT, rightLimits, within }

/** The left pane, Navigation */
export const LEFT = { min: 180, max: 420, initial: 248 }

/** Each pane whose width is remembered: the left pane, the right region with the details or Filters, and the reading pane */
export type PaneName = 'left' | 'right' | 'preview'

/** What the person has chosen for each pane; one not chosen takes its default */
export type Chosen = Partial<Record<PaneName, number>>

export interface PaneLayout {
  left: number
  right: number
  preview: number
  leftLimits: Limits
  rightLimits: Limits
}

/** A page needs more room than a document's details do: a share of the window, as the reading pane had before it could be resized */
export function previewInitial(window: number): number {
  return Math.round(Math.min(640, Math.max(360, window * 0.42)))
}

/** A pane's width when the person hasn't chosen one, or has gone back to the default */
export function initialWidth(name: PaneName, window: number): number {
  return name === 'left' ? LEFT.initial : name === 'right' ? RIGHT.initial : previewInitial(window)
}

/**
 * How far the left divider goes in a window this wide. Room for the right region at its narrowest is always left beside the
 * list, so the left pane keeps its width as the region opens and closes.
 */
export function leftLimits(window: number): Limits {
  return { min: LEFT.min, max: Math.max(LEFT.min, Math.min(LEFT.max, window - MAIN_MIN - RIGHT.min)) }
}

/**
 * The widths the panes are drawn at. A chosen width that no longer fits the window is drawn at the limit, and what was chosen
 * stays as it was, so a window made wide again gets it back. The left pane comes first, and the right region takes what the
 * list leaves it, down to its narrowest.
 */
export function layoutFor(window: number, chosen: Chosen): PaneLayout {
  const left = within(chosen.left ?? LEFT.initial, leftLimits(window))
  const right = rightLimits(window, left)
  return {
    left,
    right: within(chosen.right ?? RIGHT.initial, right),
    preview: within(chosen.preview ?? previewInitial(window), right),
    leftLimits: leftLimits(window),
    rightLimits: right,
  }
}
