// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useState, type RefObject } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { ErrorPanel, useApi } from '@healdan/shell'
import { Button, Dialog, DialogButtons, Icon, Notice, PlainTable, TableBox, toast, VisuallyHidden } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { useFocusWhenGone } from '../focus'
import { Refusal } from '../forms/Refusal'
import { PersonPicker } from '../pickers/PersonPicker'
import { t } from '../strings'
import formStyles from '../forms/Form.module.css'
import page from '../matters/MatterPage.module.css'
import { impersonatorsChanged, useImpersonators } from './queries'
import { StaleNote } from './StaleNote'
import { providerOf } from './text'
import styles from './People.module.css'

type A = adminComponents['schemas']

/**
 * Who can sign in as a person (issue #391), each with their own password and the username beside them: by name, with why
 * one can't now (`cannot`), Add, and Remove, which asks first, as it closes what they have open as the person. Nobody
 * can sign in as a provider account, so its page says so in place of the list. Once the one removed has gone from the
 * list, the focus goes to `heading`. While a new read fails, the list it had stays, with a note.
 */
export function ImpersonatorsPanel({ person, heading }: { person: A['User']; heading: RefObject<HTMLElement | null> }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const provider = providerOf(person)
  const asked = useImpersonators(person.id, provider === undefined)
  const [adding, setAdding] = useState(false)
  const [removing, setRemoving] = useState<A['Impersonator']>()
  const [removed, setRemoved] = useState<number>()
  useFocusWhenGone(removing === undefined && removed !== undefined && asked.data !== undefined && !asked.data.some((one) => one.id === removed), heading)

  async function remove(one: A['Impersonator']) {
    await api.send<void>('DELETE', apiPath`/v1/admin/users/${person.id}/impersonators/${one.id}`)
    toast(t('admin.impersonators.removed', { name: one.name, person: person.name }))
    setRemoved(one.id)
    // Read again before the question closes, so the focus isn't put back on a Remove about to go
    await impersonatorsChanged(queryClient, person.id)
  }

  if (provider !== undefined) return <p className={styles.line}>{t('admin.impersonators.provider', { provider: provider.label })}</p>
  if (asked.data === undefined) {
    return asked.isError ? <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} /> : <p className={styles.note}>{t('common.loading')}</p>
  }
  const people = asked.data
  return (
    <>
      <p className={styles.note}>{t('admin.impersonators.about', { name: person.name })}</p>
      <StaleNote failed={asked.isError} onRetry={() => void asked.refetch()} />
      {people.length === 0 ? (
        <p className={styles.line}>{t('admin.impersonators.none', { name: person.name })}</p>
      ) : (
        <TableBox>
          <PlainTable className={styles.table} aria-label={t('admin.impersonators.list', { name: person.name })} wrap="headings">
            <thead>
              <tr>
                <th scope="col">{t('admin.impersonators.name')}</th>
                <th scope="col">{t('admin.impersonators.signInAs')}</th>
                <th scope="col">
                  <VisuallyHidden>{t('admin.impersonators.actions')}</VisuallyHidden>
                </th>
              </tr>
            </thead>
            <tbody>
              {people.map((one) => (
                <tr key={one.id}>
                  <th scope="row" className={styles.name}>
                    {one.name}
                    {one.cannot !== null && <span className={styles.deviceId}>{t('admin.impersonators.cannot', { why: one.cannot })}</span>}
                  </th>
                  <td>{one.signInAs}</td>
                  <td className={styles.end}>
                    <Button aria-label={t('admin.impersonators.removeName', { name: one.name })} onPress={() => setRemoving(one)}>
                      {t('admin.impersonators.remove')}
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </PlainTable>
        </TableBox>
      )}
      <div>
        <Button onPress={() => setAdding(true)}>
          <span className={page.withIcon}>
            <Icon name="plus" size={14} />
            {t('admin.impersonators.add')}
          </span>
        </Button>
      </div>
      {adding && <AddImpersonatorDialog person={person} people={people} onClose={() => setAdding(false)} />}
      {removing !== undefined && (
        <Confirm
          title={t('admin.impersonators.removeTitle', { name: removing.name, person: person.name })}
          confirm={t('admin.impersonators.remove')}
          run={() => remove(removing)}
          onClose={() => setRemoving(undefined)}
        >
          <p className={styles.line}>{t('admin.impersonators.removeLine', { person: person.name })}</p>
        </Confirm>
      )}
    </>
  )
}

/**
 * Add: someone found as their name is typed, from the accounts that can sign in, the person themselves left out. It says
 * that what they do is done as the person, and, for an administrator, that they can do an administrator's work (owner,
 * 2026-12-17: allowed, with a warning). The server's refusal, such as of a provider account, is said in its words.
 */
function AddImpersonatorDialog({ person, people, onClose }: { person: A['User']; people: readonly A['Impersonator'][]; onClose: () => void }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const [who, setWho] = useState<A['PersonBrief'] | null>(null)
  const [failure, setFailure] = useState<unknown>()
  const [busy, setBusy] = useState(false)
  const already = who !== null && people.some((one) => one.id === who.id)

  async function add(chosen: A['PersonBrief']) {
    setBusy(true)
    setFailure(undefined)
    try {
      await api.send<void>('PUT', apiPath`/v1/admin/users/${person.id}/impersonators/${chosen.id}`)
      void impersonatorsChanged(queryClient, person.id)
      toast(t('admin.impersonators.added', { name: chosen.name, person: person.name }))
      onClose()
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog title={t('admin.impersonators.addTitle', { name: person.name })} isOpen onOpenChange={(open) => !open && !busy && onClose()}>
      {(close) => (
        <form
          className={formStyles.form}
          onSubmit={(event) => {
            event.preventDefault()
            if (who !== null && !already && !busy) void add(who)
          }}
        >
          <fieldset disabled={busy} className={formStyles.hold}>
            <div className={formStyles.field}>
              <PersonPicker
                label={t('admin.impersonators.person')}
                accounts="enabled"
                required
                excluding={person.id}
                value={who}
                error={already ? t('admin.impersonators.already', { name: who.name, person: person.name }) : undefined}
                onChange={(next) => {
                  setWho(next)
                  setFailure(undefined)
                }}
              />
              <p className={formStyles.note}>{t('admin.impersonators.addLine', { person: person.name })}</p>
            </div>
            {person.admin && (
              <Notice tone="caution" icon>
                {t('admin.impersonators.admin', { person: person.name })}
              </Notice>
            )}
          </fieldset>
          <Refusal failure={failure} />
          <DialogButtons>
            <Button onPress={close} isDisabled={busy}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" variant="default" isDisabled={who === null || already} isPending={busy}>
              {t('admin.impersonators.confirm')}
            </Button>
          </DialogButtons>
        </form>
      )}
    </Dialog>
  )
}
