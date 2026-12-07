// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, useRef, useState } from 'react'
import { ApiError, type components } from '@healdan/api'
import { Button, Dialog, formatDateAndTime, formatVersion, t } from '@healdan/ui'
import { messageFor } from '../frame/errors'
import { useRestoreVersion } from './useRestoreVersion'
import styles from './details.module.css'

type S = components['schemas']

export interface ConfirmRestoreProps {
  document: S['DocumentView']
  /** The version's row in the Versions tab, whose file is restored */
  row: S['VersionView']
  /** Closes the dialog, restored or not */
  onClose: () => void
}

/**
 * The question before a restore (spec 5.3): "Restore Version 2?", saying who saved it and when, the version it becomes, the
 * next major number as Upload New Version counts (VersionOrNew), and that the others stay. Enter restores, as a restore
 * can be undone by restoring another. Restore is pressed once: while its request is on its way it takes no press, and the
 * dialog holds, Cancel greyed out and Esc ignored, so what the server answers is seen. Done, the dialog closes and the
 * toast says so; a `409` shows the server's own sentence (it's checked out, locked, already current), anything else the
 * catalogue's, and the dialog stays to try again or cancel.
 */
export function ConfirmRestore({ document, row, onClose }: ConfirmRestoreProps) {
  const textId = useId()
  const restore = useRestoreVersion(document.docNumber)
  const [refusal, setRefusal] = useState<string>()
  // The mutation's own pending state comes a render later, and a second press can come before it
  const sending = useRef(false)
  const version = formatVersion(row.version)
  const next = String(Number.parseInt(document.version, 10) + 1)
  const saved = row.date ? formatDateAndTime(row.date) : undefined
  const line =
    row.by?.name && saved
      ? t('restore.line', { version, name: document.name, who: row.by.name, date: saved.date, time: saved.time, next })
      : t('restore.lineUnrecorded', { version, name: document.name, next })

  function confirm() {
    if (sending.current) return
    sending.current = true
    setRefusal(undefined)
    restore.mutate(row.version, {
      onSuccess: onClose,
      onError: (error) => setRefusal(error instanceof ApiError && error.status === 409 && error.detail ? error.detail : messageFor(error)),
      onSettled: () => {
        sending.current = false
      },
    })
  }

  return (
    <Dialog title={t('restore.title', { version })} aria-describedby={textId} isOpen onOpenChange={(open) => !open && !sending.current && onClose()}>
      {(close) => (
        <>
          <p id={textId} className={styles.questionText}>
            {line}
          </p>
          {refusal && (
            <p role="alert" className={styles.questionRefusal}>
              {refusal}
            </p>
          )}
          <div className={styles.questionActions}>
            <Button variant="default" autoFocus isPending={restore.isPending} onPress={confirm}>
              {t('restore.confirm')}
            </Button>
            <Button isDisabled={restore.isPending} onPress={close}>
              {t('common.cancel')}
            </Button>
          </div>
        </>
      )}
    </Dialog>
  )
}
