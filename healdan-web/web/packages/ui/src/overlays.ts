// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

let opened = 0

/** A dialog or a right-click menu has opened: each calls this as it does */
export function overlayOpened(): void {
  opened += 1
}

/**
 * How many dialogs and right-click menus have opened since the page loaded. What waits for an answer before it opens a
 * dialog of its own compares it with what it was when it asked: once it has grown, the person has moved on.
 */
export function overlaysOpened(): number {
  return opened
}
