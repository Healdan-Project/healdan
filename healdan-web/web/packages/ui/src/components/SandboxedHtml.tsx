// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import styles from './SandboxedHtml.module.css'

/**
 * The policy of the page the HTML is drawn in: nothing is loaded (no picture, font, stylesheet, script, frame or form),
 * and only the styles written in the HTML itself apply. A policy the HTML carries of its own can only take more away.
 */
export const SANDBOXED_POLICY = "default-src 'none'; style-src 'unsafe-inline'"

/**
 * The page a frame draws for the HTML: the policy first, in the head, before anything of the HTML is read, then the
 * HTML as it is. The HTML is never read by this page's own parser, only by the frame's.
 */
export function sandboxedDocument(html: string): string {
  return `<!doctype html><html><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="${SANDBOXED_POLICY}"></head><body>${html}</body></html>`
}

export interface SandboxedHtmlProps {
  /** The HTML to draw, whatever it holds: a script, a form and a link to a picture included */
  html: string
  /** What the frame holds, as a screen reader names it */
  title: string
}

/**
 * HTML somebody typed, drawn where nothing in it can run or load: a frame with an empty `sandbox` (so no script, no form,
 * no popup, no navigation of the page around it, and an origin of its own, apart from the app's) whose page carries a
 * policy that loads nothing (SANDBOXED_POLICY). Never give it `allow-scripts` or `allow-same-origin`. The frame's page
 * also takes on the policy of the page around it, so where that page allows no inline style, as Healdan's apps don't,
 * the HTML's own `style` attributes and `<style>` blocks aren't applied.
 */
export function SandboxedHtml({ html, title }: SandboxedHtmlProps) {
  return <iframe title={title} sandbox="" srcDoc={sandboxedDocument(html)} referrerPolicy="no-referrer" className={styles.frame} />
}
