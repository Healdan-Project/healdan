// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import type { components } from '@healdan/api'
import { Button, Dialog, t, TextField, toast } from '@healdan/ui'
import { shellKeys } from '../queries'
import { useApi } from '../services'
import { useMessageFor } from './messages'
import { FIELDS, mismatched, refusalOf, said, type Field, type PasswordRefusal } from './passwordRefusals'
import styles from './ChangePassword.module.css'

export interface ChangePasswordProps {
  onClose: () => void
  /** After the change, for what the app shows of the person's devices, which the change signed out */
  onChanged?: () => void
}

/**
 * Change Password (#345), from the person menu of either app, for an account whose password is Healdan's own
 * (`hasPassword`): `POST /v1/me/password` with the current password and the new one, from the web session only. Change
 * Password is greyed out until all three fields are filled and the new password and Confirm match, and a mismatch is said
 * under Confirm. The firm's rules aren't listed first: the server says which a new password breaks, in its words, under the
 * field, with the focus moved there and what was typed kept; any other refusal, such as the sign-in block after too many
 * wrong passwords (`429`), is a line at the top. While it's on its way the dialog holds (Cancel greyed out, Esc and a click
 * outside ignored), as the server may change it anyway. Once changed it closes with a toast: every device token was
 * revoked, so the devices the person sees are asked for again, and this window stays signed in.
 */
export function ChangePassword({ onClose, onChanged }: ChangePasswordProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const messageFor = useMessageFor()
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [confirm, setConfirm] = useState('')
  const [busy, setBusy] = useState(false)
  const [refusal, setRefusal] = useState<PasswordRefusal>()
  // Set with each refusal that names a field, so the focus moves to it once it's drawn with its sentences
  const [focusTo, setFocusTo] = useState<{ field: Field }>()
  const currentBox = useRef<HTMLInputElement>(null)
  const newBox = useRef<HTMLInputElement>(null)

  useEffect(() => {
    if (focusTo) (focusTo.field === 'currentPassword' ? currentBox : newBox).current?.focus()
  }, [focusTo, currentBox, newBox])

  const ready = current !== '' && next !== '' && confirm === next

  async function change() {
    setBusy(true)
    setRefusal(undefined)
    try {
      await api.send('POST', '/v1/me/password', { currentPassword: current, newPassword: next } satisfies components['schemas']['PasswordChange'])
      // Every device token was revoked
      void queryClient.invalidateQueries({ queryKey: shellKeys.devices })
      onChanged?.()
      toast(t('password.changed'))
      // Not through the dialog's own close, which is held while busy
      onClose()
    } catch (error) {
      const found = refusalOf(error, messageFor)
      setRefusal(found)
      const field = FIELDS.find((one) => found.fields[one] !== undefined)
      if (field) setFocusTo({ field })
    } finally {
      setBusy(false)
    }
  }

  /** A field's change takes its own refusal away; the line at the top stays until the next try */
  function edited(field: Field | undefined, set: (value: string) => void) {
    return (value: string) => {
      set(value)
      if (field && refusal?.fields[field]) setRefusal({ ...refusal, fields: { ...refusal.fields, [field]: undefined } })
    }
  }

  return (
    <Dialog title={t('password.title')} isOpen onOpenChange={(open) => !open && !busy && onClose()}>
      {(close) => (
        <form
          className={styles.form}
          onSubmit={(event) => {
            event.preventDefault()
            if (ready && !busy) void change()
          }}
        >
          {refusal?.line && (
            <p className={styles.refusal} role="alert">
              {refusal.line}
            </p>
          )}
          <TextField
            label={t('password.current')}
            type="password"
            autoComplete="current-password"
            autoFocus
            value={current}
            error={said(refusal?.fields.currentPassword)}
            inputRef={currentBox}
            onChange={edited('currentPassword', setCurrent)}
          />
          <TextField
            label={t('password.new')}
            type="password"
            autoComplete="new-password"
            value={next}
            error={said(refusal?.fields.newPassword)}
            inputRef={newBox}
            onChange={edited('newPassword', setNext)}
          />
          <TextField
            label={t('password.confirm')}
            type="password"
            autoComplete="new-password"
            value={confirm}
            error={mismatched(next, confirm) ? t('password.mismatch') : undefined}
            onChange={edited(undefined, setConfirm)}
          />
          <p className={styles.note}>{t('password.note')}</p>
          <div className={styles.buttons}>
            <Button onPress={close} isDisabled={busy}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" variant="default" isDisabled={!ready} isPending={busy}>
              {t('password.change')}
            </Button>
          </div>
        </form>
      )}
    </Dialog>
  )
}
