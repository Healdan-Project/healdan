// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient, type QueryClient } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, Dialog, toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { personChanged } from '../people/queries'
import { PasswordText } from '../people/TemporaryPassword'
import { plural, t } from '../strings'
import formStyles from '../forms/Form.module.css'
import { signInChanged } from './queries'
import { providerName } from './text'
import styles from './SignIn.module.css'

type A = adminComponents['schemas']

/**
 * The person Unlink names: their user id and name, and, where the page knows them, as a person's page does, their email
 * address and how many devices they use, which the question then says
 */
export interface UnlinkPerson {
  id: number
  name: string
  email?: string | null
  devices?: number
}

export interface UnlinkDialogProps {
  person: UnlinkPerson
  /** The provider they're linked to, as a person's page names it, or a provider's page */
  provider: A['ProviderBrief']
  /** The dialog closes: Cancel, Esc, a click outside, or once unlinked (after Done, when a password was shown). The caller stops drawing it. */
  onDone: () => void
}

/** After an unlink: the person's page, the lists and their devices, and the provider's page, list and linked people */
export function unlinked(queryClient: QueryClient, ids: number[]): void {
  for (const id of ids) personChanged(queryClient, id, { devices: true })
  signInChanged(queryClient)
}

/**
 * Unlink (spec 7.2), on a provider's Linked People and a person's page: asks first, naming the person and the provider,
 * and says what happens (they sign in with a password from now on, a temporary password is emailed to their address,
 * the devices they use are signed out and their API keys removed, and their documents and groups stay). Where the email
 * couldn't be sent, the temporary password is shown once, as Reset Password shows one, in a dialog only Done closes; it
 * lives only in this dialog's state. A refusal stays in the question, in the rule's words or the catalogue's.
 */
export function UnlinkDialog({ person, provider, onDone }: UnlinkDialogProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const [password, setPassword] = useState<string>()
  // Set as the answer comes, before the question closes: a password to show keeps the dialog for it
  const showing = useRef(false)
  const name = providerName(provider.label)
  const email = person.email ?? t('admin.unlink.theirAddress')
  const devices = person.devices === undefined || person.devices === 0 ? t('admin.unlink.theirDevices') : plural('admin.unlink.devices', person.devices)

  async function unlink() {
    const answer = await api.send<A['UnlinkedPerson']>('POST', apiPath`/v1/admin/users/${person.id}/unlink`)
    unlinked(queryClient, [person.id])
    if (answer.temporaryPassword === null) toast(t('admin.unlink.emailed', { name: person.name }))
    else {
      showing.current = true
      setPassword(answer.temporaryPassword)
    }
  }

  if (password !== undefined) {
    return (
      // The password goes with the dialog, which only Done closes: Esc and a click outside do nothing, as this is its only showing
      <Dialog title={t('admin.unlink.shownTitle', { name: person.name })} isOpen onOpenChange={() => undefined}>
        <div className={formStyles.form}>
          <p className={styles.line}>{t('admin.unlink.notEmailed', { name: person.name })}</p>
          <PasswordText password={password} />
          <p className={styles.note}>{t('admin.password.onlyHere')}</p>
          <div className={formStyles.buttons}>
            <Button variant="default" onPress={onDone}>
              {t('admin.password.done')}
            </Button>
          </div>
        </div>
      </Dialog>
    )
  }

  return (
    <Confirm
      title={t('admin.unlink.title', { name: person.name, provider: name })}
      confirm={t('admin.unlink.confirm')}
      run={unlink}
      // Once a password is to be shown, the question gives way to it, and Done closes that instead
      onClose={() => {
        if (!showing.current) onDone()
      }}
    >
      <p className={styles.line}>{t('admin.unlink.password', { name: person.name })}</p>
      <p className={styles.line}>{t('admin.unlink.what', { email, devices })}</p>
      <p className={styles.line}>{t('admin.unlink.shownOnce')}</p>
    </Confirm>
  )
}

/**
 * Unlink Everyone (spec 7.2), on a provider's Linked People: asks first, saying how many people, then unlinks each, as
 * Unlink does. Afterwards it lists anyone whose temporary password had to be shown, each once, in a dialog only Done
 * closes, and how many were emailed theirs; with none shown, it says so in a toast.
 */
export function UnlinkEveryoneDialog({ provider, linked, onDone }: { provider: A['ProviderBrief']; linked: number; onDone: () => void }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const [shown, setShown] = useState<A['UnlinkedPerson'][]>()
  const [emailed, setEmailed] = useState(0)
  const showing = useRef(false)
  const name = providerName(provider.label)

  async function unlinkAll() {
    const answer = await api.send<A['UnlinkedEveryone']>('POST', apiPath`/v1/admin/sign-in/providers/${provider.id}/unlink-all`)
    unlinked(
      queryClient,
      answer.unlinked.map((one) => one.userId),
    )
    const withPassword = answer.unlinked.filter((one) => one.temporaryPassword !== null)
    if (answer.unlinked.length === 0) toast(t('admin.unlinkAll.nobody', { provider: name }))
    else if (withPassword.length === 0) toast(plural('admin.unlinkAll.done', answer.unlinked.length))
    else {
      showing.current = true
      setEmailed(answer.unlinked.length - withPassword.length)
      setShown(withPassword)
    }
  }

  if (shown !== undefined) {
    return (
      <Dialog title={t('admin.unlinkAll.shownTitle', { provider: name })} isOpen onOpenChange={() => undefined}>
        <div className={formStyles.form}>
          <p className={styles.line}>{plural('admin.unlinkAll.shown', shown.length)}</p>
          <ul className={styles.passwords}>
            {shown.map((one, index) => (
              <li key={one.userId}>
                <p className={styles.line}>{one.name}</p>
                <PasswordText password={one.temporaryPassword ?? ''} label={t('admin.unlinkAll.passwordOf', { name: one.name })} autoFocus={index === 0} />
              </li>
            ))}
          </ul>
          {emailed > 0 && <p className={styles.line}>{plural('admin.unlinkAll.emailed', emailed)}</p>}
          <p className={styles.note}>{t('admin.password.onlyHere')}</p>
          <div className={formStyles.buttons}>
            <Button variant="default" onPress={onDone}>
              {t('admin.password.done')}
            </Button>
          </div>
        </div>
      </Dialog>
    )
  }

  return (
    <Confirm
      title={t('admin.unlinkAll.title', { provider: name })}
      confirm={t('admin.unlinkAll.confirm')}
      run={unlinkAll}
      onClose={() => {
        if (!showing.current) onDone()
      }}
    >
      <p className={styles.line}>{plural('admin.unlinkAll.line', linked)}</p>
      <p className={styles.line}>{t('admin.unlinkAll.what')}</p>
    </Confirm>
  )
}
