// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { KeyboardEvent } from 'react'

/** What entersSave reads of a keydown: React's KeyboardEvent has it all */
export type EnterKey = Pick<KeyboardEvent<Element>, 'key' | 'keyCode' | 'repeat' | 'defaultPrevented' | 'target'> & { nativeEvent: Pick<globalThis.KeyboardEvent, 'isComposing'> }

/** A popover's or a dialog's, which React passes a keydown up from through the form, though it isn't drawn in it */
const POPOVER = '[role="dialog"], [role="listbox"]'

/**
 * Whether a key is Enter in a one-line text field of the form, Name's or a property's, which presses Save when it's on, as
 * the native window's default button (the helper pages' spec, section 4.2). A list, a person's field, a date and a
 * popover keep Enter for themselves, and so does anything that took it first. An Enter held down presses Save once, and
 * an Enter that is part of a composition never does: a document filed can't be taken back.
 */
export function entersSave(event: EnterKey): boolean {
  const field = event.target
  if (event.key !== 'Enter' || event.repeat || event.defaultPrevented) return false
  // WebKit, the helper's web view on macOS, sends the keydown that commits a composition with isComposing false and keyCode 229
  if (event.nativeEvent.isComposing || event.keyCode === 229) return false
  return field instanceof HTMLInputElement && field.type === 'text' && field.getAttribute('role') !== 'combobox' && field.closest(POPOVER) === null
}
