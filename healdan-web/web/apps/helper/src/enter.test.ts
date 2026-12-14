// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { afterEach, describe, expect, it } from 'vitest'
import { entersSave, pressesEnter, type EnterKey } from './enter'

/** A field drawn in the page, inside `around` (a role) when given */
function field(html: string, around?: string): Element {
  const box = document.createElement('div')
  if (around) box.setAttribute('role', around)
  box.innerHTML = html
  document.body.append(box)
  return box.firstElementChild!
}

/** A keydown on `target`: Enter, not repeated, not composing, unless `over` says otherwise */
function key(target: Element, over: Partial<Omit<EnterKey, 'nativeEvent'>> & { isComposing?: boolean } = {}): EnterKey {
  const { isComposing = false, ...rest } = over
  return { key: 'Enter', keyCode: 13, repeat: false, defaultPrevented: false, target, nativeEvent: { isComposing }, ...rest }
}

afterEach(() => {
  document.body.innerHTML = ''
})

describe('Enter in the form', () => {
  it('presses Save from a one-line text field', () => {
    expect(entersSave(key(field('<input type="text">')))).toBe(true)
  })

  it('leaves Enter to a list, a person field, a multi-line field and a tick box', () => {
    for (const html of ['<select><option>One</option></select>', '<input type="text" role="combobox">', '<textarea></textarea>', '<input type="checkbox">']) {
      expect(entersSave(key(field(html)))).toBe(false)
    }
  })

  it('leaves alone an Enter that is part of a composition: while composing, and the one that commits it in WebKit', () => {
    const name = field('<input type="text">')
    expect(entersSave(key(name, { isComposing: true }))).toBe(false)
    // WebKit, the helper's web view on macOS, sends the keydown that commits a composition with isComposing false and keyCode 229
    expect(entersSave(key(name, { keyCode: 229 }))).toBe(false)
  })

  it('presses Save once for a held Enter: its repeats do nothing', () => {
    expect(entersSave(key(field('<input type="text">'), { repeat: true }))).toBe(false)
  })

  it('leaves an Enter that something took first', () => {
    expect(entersSave(key(field('<input type="text">'), { defaultPrevented: true }))).toBe(false)
  })

  it("leaves an Enter from a dialog's or a list's popover, which React passes up through the form", () => {
    expect(entersSave(key(field('<input type="text">', 'dialog')))).toBe(false)
    expect(entersSave(key(field('<input type="text">', 'listbox')))).toBe(false)
  })

  it('takes nothing but Enter', () => {
    expect(entersSave(key(field('<input type="text">'), { key: 'a' }))).toBe(false)
  })
})

describe('Enter as a default action', () => {
  // A list's row, which opens the document on the Open page
  const row = () => field('<table><tbody><tr tabindex="0"><td>Lease</td></tr></tbody></table>').querySelector('tr')!

  it('is one press of Enter, wherever it is made', () => {
    expect(pressesEnter(key(row()))).toBe(true)
  })

  it('is no repeat of a held Enter, no part of a composition, nothing taken first, and nothing but Enter', () => {
    for (const over of [{ repeat: true }, { isComposing: true }, { keyCode: 229 }, { defaultPrevented: true }, { key: ' ' }]) {
      expect(pressesEnter(key(row(), over))).toBe(false)
    }
  })
})
