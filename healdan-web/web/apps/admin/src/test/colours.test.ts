// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'

// jsdom draws no style, and axe can't check contrast in it, so the app's stylesheets are read instead: every colour is
// one of @healdan/ui's tokens, in pairs that packages/ui's tokens.test.ts checks at AA in the light theme and the dark one.
// Each text colour here reaches AA on every plain surface, so any of them may sit on any of those. The surfaces that hold
// --hd-text only (tokens.css) may be used where the same rule sets that colour, and a surface with words of its own (the
// open entry's face, the accent fill, the top bar) where it sets them; a bar's track and fill, the mark's tile and a
// pseudo-element's bar hold no text. The top bar's words are white, on the bar alone (web polish spec 4.3).
const TEXT = ['text', 'text-secondary', 'accent-text', 'yours', 'theirs', 'caution-text', 'required', 'section-text', 'danger-text'].map((name) => `--hd-${name}`)
const PLAIN = ['window', 'bar', 'sidebar', 'row-alt', 'field', 'field-readonly', 'hover', 'header-tint'].map((name) => `--hd-${name}`)
const TEXT_ONLY = ['pill', 'selection-inactive', 'button-secondary', 'line'].map((name) => `--hd-${name}`)
// A surface with text colours of its own: the open entry's face holds --hd-current-text and --hd-text, the accent fill
// (the left pane's count) --hd-accent-on-fill, and the top bar --hd-on-topbar
const OWN_TEXT: Record<string, string[]> = {
  '--hd-current': ['--hd-current-text', '--hd-text'],
  '--hd-accent-fill': ['--hd-accent-on-fill'],
  '--hd-topbar': ['--hd-on-topbar'],
}
// What the app draws from the packages (shared UI audit): the frame's top bar, layout and left pane (§3.1), and its pages'
// plain tables, headings and breadcrumbs (§3.2)
const SHARED = ['../../../../packages/shell/src/frame/TopBar.module.css', '../../../../packages/shell/src/frame/FrameLayout.module.css', '../../../../packages/ui/src/components/NavPane.module.css', '../../../../packages/ui/src/components/PlainTable.module.css', '../../../../packages/ui/src/components/PageHead.module.css', '../../../../packages/ui/src/components/Breadcrumbs.module.css', '../../../../packages/ui/src/components/Notice.module.css']
const BAR = SHARED[0]
const ON_BAR = '--hd-on-topbar'
// What draws no text: a bar's track and fill, the chart's bars, the mark's tile and a pseudo-element's bar
const NO_TEXT = /^\.(track|fill|bar|baseline|topBarMark)\b|::(before|after)$/

const sheets = {
  ...import.meta.glob<string>('../**/*.module.css', { query: '?raw', import: 'default', eager: true }),
  ...import.meta.glob<string>(
    ['../../../../packages/shell/src/frame/TopBar.module.css', '../../../../packages/shell/src/frame/FrameLayout.module.css', '../../../../packages/ui/src/components/NavPane.module.css', '../../../../packages/ui/src/components/PlainTable.module.css', '../../../../packages/ui/src/components/PageHead.module.css', '../../../../packages/ui/src/components/Breadcrumbs.module.css', '../../../../packages/ui/src/components/Notice.module.css'],
    { query: '?raw', import: 'default', eager: true },
  ),
}

interface Rule {
  file: string
  selector: string
  body: string
}

function rules(): Rule[] {
  return Object.entries(sheets).flatMap(([file, css]) =>
    [...css.replace(/\/\*[\s\S]*?\*\//g, '').matchAll(/([^{}@]+)\{([^{}]*)\}/g)].map(([, selector, body]) => ({ file, selector: selector!.trim(), body: body! })),
  )
}

const token = (body: string, property: string) => new RegExp(`(?:^|;|\\s)${property}:\\s*var\\((--[\\w-]+)\\)`).exec(body)?.[1]

describe("The Admin app's stylesheets", () => {
  it('are there to read', () => {
    expect(Object.keys(sheets).length).toBeGreaterThanOrEqual(5)
    for (const file of SHARED) expect(Object.keys(sheets)).toContain(file)
  })

  it('name no colour of their own, only tokens', () => {
    for (const { file, selector, body } of rules()) {
      expect([file, selector, body.match(/#[0-9a-f]{3,8}\b|rgba?\(|hsla?\(/gi)]).toEqual([file, selector, null])
    }
  })

  it('give text only the colours that reach AA on every plain surface', () => {
    for (const { file, selector, body } of rules()) {
      const color = token(body, 'color')
      const background = token(body, 'background') ?? token(body, 'background-color')
      const fits = TEXT.includes(color ?? '') || (background !== undefined && (OWN_TEXT[background]?.includes(color ?? '') ?? false)) || (file === BAR && color === ON_BAR)
      if (color) expect([file, selector, fits]).toEqual([file, selector, true])
    }
  })

  it('put text only on plain surfaces, or on a surface for --hd-text with that colour set in the same rule', () => {
    for (const { file, selector, body } of rules()) {
      const background = token(body, 'background') ?? token(body, 'background-color')
      if (!background || NO_TEXT.test(selector)) continue
      const color = token(body, 'color')
      const fits = PLAIN.includes(background) || (TEXT_ONLY.includes(background) && color === '--hd-text') || (OWN_TEXT[background]?.includes(color ?? '') ?? false)
      expect([file, selector, background, fits]).toEqual([file, selector, background, true])
    }
  })
})
