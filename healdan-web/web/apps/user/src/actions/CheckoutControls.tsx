// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useRef } from 'react'
import type { components } from '@healdan/api'
import { Button, t } from '@healdan/ui'
import { useMe } from '../queries'
import { checkInAccept, holdState, mayUnlock } from './checkout'
import { useReleasing } from './ReleaseProvider'
import { useCheckout, useHoldsBusy } from './useCheckout'
import styles from './actions.module.css'

type DocumentView = components['schemas']['DocumentView']

/**
 * Check-Out Info's buttons, inside its card (`details/HoldInfo`), as they act on what the card shows, labelled, as they
 * say what they do to it (web polish spec 5.2): Check In and Release… for the person's own check-out from the web page;
 * Release… alone for theirs on a computer. Every Release… warns first that what wasn't saved back to Healdan is lost
 * (ReleaseProvider, #345). A free document's Check Out is an icon in the header's group; someone else's check-out has none,
 * as the web page never takes a check-out over (R14). While one runs they're pending, not disabled, so the focus stays on
 * the one pressed.
 */
export function CheckoutControls({ document }: { document: DocumentView }) {
  const checkout = useCheckout(document)
  const releasing = useReleasing()
  const picker = useRef<HTMLInputElement>(null)
  const kind = checkout.state.kind
  if (kind !== 'yours' && kind !== 'yourDevice') return null
  return (
    <div className={styles.cardActions}>
      {kind === 'yours' && (
        <>
          <Button isPending={checkout.busy} onPress={() => picker.current?.click()}>
            {t('checkout.checkIn')}
          </Button>
          <input
            ref={picker}
            type="file"
            hidden
            accept={checkInAccept(document.name)}
            aria-label={t('checkout.file')}
            onChange={(event) => {
              const file = event.target.files?.[0]
              event.target.value = ''
              if (file) void checkout.checkIn(file)
            }}
          />
        </>
      )}
      <Button isPending={checkout.busy} onPress={() => releasing.askRelease([document])}>
        {t('checkout.release')}
      </Button>
    </div>
  )
}

/**
 * Lock Info's button, inside its card, as it acts on what the card shows: Unlock for the person's own lock, at once, and
 * Unlock… for an administrator's of someone else's, which asks first (ReleaseProvider). Anyone else has none, as the
 * server would refuse them (`409 locked`). Pending while it runs, as Release… is.
 */
export function UnlockControls({ document }: { document: DocumentView }) {
  const me = useMe()
  const releasing = useReleasing()
  const busy = useHoldsBusy([document.docNumber])
  const state = holdState(document.hold, me.data?.id)
  if (state.kind !== 'locked' || !mayUnlock(state, me.data?.admin)) return null
  return (
    <div className={styles.cardActions}>
      <Button isPending={busy} onPress={() => releasing.askUnlock([document])}>
        {state.mine ? t('unlock.button') : t('unlock.ask')}
      </Button>
    </div>
  )
}
