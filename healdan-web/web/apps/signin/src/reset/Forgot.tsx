// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useRef, useState, type FormEvent } from 'react'
import { ApiError, createApi } from '@healdan/api'
import { messageFor } from '@healdan/shell'
import { Button, TextField } from '@healdan/ui'
import styles from '../form/Form.module.css'
import { Refusal } from '../form/Refusal'
import { t } from '../strings'

/**
 * Forgot Your Password? (spec 6.3, steps 1 and 2): a username, and one answer whatever the server says of it, so the page
 * tells nothing of which usernames are accounts. `username` is what the form had; `offered` is the server's word on
 * whether a link can be sent at all. Only a failure to reach the server adds the shared problem line, which says nothing
 * of the account.
 */
export function Forgot({ username: typed, offered }: { username: string; offered: boolean }) {
  const [username, setUsername] = useState(typed)
  const [sent, setSent] = useState<string>()
  const [problem, setProblem] = useState<string>()
  const [pending, setPending] = useState(false)
  const sending = useRef(false)
  const asked = username.trim()

  async function ask(event: FormEvent) {
    event.preventDefault()
    if (asked === '' || sending.current) return
    sending.current = true
    setPending(true)
    try {
      await createApi().send('POST', '/v1/password-reset', { username: asked })
    } catch (error) {
      // An answer from the server, whatever it is, is the same Check Your Email; only not reaching it is worth a line
      if (!(error instanceof ApiError)) setProblem(messageFor(error))
    }
    setSent(asked)
  }

  const back = (
    <a className={styles.link} href="/signin/">
      {t('signin.forgot.back')}
    </a>
  )

  if (!offered) {
    return (
      <>
        <h1 className={styles.title}>{t('signin.forgot.title')}</h1>
        <p className={styles.lead}>{t('signin.forgot.notOffered')}</p>
        {back}
      </>
    )
  }

  if (sent !== undefined) {
    return (
      <>
        <h1 className={styles.title}>{t('signin.forgot.sentTitle')}</h1>
        {problem && <Refusal>{problem}</Refusal>}
        <p className={styles.lead}>{t('signin.forgot.sent', { username: sent })}</p>
        <p className={styles.lead}>{t('signin.forgot.unchanged')}</p>
        {back}
      </>
    )
  }

  return (
    <>
      <h1 className={styles.title}>{t('signin.forgot.title')}</h1>
      <p className={styles.lead}>{t('signin.forgot.lead')}</p>
      <form className={styles.form} onSubmit={(event) => void ask(event)}>
        <TextField label={t('signin.username')} value={username} onChange={setUsername} autoComplete="username" autoFocus />
        <Button type="submit" variant="default" isDisabled={asked === ''} isPending={pending}>
          {t('signin.forgot.send')}
        </Button>
        {back}
      </form>
    </>
  )
}
