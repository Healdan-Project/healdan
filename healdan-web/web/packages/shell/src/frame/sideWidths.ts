// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

// How wide the region at a list's side may be in a wide window, in every app: the list is never squeezed for it, so on a
// small window its limits shrink instead. In a narrow window it folds away (narrow.ts), and none of this applies.

import { useSyncExternalStore } from 'react'
import { clampWidth } from '@healdan/ui'

/** The right region with the details or Filters */
export const RIGHT = { min: 260, initial: 300 }

/**
 * The widest scrollbar that takes room, Windows' (macOS shows one too when set to, and Linux's are a little narrower): the
 * list scrolls itself, so its own scrollbar takes from its columns
 */
const SCROLLBAR = 17

/**
 * The least the list between the panes keeps: room for the three columns a list keeps beside the reading pane (spec section
 * 6.4), which for a search's hits are at least 416 pixels, the view's padding of 24 on each side, and the list's scrollbar.
 * The right region's border is inside its width (SideRegion.module.css).
 */
export const MAIN_MIN = 416 + 2 * 24 + SCROLLBAR

export interface Limits {
  min: number
  max: number
}

/** The width within the limits, in whole pixels, as the divider holds it */
export function within(width: number, { min, max }: Limits): number {
  return clampWidth(width, min, max)
}

/** How far the right divider goes beside a left pane this wide: half the window at most, and what the list leaves */
export function rightLimits(window: number, left: number): Limits {
  return { min: RIGHT.min, max: Math.max(RIGHT.min, Math.min(Math.floor(window / 2), window - MAIN_MIN - left)) }
}

function subscribe(onChange: () => void): () => void {
  window.addEventListener('resize', onChange)
  return () => window.removeEventListener('resize', onChange)
}

/**
 * The width the page is laid out in, as it changes: the layout viewport's, which the frame's grid has. Not innerWidth, which
 * mobile Safari gives as the visual viewport's, smaller while the page is pinch-zoomed.
 */
export function useWindowWidth(): number {
  return useSyncExternalStore(subscribe, () => document.documentElement.clientWidth, () => 1280)
}
