// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { KeyboardEvent } from 'react'

/** What pressesEnter reads of a keydown: React's KeyboardEvent has it all */
export type EnterPress = Pick<KeyboardEvent<Element>, 'key' | 'keyCode' | 'repeat' | 'defaultPrevented'> & { nativeEvent: Pick<globalThis.KeyboardEvent, 'isComposing'> }

/** What entersSave reads of a keydown: an Enter press and where it was made */
export type EnterKey = EnterPress & Pick<KeyboardEvent<Element>, 'target'>

/**
 * Whether a key is one press of Enter that nothing took first, as a page's default action takes it (the helper pages'
 * spec, section 4.2): an Enter held down presses once, and an Enter that is part of a composition never does, as what a
 * page answers can't be taken back.
 */
export function pressesEnter(event: EnterPress): boolean {
  if (event.key !== 'Enter' || event.repeat || event.defaultPrevented) return false
  // WebKit, the helper's web view on macOS, sends the keydown that commits a composition with isComposing false and keyCode 229
  return !event.nativeEvent.isComposing && event.keyCode !== 229
}

/** A popover's or a dialog's, which React passes a keydown up from through the form, though it isn't drawn in it */
const POPOVER = '[role="dialog"], [role="listbox"]'

/**
 * Whether a key is Enter in a one-line text field of the form, Name's or a property's, which presses Save when it's on, as
 * the native window's default button (the helper pages' spec, section 4.2). A list, a person's field, a date and a
 * popover keep Enter for themselves, and so does anything that took it first, as pressesEnter says.
 */
export function entersSave(event: EnterKey): boolean {
  const field = event.target
  if (!pressesEnter(event)) return false
  return field instanceof HTMLInputElement && field.type === 'text' && field.getAttribute('role') !== 'combobox' && field.closest(POPOVER) === null
}
