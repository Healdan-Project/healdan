// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef, useState } from 'react'
import { ApiError, createApi } from '@healdan/api'
import styles from '../form/Form.module.css'
import { NewPasswordForm } from '../form/NewPasswordForm'
import { t } from '../strings'
import { LinkExpired } from './LinkExpired'

const HERE = '/signin/new-password'

type Link = { state: 'checking' } | { state: 'expired' } | { state: 'ready'; username: string }

/**
 * Choose a New Password, from the email's link (spec 6.3, step 4, and 9.2): the address is `/signin/new-password#<token>`.
 * The token is taken out of the address before the server is asked anything, so it stays in no history entry, and kept
 * only here, in memory. `check` says whose password it is without changing anything; `complete` sets it and signs the
 * person in. A link used, late or missing is This Link Has Expired, found at either call.
 */
export function NewPasswordFromLink() {
  // The token, read from the address as this draws: a read only, so drawing twice (strict mode) finds it both times
  const [token] = useState(() => window.location.hash.replace(/^#/, ''))
  const started = useRef(false)
  const [link, setLink] = useState<Link>(token === '' ? { state: 'expired' } : { state: 'checking' })

  useEffect(() => {
    // Once, though development's strict mode runs this twice
    if (started.current) return
    started.current = true
    window.history.replaceState(null, '', HERE)
    if (token === '') return
    createApi()
      .send<{ username: string }>('POST', '/v1/password-reset/check', { token })
      .then(
        (answer) => setLink({ state: 'ready', username: answer.username }),
        () => setLink({ state: 'expired' }),
      )
  }, [token])

  if (link.state === 'checking') return null
  if (link.state === 'expired') return <LinkExpired />
  return (
    <>
      <h1 className={styles.title}>{t('signin.change.title')}</h1>
      <p className={styles.lead}>{t('signin.link.lead')}</p>
      <NewPasswordForm
        as={t('signin.link.for', { username: link.username })}
        submit={t('signin.change.submit')}
        send={(newPassword) => createApi().send<{ landing: string }>('POST', '/v1/password-reset/complete', { token, newPassword })}
        onError={(error) => {
          if (!(error instanceof ApiError) || error.code !== 'link-expired') return false
          setLink({ state: 'expired' })
          return true
        }}
      >
        <a className={styles.link} href="/signin/">
          {t('signin.forgot.back')}
        </a>
      </NewPasswordForm>
    </>
  )
}
