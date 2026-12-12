// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, useState, type ReactNode } from 'react'
import { Button, Dialog, DialogButtons, t } from '@healdan/ui'
import { Refusal } from '../frame/Refusal'
import styles from './Confirm.module.css'

export interface ConfirmProps {
  /** The question, which names what it acts on */
  title: string
  /** The button that does it */
  confirm: string
  /** What the question says of what it affects, which a screen reader reads after the title */
  children: ReactNode
  /**
   * Does it; a refusal it throws stays in the dialog, in the rule's words (P2-R12). `'keep'` keeps the question open
   * with no refusal of its own, for a run that says in the question itself what it couldn't do (Release's, item by item)
   */
  run: () => Promise<void | 'keep'>
  /** The dialog closes: Cancel, Esc, a click outside, or once done. The caller stops drawing it. */
  onClose: () => void
}

/**
 * A question before something dangerous (spec 7.2: every dangerous action asks first and names what it affects), as an
 * alert dialog with the warning sign. While it's being done, Cancel is greyed out and Esc and a click outside do nothing,
 * as the server may do it anyway: it closes once done, or stays to say why it wasn't.
 */
export function Confirm({ title, confirm, children, run, onClose }: ConfirmProps) {
  const describedBy = useId()
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()

  async function go() {
    setBusy(true)
    setFailure(undefined)
    try {
      if ((await run()) !== 'keep') onClose()
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog title={title} warning isOpen aria-describedby={describedBy} onOpenChange={(open) => !open && !busy && onClose()}>
      {(close) => (
        <div className={styles.confirmForm}>
          <div id={describedBy} className={styles.confirmForm}>
            {children}
          </div>
          <Refusal failure={failure} />
          <DialogButtons>
            <Button onPress={close} isDisabled={busy}>
              {t('common.cancel')}
            </Button>
            <Button variant="default" onPress={() => void go()} isPending={busy}>
              {confirm}
            </Button>
          </DialogButtons>
        </div>
      )}
    </Dialog>
  )
}
