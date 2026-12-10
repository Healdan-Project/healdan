// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import { ApiError, apiPath, type adminComponents } from '@healdan/api'
import { useApi, useMe } from '@healdan/shell'
import { toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { Refusal } from '../forms/Refusal'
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
  /**
   * A press of Release is over, with what left the list: those it released and those no longer checked out (maybe
   * none). The lists that show them are read again.
   */
  onDone: (gone: Releasable[]) => void
  /** The dialog closes: Cancel, Esc, a click outside, or once none is left */
  onClose: () => void
}

/** What a check-out's line says: its title, its holder, and the computer that holds it */
function itemLine(each: Releasable): string {
  return each.device !== null
    ? t('admin.release.manyItemOn', { title: each.title, name: each.holder.name, device: each.device })
    : t('admin.release.manyItem', { title: each.title, name: each.holder.name })
}

/**
 * Release's question (spec 8.7, Stage 2 spec 7.10), a person's page's and Checked Out's: for one check-out, its title and
 * what's lost, naming the computer that holds it; for several, each by title, holder and computer, then what's lost. Each
 * goes through the public API's `DELETE /v1/documents/{n}/checkout`, as an administrator may, one after another; the
 * administrator's own, held on a computer, with that computer's id, as its holder must. Every one is tried: what was
 * released is said in a toast, and so is one no longer there to release (a `404`: its document deleted, or no longer
 * one the reader sees), and both leave the question; one refused stays in it with the refusal under it, so Release
 * tries only those again. The question closes once none is left.
 */
export function ReleaseDialog({ checkouts, onDone, onClose }: ReleaseDialogProps) {
  const api = useApi()
  const asked = useMe()
  const [left, setLeft] = useState<readonly Releasable[]>(checkouts)
  // Why each one left was refused, by doc #, from the last press
  const [refused, setRefused] = useState<ReadonlyMap<number, unknown>>(new Map())

  async function release(): Promise<void | 'keep'> {
    // The last press's reasons go while this one runs, so none sits under a row it may now release
    setRefused(new Map())
    const released: Releasable[] = []
    const gone: Releasable[] = []
    const failed = new Map<number, unknown>()
    // Who's releasing, asked for now if it hasn't come yet, as one's own on a computer needs it (`elsewhere`)
    const me = asked.data?.id ?? (await asked.refetch()).data?.id
    for (const one of left) {
      // One's own, held on a computer, is released only by naming that computer (`elsewhere`), as the route asks of its
      // holder; anyone else's an administrator releases as it is
      const elsewhere = one.holder.id === me && one.deviceId !== null ? { elsewhere: one.deviceId } : undefined
      try {
        await api.send('DELETE', apiPath`/v1/documents/${one.docNumber}/checkout`, undefined, elsewhere)
        released.push(one)
      } catch (failure) {
        if (failure instanceof ApiError && failure.status === 404) gone.push(one)
        else failed.set(one.docNumber, failure)
      }
    }
    if (released.length === 1) toast(t('admin.userCheckouts.released', { title: released[0]!.title }))
    else if (released.length > 1) toast(plural('admin.release.manyDone', released.length))
    for (const one of gone) toast(t('admin.release.gone', { title: one.title }))
    // Whatever happened, the lists may have changed: another administrator released one first
    onDone([...released, ...gone])
    if (failed.size === 0) return
    setLeft(left.filter((one) => failed.has(one.docNumber)))
    setRefused(failed)
    return 'keep'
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
        <>
          <p className={styles.line}>
            {one.device !== null ? t('admin.userCheckouts.releaseOn', { name: one.holder.name, computer: one.device }) : t('admin.userCheckouts.releaseLine', { name: one.holder.name })}
          </p>
          <Refusal failure={refused.get(one.docNumber)} />
        </>
      ) : (
        <>
          <ul aria-label={t('admin.release.manyList')} className={styles.line}>
            {left.map((each) => (
              <li key={each.docNumber}>
                {itemLine(each)}
                <Refusal failure={refused.get(each.docNumber)} />
              </li>
            ))}
          </ul>
          <p className={styles.line}>{t('admin.release.manyLine')}</p>
        </>
      )}
    </Confirm>
  )
}
