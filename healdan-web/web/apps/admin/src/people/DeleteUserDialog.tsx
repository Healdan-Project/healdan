// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId, useState, type ReactNode } from 'react'
import { ApiError, apiPath, type adminComponents } from '@healdan/api'
import { fieldErrors, useApi } from '@healdan/shell'
import { Button, Dialog, DialogButtons, Icon, TextField, toast, type IconName } from '@healdan/ui'
import { Refusal } from '../forms/Refusal'
import { PersonPicker } from '../pickers/PersonPicker'
import { providerName } from '../signin/text'
import { mattersInSentence } from '../stores/text'
import { plural, t } from '../strings'
import { useRefusalFor } from '../strings/refusals'
import formStyles from '../forms/Form.module.css'
import page from '../matters/MatterPage.module.css'
import { personChanged, personDeleted } from './queries'
import { providerOf } from './text'
import styles from './People.module.css'

type A = adminComponents['schemas']

export interface DeleteUserDialogProps {
  /** A disabled person, as their page read them */
  person: A['User']
  /** They're deleted: where to go next is the caller's, which their page is forgotten after, so it isn't asked again */
  onDeleted: () => Promise<void> | void
  /** The dialog closes: Cancel, Esc or a click outside. The caller stops drawing it. */
  onClose: () => void
}

/**
 * The fields' problems a `422` names, in the catalogue's words (`fieldErrors`), but a username that isn't theirs and a new
 * owner who can't be one in the dialog's own, as the catalogue's `invalid` speaks of a name
 */
function fieldProblems(failure: unknown, person: A['User']): Map<string, string> {
  const problems = fieldErrors(failure)
  if (!(failure instanceof ApiError) || failure.code !== 'validation') return problems
  const fields = (failure.body as { fields?: unknown } | null)?.fields
  if (!Array.isArray(fields)) return problems
  for (const item of fields as { field?: unknown; code?: unknown }[]) {
    if (item.code !== 'invalid') continue
    if (item.field === 'username') problems.set('username', t('admin.deleteUser.usernameInvalid'))
    if (item.field === 'newOwnerId') problems.set('newOwnerId', t('admin.deleteUser.ownerInvalid', { name: person.name }))
  }
  return problems
}

/** A line of what Delete does with what they hold, after its icon, with the field it needs under it */
function Item({ icon, id, text, children }: { icon: IconName; id: string; text: string; children?: ReactNode }) {
  return (
    <li className={styles.item}>
      <Icon name={icon} size={16} className={styles.itemIcon} />
      <div className={styles.itemText}>
        <p id={id} className={styles.line}>
          {text}
        </p>
        {children}
      </div>
    </li>
  )
}

/**
 * Delete (issue #340; the design's §6): a disabled person's account, for good. It says it can't be undone, that the
 * username is free for someone else and that what they did keeps their name, then, each only where it applies, that their
 * check-outs are released, that their matters need a new owner (a person who can sign in, never them), and that a
 * provider that still lets them sign in makes them a new account. **Delete** is offered only once their username is typed
 * exactly, case included, and a new owner chosen where one is needed; typed in another case, the field says so. While
 * it's on its way the dialog holds; a field the server refuses is said beside it, and anything else above the buttons,
 * what was typed and chosen kept. Once deleted: a toast, the caller's `onDeleted` (the Users list), and the queries that
 * named them.
 */
