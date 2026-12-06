// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useState } from 'react'
import { t } from '@healdan/ui'
import styles from './SignedOut.module.css'

/** Where the page asks for the server's secure address: `GET /v1/server`, a public route, the API client's base and all */
export const SERVER_INFO = '/api/v1/server'

/**
 * The server's secure address when it's one: an `https://` address, without a slash at its end, or null for anything else
 * (none, `http://`, not an address at all), which the page never offers
 */
export function secureAddressOf(value: unknown): string | null {
  if (typeof value !== 'string') return null
  try {
    if (new URL(value).protocol !== 'https:') return null
  } catch {
    return null
  }
  return value.replace(/\/+$/, '')
}

/**
 * This page's path as it goes after the secure address, which already ends with the install's path: once, not twice,
 * when Healdan is served under that same path here (`/healdan/app/doc/5` under `https://firm.example/healdan`)
 */
export function pathUnder(secure: string, pathname: string): string {
  const base = new URL(secure).pathname.replace(/\/+$/, '')
  return base !== '' && (pathname === base || pathname.startsWith(`${base}/`)) ? pathname.slice(base.length) : pathname
}

/**
 * Asks the server where its pages work (`ServerInfo.secureAddress`) with a plain fetch, as no session's call works at this
 * address and none is needed: undefined until it answers, then the address, or null when it has none or can't be asked.
 */
function useSecureAddress(): string | null | undefined {
  const [address, setAddress] = useState<string | null>()
  useEffect(() => {
    const asking = new AbortController()
    fetch(SERVER_INFO, { credentials: 'omit', headers: { Accept: 'application/json' }, signal: asking.signal })
      .then((response) => (response.ok ? (response.json() as Promise<{ secureAddress?: unknown }>) : undefined))
      .then(
        (info) => setAddress(secureAddressOf(info?.secureAddress)),
        () => {
          if (!asking.signal.aborted) setAddress(null)
        },
      )
    return () => asking.abort()
  }, [])
  return address
}

/**
 * What the app shows instead of itself at an address that isn't secure (R91), where browsers send no `Sec-Fetch-Site`
 * and the web session's route refuses every call: it says why it can't open here, and offers the same page at the
 * server's secure address, which it asks for first (#345). With none, it asks the person to get it from their
 * administrator. The Classic Interface, which works here, is a small link for administrators, as it will be theirs alone.
 * It's drawn before the app asks the server anything, and in the page's own colours.
 */
export function InsecureAddress() {
  const secure = useSecureAddress()
  const here = window.location
  const target = secure ? `${secure}${pathUnder(secure, here.pathname)}${here.search}${here.hash}` : undefined
  return (
    <main className={styles.panel}>
      <h1 className={styles.message}>{t('insecure.message')}</h1>
      <p className={styles.detail}>{t('insecure.detail')}</p>
      {secure === null && <p className={styles.detail}>{t('insecure.askAdmin')}</p>}
      {target && (
        <div className={styles.secure}>
          <a className={styles.signIn} href={target}>
            {t('insecure.open')}
          </a>
          <span className={styles.address}>{target}</span>
        </div>
      )}
      <a className={styles.quiet} href="/frontend.jsp">
        {t('insecure.classic')}
      </a>
    </main>
  )
}
