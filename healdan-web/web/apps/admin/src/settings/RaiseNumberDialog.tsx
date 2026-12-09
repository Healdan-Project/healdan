// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, Dialog, formatCount, TextField, toast } from '@healdan/ui'
import { Refusal } from '../forms/Refusal'
import { t } from '../strings'
import { fieldSentences } from './checks'
import { settingsKeys } from './queries'
import formStyles from '../forms/Form.module.css'

type A = adminComponents['schemas']

/** The highest next document number the server takes */
export const MOST_DOCUMENT_NUMBER = 999_999_999_999

export interface RaiseNumberDialogProps {
  /** The number the next document gets now */
  current: number
  /** The dialog closes: Cancel, Esc, a click outside, or once raised. While the raise is on its way it can't be. */
  onClose: () => void
}

/**
 * Raise… (spec 7.3): a number above the next document number now, which says before the button that documents are
 * numbered from it and that it can't go down again; the button names the number it raises to. A number not above the
 * current one, or past the highest, is said before the button; the server's refusal of it (another raise or filing
 * meanwhile) beside the field. Once raised, Firm shows the new number and a toast says it.
 */
export function RaiseNumberDialog({ current, onClose }: RaiseNumberDialogProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const [typed, setTyped] = useState('')
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()

  const to = typed.trim() === '' ? NaN : Number(typed.trim())
  const problem =
    typed.trim() === ''
      ? undefined
      : !Number.isInteger(to) || to <= current
        ? t('admin.raiseNumber.notHigher', { number: formatCount(current) })
        : to > MOST_DOCUMENT_NUMBER
          ? t('admin.raiseNumber.tooHigh', { max: formatCount(MOST_DOCUMENT_NUMBER) })
          : undefined
  const sentences = fieldSentences(failure)
  const error = problem ?? sentences.get('to')
  const refusal = failure !== undefined && !sentences.has('to') ? failure : undefined
  const ready = Number.isInteger(to) && problem === undefined

  async function raise() {
    setBusy(true)
    setFailure(undefined)
    try {
      const raised = await api.send<A['NextDocumentNumber']>('POST', '/v1/admin/settings/firm/next-document-number', { to } satisfies A['NextDocumentNumberRaise'])
      await queryClient.cancelQueries({ queryKey: settingsKeys.firm, exact: true })
      queryClient.setQueryData<A['FirmSettings']>(settingsKeys.firm, (page) => (page === undefined ? page : { ...page, nextDocumentNumber: raised.nextDocumentNumber }))
      toast(t('admin.raiseNumber.done', { number: formatCount(raised.nextDocumentNumber) }))
      onClose()
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog title={t('admin.raiseNumber.title')} isOpen onOpenChange={(open) => !open && !busy && onClose()}>
      {(close) => (
        <form
          className={formStyles.form}
          onSubmit={(event) => {
            event.preventDefault()
            if (ready && !busy) void raise()
          }}
        >
          <p className={formStyles.note}>{t('admin.raiseNumber.now', { number: formatCount(current) })}</p>
          <TextField
            label={t('admin.raiseNumber.to')}
            autoFocus
            required
            inputMode="numeric"
            value={typed}
            error={error}
            onChange={(value) => {
              setTyped(value)
              setFailure(undefined)
            }}
          />
          <p className={formStyles.note}>{t('admin.raiseNumber.what')}</p>
          <Refusal failure={refusal} />
          <div className={formStyles.buttons}>
            <Button onPress={close} isDisabled={busy}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" variant="default" isDisabled={!ready} isPending={busy}>
              {ready ? t('admin.raiseNumber.raiseTo', { number: formatCount(to) }) : t('admin.raiseNumber.raise')}
            </Button>
          </div>
        </form>
      )}
    </Dialog>
  )
}
