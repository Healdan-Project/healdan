// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { messageFor, mismatched, refusalOf, said, type PasswordRefusal } from '@healdan/shell'
import { Button, t as shared, TextField } from '@healdan/ui'
import { followLanding } from '../landing'
import styles from './Form.module.css'
import { Refusal } from './Refusal'

/**
 * The fields and the button both ways to a new password share (the forced change, spec 6.2, and the email's link, 6.3):
 * New Password, focused, and its confirmation, which must match before the button works. `send` makes the call and
 * answers the landing; on success the page goes there. The server's rules for a password are said under New Password, in
 * its words, with the focus there and what was typed kept; anything else is a line above. `onError` sees each failure
 * first and answers true when it dealt with it itself (the link's page, for a link that has expired). `children` go
 * below the button.
 */
export function NewPasswordForm({
  as,
  submit,
  send,
  onError,
  children,
}: {
  as: string
  submit: string
  send: (newPassword: string) => Promise<{ landing: string }>
  onError?: (error: unknown) => boolean
  children?: ReactNode
}) {
  const [next, setNext] = useState('')
  const [confirm, setConfirm] = useState('')
  const [pending, setPending] = useState(false)
  const [refusal, setRefusal] = useState<PasswordRefusal>()
  // Set with each refusal that names New Password, so the focus moves there once it's drawn with its sentences
  const [focusTo, setFocusTo] = useState<object>()
  const sending = useRef(false)
  const nextBox = useRef<HTMLInputElement>(null)
  const ready = next !== '' && confirm === next

  useEffect(() => {
    if (focusTo) nextBox.current?.focus()
  }, [focusTo])

  async function change(event: FormEvent) {
    event.preventDefault()
    if (!ready || sending.current) return
    sending.current = true
    setPending(true)
    setRefusal(undefined)
    try {
      const answer = await send(next)
      // The page is left, so it stays pending
      if (!followLanding(answer.landing)) throw new Error('The answer named no landing on this server')
    } catch (error) {
      sending.current = false
      setPending(false)
      if (onError?.(error)) return
      const found = refusalOf(error, messageFor)
      setRefusal(found)
      if (found.fields.newPassword) setFocusTo({})
    }
  }

  return (
    <form className={styles.form} onSubmit={(event) => void change(event)}>
      {refusal?.line && <Refusal>{refusal.line}</Refusal>}
      <div className={styles.as}>{as}</div>
      <TextField
        label={shared('password.new')}
        type="password"
        autoComplete="new-password"
        autoFocus
        value={next}
        error={said(refusal?.fields.newPassword)}
        inputRef={nextBox}
        onChange={(value) => {
          setNext(value)
          if (refusal?.fields.newPassword) setRefusal({ ...refusal, fields: { ...refusal.fields, newPassword: undefined } })
        }}
      />
      <TextField
        label={shared('password.confirm')}
        type="password"
        autoComplete="new-password"
        value={confirm}
        error={mismatched(next, confirm) ? shared('password.mismatch') : undefined}
        onChange={setConfirm}
      />
      <Button type="submit" variant="default" isDisabled={!ready} isPending={pending}>
        {submit}
      </Button>
      {children}
    </form>
  )
}