export function DeleteUserDialog({ person, onDeleted, onClose }: DeleteUserDialogProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const refusalFor = useRefusalFor()
  const ids = { note: useId(), checkouts: useId(), locked: useId(), matters: useId(), provider: useId() }
  const [typed, setTyped] = useState('')
  const [owner, setOwner] = useState<A['PersonBrief'] | null>(null)
  const [failure, setFailure] = useState<unknown>()
  const [busy, setBusy] = useState(false)
  // The server asked for a new owner the page didn't know was needed (a matter of theirs restored meanwhile): the
  // picker stays from then on, while their page is read again
  const [ownerAsked, setOwnerAsked] = useState(false)

  const provider = providerOf(person)
  const needsOwner = person.mattersOwned > 0 || ownerAsked
  // At least one while the server asks for an owner the page hasn't read yet
  const owned = Math.max(person.mattersOwned, needsOwner ? 1 : 0)
  const exact = typed === person.username
  const otherCase = !exact && typed.toLowerCase() === person.username.toLowerCase()
  const ready = exact && (!needsOwner || owner !== null)

  const fields = fieldProblems(failure, person)
  const shown = needsOwner ? ['username', 'newOwnerId'] : ['username']
  const refusal = failure !== undefined && !shown.some((field) => fields.has(field)) ? refusalFor(failure) : undefined
  // The lines a screen reader reads after the title: the warning, then each that applies
  const describedBy = [ids.note, person.checkedOut > 0 && ids.checkouts, person.locked > 0 && ids.locked, needsOwner && ids.matters, provider !== undefined && ids.provider].filter(Boolean).join(' ')
  // "Type {username} to confirm", the username drawn as code where it stands
  const [before, after = ''] = t('admin.deleteUser.type').split('{username}')

  function edited<T>(set: (value: T) => void) {
    return (value: T) => {
      set(value)
      // A change takes the last refusal away
      setFailure(undefined)
    }
  }

  async function remove() {
    setBusy(true)
    setFailure(undefined)
    try {
      const body: A['UserDeletion'] = needsOwner && owner !== null ? { username: typed, newOwnerId: owner.id } : { username: typed }
      await api.send<void>('POST', apiPath`/v1/admin/users/${person.id}/delete`, body)
      toast(t('admin.deleteUser.done', { name: person.name }))
      // Off their page first, so nothing asks for them again
      await onDeleted()
      personDeleted(queryClient, person.id)
    } catch (error) {
      setFailure(error)
      if (!needsOwner && fieldErrors(error).has('newOwnerId')) {
        setOwnerAsked(true)
        personChanged(queryClient, person.id)
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog title={t('admin.deleteUser.title', { name: person.name })} warning isOpen aria-describedby={describedBy} onOpenChange={(open) => !open && !busy && onClose()}>
      {(close) => (
        <form
          className={formStyles.form}
          onSubmit={(event) => {
            event.preventDefault()
            if (ready && !busy) void remove()
          }}
        >
          <p id={ids.note} className={styles.dangerNote}>
            <strong>{t('admin.deleteUser.final')}</strong> {t('admin.deleteUser.line', { name: person.name, username: person.username })}
          </p>
          <fieldset disabled={busy} className={formStyles.hold}>
            {(person.checkedOut > 0 || person.locked > 0 || needsOwner || provider !== undefined) && (
              <ul className={styles.items}>
                {person.checkedOut > 0 && <Item icon="lockOpen" id={ids.checkouts} text={plural('admin.deleteUser.checkouts', person.checkedOut)} />}
                {person.locked > 0 && <Item icon="lockOpen" id={ids.locked} text={plural('admin.deleteUser.locked', person.locked)} />}
                {needsOwner && (
                  <Item icon="briefcase" id={ids.matters} text={plural('admin.deleteUser.matters', owned, { matters: mattersInSentence(owned) })}>
                    <PersonPicker
                      label={t('admin.deleteUser.owner')}
                      accounts="enabled"
                      required
                      excluding={person.id}
                      value={owner}
                      error={fields.get('newOwnerId')}
                      onChange={edited(setOwner)}
                    />
                  </Item>
                )}
                {provider !== undefined && (
                  <Item icon="login" id={ids.provider} text={t('admin.deleteUser.provider', { name: person.name, provider: providerName(provider.label) })} />
                )}
              </ul>
            )}
            <TextField
              label={
                <>
                  {before}
                  <code className={styles.code}>{person.username}</code>
                  {after}
                </>
              }
              autoFocus
              // Typed, never filled in or corrected
              autoComplete="off"
              value={typed}
              error={otherCase ? t('admin.deleteUser.exactly') : fields.get('username')}
              onChange={edited(setTyped)}
            />
          </fieldset>
          <Refusal>{refusal}</Refusal>
          <DialogButtons>
            <Button onPress={close} isDisabled={busy}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" variant="danger" isDisabled={!ready} isPending={busy}>
              <span className={page.withIcon}>
                <Icon name="trash" size={14} />
                {t('admin.deleteUser.confirm')}
              </span>
            </Button>
          </DialogButtons>
        </form>
      )}
    </Dialog>
  )
}
