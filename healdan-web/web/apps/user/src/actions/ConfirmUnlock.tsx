// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId } from 'react'
import { Button, Dialog, plural, t } from '@healdan/ui'
import { holdState, lockedSentence, type ReleaseTarget } from './checkout'
import styles from './actions.module.css'

export interface ConfirmUnlockProps {
  /** The locks to take off, in the selection's order: some taken by someone else, whom the question names; any of the person's own, which it doesn't */
  documents: ReleaseTarget[]
  /** The person's own id, by which their own locks are left out of what's named */
  meId: number | undefined
  onConfirm: () => void
  onCancel: () => void
}

/**
 * An administrator's question before unlocking what someone else locked: "Unlock Lease – Engrossment.docx?", who locked it
 * and when, and that anyone who can edit it can then check it out. Several name each that someone else locked, and the
 * button counts every document it unlocks. Unlock comes first, as in the app's other questions; Cancel, after it, has the
 * focus, as the lock isn't the administrator's to give back, so Enter unlocks nothing, and Esc is Cancel.
 */
export function ConfirmUnlock({ documents, meId, onConfirm, onCancel }: ConfirmUnlockProps) {
  const describedBy = useId()
  const others = documents.filter((one) => {
    const state = holdState(one.hold, meId)
    return state.kind === 'locked' && !state.mine
  })
  const one = documents.length === 1 ? documents[0] : undefined
  return (
    <Dialog
      title={one ? t('unlock.title', { name: one.name }) : plural('unlockTitle', documents.length)}
      aria-describedby={describedBy}
      isOpen
      onOpenChange={(open) => !open && onCancel()}
    >
      {(close) => (
        <>
          <div id={describedBy}>
            {one?.hold ? (
              <p className={styles.unlockText}>{lockedSentence(one.hold)}</p>
            ) : (
              <ul className={styles.unlockList}>
                {others.map((document) => (
                  <li key={document.docNumber}>{t('unlock.item', { name: document.name, sentence: document.hold ? lockedSentence(document.hold) : '' })}</li>
                ))}
              </ul>
            )}
            <p className={styles.unlockText}>{one ? t('unlock.after') : t('unlock.afterMany')}</p>
          </div>
          <div className={styles.releaseActions}>
            <Button
              variant="default"
              onPress={() => {
                close()
                onConfirm()
              }}
            >
              {plural('unlockConfirm', documents.length)}
            </Button>
            <Button autoFocus onPress={close}>
              {t('common.cancel')}
            </Button>
          </div>
        </>
      )}
    </Dialog>
  )
}
