// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'

// jsdom can't compute what a style draws, so this reads each component's stylesheet: every rule for a focus-visible
// state must use the shared tokens, never a colour of its own.
const sheets = import.meta.glob<string>('./*.module.css', { query: '?raw', import: 'default', eager: true })

describe('focus style', () => {
  it('finds the components stylesheets', () => {
    expect(Object.keys(sheets).sort()).toEqual([
      './Breadcrumbs.module.css',
      './Button.module.css',
      './ButtonGroup.module.css',
      './Choices.module.css',
      './ColumnsPanel.module.css',
      './ComboBox.module.css',
      './CopyButton.module.css',
      './DatePicker.module.css',
      './DayRange.module.css',
      './Dialog.module.css',
      './DialogButtons.module.css',
      './Fields.module.css',
      './FilterRow.module.css',
      './Filters.module.css',
      './GroupChip.module.css',
      './IconButton.module.css',
      './Menu.module.css',
      './NavPane.module.css',
      './Note.module.css',
      './Notice.module.css',
      './NumberRange.module.css',
      './Overlay.module.css',
      './PageHead.module.css',
      './PlainTable.module.css',
      './ProgressBar.module.css',
      './SandboxedHtml.module.css',
      './SearchPicker.module.css',
      './SectionHeading.module.css',
      './SettingRow.module.css',
      './Splitter.module.css',
      './StatusDot.module.css',
      './Table.module.css',
      './Tabs.module.css',
      './Toast.module.css',
      './ToggleButtons.module.css',
      './Tooltip.module.css',
      './Tray.module.css',
      './Tree.module.css',
      './VisuallyHidden.module.css',
    ])
  })

  for (const [file, css] of Object.entries(sheets)) {
    it(`${file} uses the shared focus outline on focus-visible`, () => {
      // A rule that applies only without the focus (`:not([data-focus-visible])`, as a hover's) isn't a focus style
      const rules = [...css.matchAll(/([^{}]*\[data-focus-visible\][^{}]*)\{([^}]*)\}/g)].filter(([, selector]) => selector!.replace(/:not\(\[data-focus-visible\]\)/g, '').includes('[data-focus-visible]'))
      // The left pane's entries and the crumbs are the apps' router links, and a table's box, a heading and a setting's
      // switch plain elements, not React Aria's parts, so they take :focus-visible, as an IconLink does
      if (['./NavPane.module.css', './Breadcrumbs.module.css', './PlainTable.module.css', './SectionHeading.module.css', './SettingRow.module.css', './IconButton.module.css'].includes(file)) rules.push(...css.matchAll(/([^{}]*:focus-visible[^{}]*)\{([^}]*)\}/g))
      // ButtonGroup and Tooltip join and wrap Buttons, which draw their own focus, as CopyButton lays one out
      const unfocused = ['Dialog', 'Overlay', 'Tray', 'VisuallyHidden', 'ProgressBar', 'StatusDot', 'GroupChip', 'ButtonGroup', 'Tooltip', 'CopyButton', 'SandboxedHtml', 'PageHead', 'DialogButtons', 'Notice', 'NumberRange', 'DayRange', 'Filters', 'Note'].map((name) => `./${name}.module.css`)
      if (unfocused.includes(file)) {
        // The dialog and the tray hold focusable parts, not focus of their own; hidden text, a progress bar, a status and a
        // group's chip are never focused, a frame's own page takes the focus, not the frame, and a page's heading takes the
        // style of the page that moves the focus to it; a number range holds text fields and a day range date pickers, which draw
        // their own, as the buttons of the filters' pane and chips do
        expect(rules).toHaveLength(0)
        return
      }
      expect(rules.length).toBeGreaterThan(0)
      if (file === './Table.module.css' || file === './SearchPicker.module.css' || file === './ColumnsPanel.module.css') {
        // Rows touch, and an outline set off outside them would be cut off by the box they scroll in
        for (const [, selector, body] of rules) expect(body, selector).toContain('box-shadow: var(--hd-focus-inset)')
        return
      }
      if (file === './PlainTable.module.css') {
        // A table's box can be as wide as the page, which would cut off an outline set off outside it
        for (const [, selector, body] of rules) {
          expect(body, selector).toContain('outline: var(--hd-focus-outline)')
          expect(body, selector).toContain('outline-offset: calc(var(--hd-focus-offset) * -1)')
        }
        return
      }
      for (const [, selector, body] of rules) {
        expect(body, selector).toContain('outline: var(--hd-focus-outline)')
        expect(body, selector).toContain('outline-offset: var(--hd-focus-offset)')
      }
    })
  }

  it('lets a dialog taller than the viewport scroll', () => {
    expect(sheets['./Dialog.module.css']).toMatch(/max-height:\s*calc\(100dvh/)
    expect(sheets['./Dialog.module.css']).toMatch(/overflow:\s*auto/)
  })
})
