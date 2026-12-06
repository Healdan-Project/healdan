// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Band } from './frame/Band'
import { Split } from './frame/Split'
import { SignInForm } from './form/SignInForm'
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

/**
 * The page: the view the address names (/signin/forgot and /signin/new-password come with their own tasks; every other
 * address is the form), in the frame, with the server's word on restarting above it.
 */
export function SignInPage() {
  const { info, failed } = useServerInfo()
  const { search } = window.location
  const query = new URLSearchParams(search)
  const code = query.get('signin')
  const notice = code !== null ? { text: providerMessage(code), kind: 'bad' as const } : query.has('signed-out') ? { text: t('signin.signedOut'), kind: 'info' as const } : undefined
  const band = info?.restartNeeded ? t('signin.restart') : failed ? t('signin.unreachable') : undefined
  return (
    <Split band={band && <Band>{band}</Band>}>
      {(info !== undefined || failed) && <SignInForm info={info} notice={notice} />}
    </Split>
  )
}
