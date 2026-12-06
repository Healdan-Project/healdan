// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useMutation, useQueryClient } from '@tanstack/react-query'
import { createContext, useContext, useState, type ReactNode } from 'react'
import type { components } from '@healdan/api'
import { plural, t, toast } from '@healdan/ui'
import { SignedInDevices } from '../devices/SignedInDevices'
import { Refusals, type RefusalsProps } from '../organising/Refusals'
import { focusLater, rowAfter, rowDrawn } from '../organising/rows'
import { keys, useMe } from '../queries'
import { useApi } from '../services'
import { eachDocument, refusalLines } from './batch'
import { holdState, release, RELEASE_KEY, type ReleaseBatch, type ReleaseTarget } from './checkout'
import { ConfirmRelease } from './ConfirmRelease'
import { ConfirmUnlock } from './ConfirmUnlock'
import { invalidateDocumentLists } from './refresh'

type DocumentView = components['schemas']['DocumentView']

export interface Releasing {
  /**
   * Releases the person's own check-outs after the warning (ConfirmRelease), always: that what another of their computers
   * holds hasn't sent to Healdan is lost (spec 5.3), and that changes to a copy from this web page that they haven't
   * checked in are lost (#345)
   */
  askRelease: (documents: DocumentView[]) => void
  /**
   * Takes locks off: at once when they're all the person's own, and after a question when an administrator unlocks any
   * that someone else locked
   */
  askUnlock: (documents: DocumentView[]) => void
}

const Context = createContext<Releasing | null>(null)

export function useReleasing(): Releasing {
  const releasing = useContext(Context)
  if (!releasing) throw new Error('useReleasing needs a ReleaseProvider')
  return releasing
}

/**
 * Every release of a check-out, from the toolbar, a row's menu and Check-Out Info alike (spec 5.3, 5.4): the warning, the
 * Signed-in Devices it opens over itself, and the dialog that says what was refused. Each document is its own call, so a
 * refusal leaves the others released; one another of the person's computers holds is sent with `elsewhere`, which the
 * warning stands for. Unlock, from More, a row's menu and Lock Info, is the same call for a lock, in its own words, and
 * an administrator's for someone else's lock asks first.
 */
export function ReleaseProvider({ children }: { children: ReactNode }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const me = useMe()
  const [asking, setAsking] = useState<ReleaseTarget[] | undefined>()
  const [unlocking, setUnlocking] = useState<ReleaseTarget[] | undefined>()
  const [showDevices, setShowDevices] = useState(false)
  const [refused, setRefused] = useState<Pick<RefusalsProps, 'title' | 'lines'> | undefined>()

  // Its variables name the documents it releases or unlocks, which every control that offers a change to one of them
  // watches (useHoldsBusy)
  const mutation = useMutation({
    mutationKey: RELEASE_KEY,
    mutationFn: async ({ targets, unlock }: ReleaseBatch) => {
      // Where the focus goes if the rows leave the list, as they do from Checked Out to Me: the dialog that had it is gone.
      // Only from a list that draws them: a release from Check-Out Info whose row isn't drawn leaves the focus alone.
      const rows = targets.map((one) => `d${one.docNumber}`)
      const fromList = rows.some(rowDrawn)
      const next = rowAfter(targets.map((one) => one.docNumber))
      const outcome = await eachDocument(targets, async (one) => {
        const updated = await release(api, one.docNumber, { elsewhere: one.elsewhere })
        queryClient.setQueryData(keys.document(one.docNumber), updated)
      })
      // Every list that shows a hold, whether it worked or not: a refusal usually means the hold isn't what the page showed.
      // Not waited for, so the controls aren't busy while every open list and tree answers, as after a check-out (useCheckout)
      const lists = invalidateDocumentLists(queryClient, [])
      if (outcome.done.length > 0) toast(plural(unlock ? 'unlocked' : 'released', outcome.done.length))
      if (outcome.refused.length > 0) setRefused({ title: t(unlock ? 'unlock.refusedTitle' : 'release.refusedTitle'), lines: refusalLines(outcome.refused, me.data?.id) })
      // Where they left the list, the focus goes to the row after them, as after a delete, once the lists have answered;
      // where they stay, it stays put
      if (outcome.done.length > 0 && fromList) void lists.then(() => focusLater(next, outcome.done.map((one) => `d${one.docNumber}`)))
    },
  })

  const value: Releasing = {
    askRelease: (documents) => {
      if (documents.length === 0) return
      // Decided once, here: the warning lists what this says another computer holds, under that computer, and only that
      // is sent with elsewhere, naming the computer, so a check-out that has moved on since stays where it is
      const targets = documents.map((document): ReleaseTarget => {
        const state = holdState(document.hold, me.data?.id)
        return { ...document, elsewhere: state.kind === 'yourDevice' ? state.hold.device?.id : undefined }
      })
      setAsking(targets)
    },
    askUnlock: (documents) => {
      if (documents.length === 0) return
      // A lock is held on no computer
      const targets = documents.map((document): ReleaseTarget => ({ ...document, elsewhere: undefined }))
      const mine = targets.every((one) => {
        const state = holdState(one.hold, me.data?.id)
        return state.kind === 'locked' && state.mine
      })
      if (mine) mutation.mutate({ targets, unlock: true })
      else setUnlocking(targets)
    },
  }

  return (
    <Context.Provider value={value}>
      {children}
      {asking && (
        <ConfirmRelease
          documents={asking}
          onCancel={() => setAsking(undefined)}
          onConfirm={() => {
            const targets = asking
            setAsking(undefined)
            mutation.mutate({ targets, unlock: false })
          }}
          onShowDevices={() => setShowDevices(true)}
        />
      )}
      {unlocking && (
        <ConfirmUnlock
          documents={unlocking}
          meId={me.data?.id}
          onCancel={() => setUnlocking(undefined)}
          onConfirm={() => {
            const targets = unlocking
            setUnlocking(undefined)
            mutation.mutate({ targets, unlock: true })
          }}
        />
      )}
      {/* Over the warning, which is still there once it's closed */}
      {showDevices && <SignedInDevices onClose={() => setShowDevices(false)} />}
      {refused && <Refusals title={refused.title} lines={refused.lines} onClose={() => setRefused(undefined)} />}
    </Context.Provider>
  )
}
