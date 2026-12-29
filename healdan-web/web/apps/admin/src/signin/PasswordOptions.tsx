// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { useId, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, CheckField, IconButton, Note, SectionHeading, TextField, toast } from '@healdan/ui'
import { routes } from '../addresses'
import { Problems } from '../forms/Problems'
import { Refusal } from '../forms/Refusal'
import { PersonPicker } from '../pickers/PersonPicker'
import { t } from '../strings'
import { useEditState } from '../workspace/edits'
import { signInKeys } from './queries'
import styles from './SignIn.module.css'

type A = adminComponents['schemas']

/** The longest words the password link may have (SignInProviders) */
const LABEL_MAX = 60

const sameRecipients = (one: readonly string[], other: readonly string[]) => one.length === other.length && one.every((name, index) => name === other[index])

/**
 * The two small forms under the providers (spec 7.1), with one Save: the words of the sign-in page's link to sign in with a
 * password, and the email sent when `admin` signs in with its password, on or off, and who gets it, each added from a
 * search for people and each removed. The alert's form says when outgoing email isn't set up, with the way to Email
 * (spec 7.1). What the server would
 * refuse is said before Save, which is greyed until something changed and nothing's wrong; Discard Changes puts back what
 * the server has. It tells the page where it stands (useEditState), so leaving the page over a change asks first.
 */
export function PasswordOptions({ screen }: { screen: A['SignInScreen'] }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const headingId = useId()
  const toId = useId()
  const stored = screen.options
  // What's changed, by the field; what isn't is the server's
  const [typed, setTyped] = useState<Partial<A['SignInOptions']>>({})
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()
  // A new picker after each pick, so its box is empty for the next
  const [picks, setPicks] = useState(0)
  const options: A['SignInOptions'] = { ...stored, ...typed }
  const dirty = options.passwordLabel !== stored.passwordLabel || options.adminAlert !== stored.adminAlert || !sameRecipients(options.recipients, stored.recipients)
  useEditState('options', dirty, busy)

  const label = options.passwordLabel.trim()
  const problems = [
    ...(label === '' ? [t('admin.signIn.options.labelEmpty')] : label.length > LABEL_MAX ? [t('admin.signIn.options.labelLong', { max: LABEL_MAX })] : []),
    ...(options.adminAlert && options.recipients.length === 0 ? [t('admin.signIn.options.noRecipient')] : []),
  ]
  const ready = dirty && problems.length === 0

  function change(next: Partial<A['SignInOptions']>) {
    setTyped((before) => ({ ...before, ...next }))
    setFailure(undefined)
  }

  async function save() {
    setBusy(true)
    setFailure(undefined)
    try {
      const saved = await api.send<A['SignInScreen']>('PUT', '/v1/admin/sign-in/options', { passwordLabel: label, adminAlert: options.adminAlert, recipients: options.recipients } satisfies A['SignInOptionsChange'])
      await queryClient.cancelQueries({ queryKey: signInKeys.all, exact: true })
      // The answer is the screen as saved, and nothing else shows the options
      queryClient.setQueryData(signInKeys.all, saved)
      setTyped({})
      toast(t('admin.signIn.options.saved'))
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  return (
    <section aria-labelledby={headingId} className={styles.section}>
      <SectionHeading id={headingId}>{t('admin.signIn.password.title')}</SectionHeading>
      <form
        onSubmit={(event) => {
          event.preventDefault()
          if (ready && !busy) void save()
        }}
      >
        {/* Held while the save is on its way, so nothing changed meanwhile is dropped under its Saved */}
        <fieldset disabled={busy} className={styles.hold}>
          <TextField
            label={t('admin.signIn.password.label')}
            required
            value={options.passwordLabel}
            onChange={(passwordLabel) => change({ passwordLabel })}
            description={t('admin.signIn.password.labelNote')}
          />
          <CheckField label={t('admin.signIn.alert.label')} description={t('admin.signIn.alert.note')} checked={options.adminAlert} onChange={(adminAlert) => change({ adminAlert })} />
          {!screen.outgoingEmail && (
            <Note>
              {t('admin.signIn.alert.noEmail')}{' '}
              <Link to={routes.settingsEmail} className={styles.link}>
                {t('admin.settings.setUpEmail')}
              </Link>
            </Note>
          )}
          <p id={toId} className={styles.listLabel}>
            {t('admin.signIn.alert.to')}
          </p>
          <ul aria-labelledby={toId} className={styles.chips}>
            {options.recipients.length === 0 && <Note as="li">{t('admin.signIn.alert.nobody')}</Note>}
            {options.recipients.map((username) => (
              <li key={username} className={styles.chip}>
                <span>{username}</span>
                <IconButton
                  size="small"
                  variant="quiet"
                  icon="close"
                  label={t('admin.signIn.alert.remove', { name: username })}
                  onPress={() => change({ recipients: options.recipients.filter((one) => one !== username) })}
                />
              </li>
            ))}
          </ul>
          <PersonPicker
            key={picks}
            label={t('admin.signIn.alert.add')}
            accounts="users"
            value={null}
            onChange={(person) => {
              if (person === null) return
              if (!options.recipients.includes(person.username)) change({ recipients: [...options.recipients, person.username] })
              setPicks((n) => n + 1)
            }}
          />
          <Problems problems={problems} />
          <Refusal failure={failure} />
          <div className={styles.buttons}>
            <Button type="submit" variant="default" isDisabled={!ready} isPending={busy}>
              {t('admin.signIn.options.save')}
            </Button>
            {dirty && (
              <Button
                onPress={() => {
                  setTyped({})
                  setFailure(undefined)
                }}
              >
                {t('admin.signIn.options.discard')}
              </Button>
            )}
          </div>
        </fieldset>
      </form>
    </section>
  )
}
