// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useRef } from 'react'
import type { components } from '@healdan/api'
import { Button, t } from '@healdan/ui'
import { checkInAccept } from './checkout'
import { useReleasing } from './ReleaseProvider'
import { useCheckout } from './useCheckout'
import styles from './actions.module.css'

/**
 * The details panel's buttons for a hold, under its Check-Out Info (`details/HoldInfo`), labelled, as they say what they
 * do to it (web polish spec 5.2): Check In and Release for the person's own check-out from the web page; Release… for
 * theirs on a computer, which warns that changes there that haven't reached Healdan are lost (ReleaseProvider). A free
 * document's Check Out is an icon in the header's group; someone else's check-out and a lock have none, as the web page
 * never takes a check-out over (R14). While one runs they're pending, not disabled, so the focus stays on the one pressed.
 */
export function CheckoutControls({ document }: { document: components['schemas']['DocumentView'] }) {
  const checkout = useCheckout(document)
  const releasing = useReleasing()
  const picker = useRef<HTMLInputElement>(null)
  return (
    <>
      <div className={styles.holdActions}>
        {checkout.state.kind === 'yours' && (
          <>
            <Button isPending={checkout.busy} onPress={() => picker.current?.click()}>
              {t('checkout.checkIn')}
            </Button>
            <Button isPending={checkout.busy} onPress={() => releasing.askRelease([document])}>
              {t('checkout.release')}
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
        {checkout.state.kind === 'yourDevice' && (
          <Button isPending={checkout.busy} onPress={() => releasing.askRelease([document])}>
            {t('checkout.releaseAsk')}
          </Button>
        )}
      </div>
    </>
  )
}
