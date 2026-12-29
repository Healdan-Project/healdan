// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import { Icon } from '../icons'
import { Button } from './Button'
import { IconButton } from './IconButton'
import { toast } from './Toast'
import styles from './CopyButton.module.css'

export interface CopyButtonProps {
  /** What goes on the clipboard: the text, or what gives it, read at the press */
  text: string | (() => string)
  /** The button's words, after the copy icon, or its tooltip when it's an icon alone */
  label: string
  /** Its accessible name, where its words alone don't say what it copies, as beside a field: "Copy the Redirect Address" */
  name?: string
  /** What the toast says once it's copied */
  copied: string
  /** What it says beside the button when the browser refuses, which tells the person to select it themselves */
  refused: string
  /** An icon alone, named by its tooltip, as in a row of icon buttons */
  iconOnly?: boolean
  /** Takes the focus as it first draws, as a dialog's first stop does */
  autoFocus?: boolean
}

/**
 * Copy: the text through the browser's clipboard, said by a toast. A browser has none on a page that isn't secure (plain
 * http:// off the machine itself), and the button isn't drawn there; one may refuse a copy, which is said beside the
 * button, as an alert, until a copy works, and the text stays where it is to be selected.
 */
export function CopyButton({ text, label, name, copied, refused, iconOnly = false, autoFocus }: CopyButtonProps) {
  const clipboard = typeof navigator === 'undefined' ? undefined : navigator.clipboard
  const [failed, setFailed] = useState(false)
  if (clipboard === undefined) return null

  async function copy(to: Clipboard) {
    setFailed(false)
    try {
      await to.writeText(typeof text === 'function' ? text() : text)
      toast(copied)
    } catch {
      setFailed(true)
    }
  }

  return (
    <span className={styles.copy}>
      {iconOnly ? (
        <IconButton icon="copy" label={label} name={name} autoFocus={autoFocus} onPress={() => void copy(clipboard)} />
      ) : (
        <Button aria-label={name} autoFocus={autoFocus} onPress={() => void copy(clipboard)}>
          <span className={styles.face}>
            <Icon name="copy" size={14} />
            {label}
          </span>
        </Button>
      )}
      {failed && (
        <span className={styles.refused} role="alert">
          {refused}
        </span>
      )}
    </span>
  )
}
