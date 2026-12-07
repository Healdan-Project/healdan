// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, useRef, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { ApiError, apiPath, type components } from '@healdan/api'
import { Button, Dialog, t, toast } from '@healdan/ui'
import { messageFor } from '../frame/errors'
import { keys, type LinksPage } from '../queries'
import { useApi } from '../services'
import styles from './details.module.css'

type S = components['schemas']

/**
 * Removes one of a document's links (user app gaps spec 6.2): `DELETE …/links/{id}`. Done, the row leaves the list at once
 * and a toast says so; done or refused, both documents' links are asked again, and their messages, as an email's reading
 * pane offers Save to Matter again for an attachment whose link has gone. A refusal is the caller's to show.
 */
export function useRemoveLink(docNumber: number) {
  const api = useApi()
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (link: S['LinkView']) => api.send<void>('DELETE', apiPath`/v1/documents/${docNumber}/links/${link.id}`),
    onSuccess: (_, link) => {
      queryClient.setQueryData<LinksPage>(keys.links(docNumber), (page) =>
        page ? { ...page, items: page.items.filter((one) => one.id !== link.id), total: page.total === null ? null : Math.max(0, page.total - 1) } : page,
      )
      toast(t('links.removed', { name: link.document.name }))
    },
    onSettled: (_, __, link) => {
      for (const n of [docNumber, link.document.docNumber]) {
        void queryClient.invalidateQueries({ queryKey: keys.links(n) })
        void queryClient.invalidateQueries({ queryKey: keys.messages(n) })
      }
    },
  })
}

export interface ConfirmRemoveLinkProps {
  /** The document whose Links section the row is in */
  document: S['DocumentView']
  link: S['LinkView']
  /** Closes the question, removed or not; `gone` says the link went, removed here or found already removed */
  onClose: (gone: boolean) => void
}

/**
 * The question before a link is removed (spec 6.3): **Remove this link?**, saying both documents stay. Remove Link is
 * pressed once: while its request is on its way it takes no press, and the question holds, Cancel greyed out and Esc
 * ignored, so what the server answers is seen. Done, it closes. A `404` says the link is gone, as someone else removed
 * it meanwhile: the question closes with a toast that says so, and the list is asked again, which no longer has it. A
 * refusal (`403`, `409`) shows the server's own sentence, anything else the catalogue's, and the question stays to try
 * again or cancel.
 */
export function ConfirmRemoveLink({ document, link, onClose }: ConfirmRemoveLinkProps) {
  const textId = useId()
  const remove = useRemoveLink(document.docNumber)
  const [refusal, setRefusal] = useState<string>()
  // The mutation's own pending state comes a render later, and a second press can come before it
  const sending = useRef(false)

  function confirm() {
    if (sending.current) return
    sending.current = true
    setRefusal(undefined)
    remove.mutate(link, {
      onSuccess: () => onClose(true),
      onError: (error) => {
        if (error instanceof ApiError && error.status === 404) {
          toast(t('links.gone'))
          onClose(true)
        } else setRefusal(error instanceof ApiError && [403, 409].includes(error.status) && error.detail ? error.detail : messageFor(error))
      },
      onSettled: () => {
        sending.current = false
      },
    })
  }

  return (
    <Dialog title={t('links.removeTitle')} aria-describedby={textId} isOpen onOpenChange={(open) => !open && !sending.current && onClose(false)}>
      {(close) => (
        <>
          <p id={textId} className={styles.questionText}>
            {t('links.removeLine', { name: document.name, other: link.document.name })}
          </p>
          {refusal && (
            <p role="alert" className={styles.questionRefusal}>
              {refusal}
            </p>
          )}
          <div className={styles.questionActions}>
            <Button variant="default" autoFocus isPending={remove.isPending} onPress={confirm}>
              {t('links.removeConfirm')}
            </Button>
            <Button isDisabled={remove.isPending} onPress={close}>
              {t('common.cancel')}
            </Button>
          </div>
        </>
      )}
    </Dialog>
  )
}
