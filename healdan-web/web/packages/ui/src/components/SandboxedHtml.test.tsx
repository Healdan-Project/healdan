// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { SANDBOXED_POLICY, SandboxedHtml, sandboxedDocument } from './SandboxedHtml'

const HTML = '<p onclick="alert(1)">Hello</p><script>alert(2)</script><img src="https://example.test/x.png">'

describe('SandboxedHtml', () => {
  it('draws the HTML only in a frame with an empty sandbox, never in the page itself', async () => {
    const { container } = render(<SandboxedHtml html={HTML} title="Message Preview" />)
    const frame = screen.getByTitle('Message Preview')
    expect(frame.tagName).toBe('IFRAME')
    // Empty, so no script, no form, no popup and no origin shared with the app
    expect(frame.getAttribute('sandbox')).toBe('')
    expect(frame.hasAttribute('src')).toBe(false)
    expect(frame.getAttribute('referrerpolicy')).toBe('no-referrer')
    expect(frame.getAttribute('srcdoc')).toBe(sandboxedDocument(HTML))
    // Nothing of the HTML is an element of the page
    expect(container.querySelector('p, script, img')).toBeNull()
    await expectNoAxeViolations(container)
  })

  it("puts a policy that loads nothing first in the frame's page, before the HTML", () => {
    expect(SANDBOXED_POLICY).toBe("default-src 'none'; style-src 'unsafe-inline'")
    const page = sandboxedDocument(HTML)
    const policy = `<meta http-equiv="Content-Security-Policy" content="${SANDBOXED_POLICY}">`
    expect(page).toContain(policy)
    expect(page.indexOf(policy)).toBeLessThan(page.indexOf(HTML))
    expect(page.startsWith('<!doctype html><html><head>')).toBe(true)
  })
})
