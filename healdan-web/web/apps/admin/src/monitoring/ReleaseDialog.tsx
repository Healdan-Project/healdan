// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { useApi, useMe } from '@healdan/shell'
import { toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { plural, t } from '../strings'
import styles from '../people/People.module.css'

type A = adminComponents['schemas']

/** A check-out to release: the document, the computer that holds it (none for the browser's), and who has it */
export interface Releasable {
  docNumber: number
  title: string
  device: string | null
  deviceId: string | null
  holder: { id: number; name: string }
}

/** A row of Checked Out, as the dialog names it */
export function releasableOf(row: A['CheckoutRow']): Releasable {
  return { docNumber: row.docNumber, title: row.title, device: row.device, deviceId: row.deviceId, holder: { id: row.checkedOutTo.id, name: row.checkedOutTo.name } }
}

export interface ReleaseDialogProps {
  /** One check-out or several, in the order they're released */
  checkouts: readonly Releasable[]
  /** A press of Release is over, with what it released, maybe nothing: the lists that show them are read again */
  onDone: (released: Releasable[]) => void
  /** The dialog closes: Cancel, Esc, a click outside, or once all are released */
  onClose: () => void
}

/**
 * Release's question (spec 8.7, Stage 2 spec 7.10), a person's page's and Checked Out's: for one check-out, its title and
 * what's lost, naming the computer that holds it; for several, each by title, holder and computer, then what's lost. Each
 * goes through the public API's `DELETE /v1/documents/{n}/checkout`, as an administrator may, one after another; the
 * administrator's own, held on a computer, with that computer's id, as its holder must. A refusal stops the run: what it
 * released is said in a toast and leaves the question, which keeps the rest and says why, so Release again tries them.
 */
export function ReleaseDialog({ checkouts, onDone, onClose }: ReleaseDialogProps) {
  const api = useApi()
  const me = useMe().data?.id
  const [left, setLeft] = useState<readonly Releasable[]>(checkouts)

  async function release() {
    const released: Releasable[] = []
    try {
      for (const one of left) {
        // One's own, held on a computer, is released only by naming that computer (`elsewhere`), as the route asks of its
        // holder; anyone else's an administrator releases as it is
        const elsewhere = one.holder.id === me && one.deviceId !== null ? { elsewhere: one.deviceId } : undefined
        await api.send('DELETE', apiPath`/v1/documents/${one.docNumber}/checkout`, undefined, elsewhere)
        released.push(one)
      }
    } catch (failure) {
      setLeft(left.filter((one) => !released.includes(one)))
      throw failure
    } finally {
      if (released.length === 1) toast(t('admin.userCheckouts.released', { title: released[0]!.title }))
      else if (released.length > 1) toast(plural('admin.release.manyDone', released.length))
      // Refused or not, the lists may have changed: another administrator released one first
      onDone(released)
    }
  }

  const one = left.length === 1 ? left[0] : undefined
  return (
    <Confirm
      title={one !== undefined ? t('admin.userCheckouts.releaseTitle', { title: one.title }) : plural('admin.release.manyTitle', left.length)}
      confirm={t('admin.userCheckouts.releaseConfirm')}
      run={release}
      onClose={onClose}
    >
      {one !== undefined ? (
        <p className={styles.line}>
          {one.device !== null ? t('admin.userCheckouts.releaseOn', { name: one.holder.name, computer: one.device }) : t('admin.userCheckouts.releaseLine', { name: one.holder.name })}
        </p>
      ) : (
        <>
          <ul aria-label={t('admin.release.manyList')} className={styles.line}>
            {left.map((each) => (
              <li key={each.docNumber}>
                {each.device !== null
                  ? t('admin.release.manyItemOn', { title: each.title, name: each.holder.name, device: each.device })
                  : t('admin.release.manyItem', { title: each.title, name: each.holder.name })}
              </li>
            ))}
          </ul>
          <p className={styles.line}>{t('admin.release.manyLine')}</p>
        </>
      )}
    </Confirm>
  )
}
