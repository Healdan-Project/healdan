// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useState } from 'react'
import { Band } from './frame/Band'
import { Split } from './frame/Split'
import { SignInForm } from './form/SignInForm'
import { Forgot } from './reset/Forgot'
import { NewPasswordFromLink } from './reset/NewPasswordFromLink'
import { useServerInfo } from './server'
import { t } from './strings'

/** The sentence for an M4 refusal's code (`?signin=<code>`); any code the page doesn't know says the provider's */
function providerMessage(code: string): string {
  switch (code) {
    case 'no-group':
      return t('signin.provider.no-group')
    case 'email-taken':
      return t('signin.provider.email-taken')
    case 'username-taken':
      return t('signin.provider.username-taken')
    case 'account':
      return t('signin.provider.account')
    case 'expired':
      return t('signin.provider.expired')
    default:
      return t('signin.provider.provider')
  }
}

/** The view an address names: /signin/forgot, /signin/new-password (the email's link), or the form for any other */
function viewOf(pathname: string): 'forgot' | 'link' | 'form' {
  const path = pathname.replace(/\/+$/, '')
  return path.endsWith('/signin/forgot') ? 'forgot' : path.endsWith('/signin/new-password') ? 'link' : 'form'
}

/**
 * The page: the view the address names, in the frame, with the server's word on restarting above it. Forgot Your
 * Password? followed from the form opens in the page, with the username typed so far; opened by its address it starts
 * empty.
 */
export function SignInPage() {
  const { info, failed } = useServerInfo()
  const [view, setView] = useState(() => viewOf(window.location.pathname))
  const [typed, setTyped] = useState('')
  // Back and Forward change the address without a page load: the view follows it
  useEffect(() => {
    const follow = () => setView(viewOf(window.location.pathname))
    window.addEventListener('popstate', follow)
    return () => window.removeEventListener('popstate', follow)
  }, [])
  const { search } = window.location
  const query = new URLSearchParams(search)
  const code = query.get('signin')
  const notice = code !== null ? { text: providerMessage(code), kind: 'bad' as const } : query.has('signed-out') ? { text: t('signin.signedOut'), kind: 'info' as const } : undefined
  const band = info?.restartNeeded ? t('signin.restart') : failed ? t('signin.unreachable') : undefined
  const ready = info !== undefined || failed
  return (
    <Split band={band && <Band>{band}</Band>}>
      {view === 'link' && <NewPasswordFromLink />}
      {view === 'forgot' && ready && <Forgot username={typed} offered={info?.forgotPassword === true} />}
      {view === 'form' && ready && (
        <SignInForm
          info={info}
          notice={notice}
          initialUsername={typed}
          onForgot={(username) => {
            window.history.pushState(null, '', '/signin/forgot')
            setTyped(username)
            setView('forgot')
          }}
        />
      )}
    </Split>
  )
}
