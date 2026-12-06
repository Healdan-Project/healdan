// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef, useState, type FormEvent } from 'react'
import { ApiError, createApi } from '@healdan/api'
import { messageFor } from '@healdan/shell'
import { Button, IconButton, TextField } from '@healdan/ui'
import { followLanding } from '../landing'
import { t } from '../strings'
import type { ServerInfo } from '../server'
import styles from './Form.module.css'
import { Providers } from './Providers'
import { NewPasswordStep } from './NewPasswordStep'
import { Refusal } from './Refusal'

/** The refusals whose own sentence the page says: the server words each one for a person */
const SAID_BY_SERVER = new Set(['sign-in-failed', 'account-refused', 'too-many-attempts'])

/** Where a sign-in goes next: the path the server names under the install's context path */
interface SignedIn {
  landing: string
}

/**
 * The form (spec 5, 6.1): Username and Password, the Sign In button and Forgot Your Password? when the server offers it.
 * With a sign-in provider on, the buttons come first and the form folds behind the link the server labels. The focus
 * starts in Username, or in Password when the username is kept (Back from Forgot Your Password?, Cancel in the forced
 * change). A refusal goes above it, the username stays, and the password empties and takes the focus. `notice` is what
 * the address says (a provider's refusal, You've signed out), above the buttons; `info` is undefined while the server
 * hasn't answered.
 */
export function SignInForm({
  info,
  notice,
  onForgot,
  initialUsername = '',
}: {
  info: ServerInfo | undefined
  notice?: { text: string; kind: 'bad' | 'info' }
  /** Called with the username typed so far when Forgot Your Password? is followed; without it the link is a plain one */
  onForgot?: (username: string) => void
  /** What was typed before Forgot Your Password? was followed, when the person comes back */
  initialUsername?: string
}) {
  const providers = info?.providers ?? []
  const [folded, setFolded] = useState(providers.length > 0)
  const [username, setUsername] = useState(initialUsername)
  const [password, setPassword] = useState('')
  const [shown, setShown] = useState(false)
  const [pending, setPending] = useState(false)
  const [refusal, setRefusal] = useState<{ text: string } | undefined>()
  // The password a sign-in was refused for having to change: held in memory only, for the step, and dropped with it
  const [mustChange, setMustChange] = useState<string | undefined>()
  // Set at once, where state would show only after the next draw: a second Enter in between must send nothing
  const sending = useRef(false)
  const passwordBox = useRef<HTMLInputElement>(null)

  // Providers arrive with the server's answer, after the form first draws
  const [seenProviders, setSeenProviders] = useState(providers.length > 0)
  if (!seenProviders && providers.length > 0) {
    setSeenProviders(true)
    setFolded(true)
  }

  // After a refusal the password is empty and has the focus
  useEffect(() => {
    if (refusal) passwordBox.current?.focus()
  }, [refusal])

  async function signIn(event: FormEvent) {
    event.preventDefault()
    if (sending.current) return
    sending.current = true
    setPending(true)
    try {
      const answer = await createApi().send<SignedIn>('POST', '/v1/session', { username, password })
      // The page is left, so it stays pending
      if (!followLanding(answer.landing)) throw new Error('The answer named no landing on this server')
    } catch (error) {
      sending.current = false
      setPending(false)
      if (error instanceof ApiError && error.code === 'password-must-change') {
        setRefusal(undefined)
        setMustChange(password)
        setPassword('')
        return
      }
      setPassword('')
      setRefusal({ text: error instanceof ApiError && SAID_BY_SERVER.has(error.code) && error.detail !== '' ? error.detail : messageFor(error) })
    }
  }

  if (mustChange !== undefined) return <NewPasswordStep username={username} currentPassword={mustChange} onCancel={() => setMustChange(undefined)} />

  return (
    <>
      <h1 className={styles.title}>{t('signin.title')}</h1>
      {notice && <Refusal kind={notice.kind}>{notice.text}</Refusal>}
      {providers.length > 0 && <Providers providers={providers} />}
      {folded ? (
        <a
          className={styles.link}
          href="#password"
          onClick={(event) => {
            event.preventDefault()
            setFolded(false)
          }}
        >
          {info?.passwordLabel || t('signin.withPassword')}
        </a>
      ) : (
        <form className={styles.form} onSubmit={(event) => void signIn(event)}>
          {refusal && <Refusal>{refusal.text}</Refusal>}
          {/* The focus starts in Username, or in Password when the username is kept; read as the form appears only */}
          <TextField label={t('signin.username')} value={username} onChange={setUsername} autoComplete="username" autoFocus={username === ''} />
          <div className={styles.secret}>
            <TextField
              label={t('signin.password')}
              value={password}
              onChange={setPassword}
              type={shown ? 'text' : 'password'}
              autoComplete="current-password"
              autoFocus={username !== ''}
              inputRef={passwordBox}
            />
            <div className={styles.eye}>
              <IconButton
                variant="quiet"
                icon={shown ? 'eyeOff' : 'eye'}
                label={shown ? t('signin.hidePassword') : t('signin.showPassword')}
                onPress={() => setShown(!shown)}
              />
            </div>
          </div>
          <Button type="submit" variant="default" isPending={pending}>
            {t('signin.submit')}
          </Button>
          {info?.forgotPassword && (
            <a
              className={styles.link}
              href="/signin/forgot"
              onClick={(event) => {
                if (!onForgot || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
                event.preventDefault()
                onForgot(username)
              }}
            >
              {t('signin.forgot')}
            </a>
          )}
        </form>
      )}
    </>
  )
}
