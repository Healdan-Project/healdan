// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef, useState, type FormEvent } from 'react'
import { createApi } from '@healdan/api'
import { messageFor, mismatched, refusalOf, said, type PasswordRefusal } from '@healdan/shell'
import { Button, t as shared, TextField } from '@healdan/ui'
import { followLanding } from '../landing'
import { t } from '../strings'
import styles from './Form.module.css'
import { Refusal } from './Refusal'

/**
 * Choose a New Password (spec 6.2): where a sign-in with the right password that has to change goes. The new password
 * and its confirmation go with the current one and the username to `POST /v1/session/password`, which changes it and
 * signs the person in. The server's rules for a new password are said under New Password, in its words, with the focus
 * there and what was typed kept; anything else (a block after too many wrong passwords) is a line above. The current
 * password lives only in the props the form passes down: never in storage or the address, and Cancel drops it.
 */
export function NewPasswordStep({ username, currentPassword, onCancel }: { username: string; currentPassword: string; onCancel: () => void }) {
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
      const body = { username, currentPassword, newPassword: next }
      const answer = await createApi().send<{ landing: string }>('POST', '/v1/session/password', body)
      // The page is left, so it stays pending
      if (!followLanding(answer.landing)) throw new Error('The answer named no landing on this server')
    } catch (error) {
      sending.current = false
      setPending(false)
      const found = refusalOf(error, messageFor)
      setRefusal(found)
      if (found.fields.newPassword) setFocusTo({})
    }
  }

  return (
    <>
      <h1 className={styles.title}>{t('signin.change.title')}</h1>
      <p className={styles.lead}>{t('signin.change.lead')}</p>
      <form className={styles.form} onSubmit={(event) => void change(event)}>
        {refusal?.line && <Refusal>{refusal.line}</Refusal>}
        <div className={styles.as}>{t('signin.change.as', { username })}</div>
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
          {t('signin.change.submit')}
        </Button>
        <a
          className={styles.link}
          href="#cancel"
          onClick={(event) => {
            event.preventDefault()
            onCancel()
          }}
        >
          {t('signin.change.cancel')}
        </a>
      </form>
    </>
  )
}
