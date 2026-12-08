// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { useCallback, useEffect, useId, useRef, useState, type DragEvent } from 'react'
import type { adminComponents } from '@healdan/api'
import { ErrorPanel, useApi } from '@healdan/shell'
import { Button, Icon, IconButton, StatusDot, toast } from '@healdan/ui'
import { routes } from '../addresses'
import { Refusal } from '../forms/Refusal'
import { StaleNote } from '../people/StaleNote'
import { AddProviderDialog } from '../signin/AddProviderDialog'
import { PasswordOptions } from '../signin/PasswordOptions'
import { signInKeys, useSignIn } from '../signin/queries'
import { checkedWords, kindOf, statusDot, statusWords } from '../signin/text'
import { plural, t } from '../strings'
import { EditsContext, type EditState } from '../workspace/edits'
import { LeavePageQuestion } from '../workspace/LeavePageQuestion'
import clientStyles from '../clients/Clients.module.css'
import styles from '../signin/SignIn.module.css'

type A = adminComponents['schemas']

type Direction = 'up' | 'down'

/** The ids with `id` moved to where `target` is, the others in their order */
function movedTo(ids: readonly string[], id: string, target: number): string[] {
  const others = ids.filter((one) => one !== id)
  return [...others.slice(0, target), id, ...others.slice(target)]
}

/**
 * Sign-In, at /admin/sign-in (spec 7.1): each provider with its button's words, which open its page, its kind, its
 * status (Off, or On with what its last Check found), the people linked to it and when it was last checked, in the order
 * of their buttons on the sign-in page; Add Provider; then the password link's words and the alert when `admin` signs in
 * with its password, with one Save. The order changes by dragging a row onto another, or by each row's Move Up and Move
 * Down, which the keyboard reaches too; each move is sent at once (`PUT /sign-in/order`), the moves held meanwhile, and
 * said as it's done, the focus kept on the button moved. While a new read fails, the page keeps what it had, with a note.
 * Leaving the page over the options' unsaved change asks first.
 */
export function SignInView() {
  const asked = useSignIn()
  // Where the options stand (edits.ts), so leaving the page over a change unsaved, or a save on its way, asks first
  const parts = useRef(new Map<string, EditState>())
  const [standing, setStanding] = useState<EditState>('clean')
  const report = useCallback((part: string, state: EditState) => {
    if (state === 'clean') parts.current.delete(part)
    else parts.current.set(part, state)
    const all = [...parts.current.values()]
    setStanding(all.includes('saving') ? 'saving' : all.length > 0 ? 'dirty' : 'clean')
  }, [])
  const changing = useCallback(() => parts.current.size > 0, [])

  if (asked.data === undefined) {
    return (
      <div className={styles.page}>
        <h1 className={clientStyles.title}>{t('admin.signIn.title')}</h1>
        {asked.isError ? <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} /> : <p className={styles.note}>{t('common.loading')}</p>}
      </div>
    )
  }
  return (
    <div className={styles.page}>
      <StaleNote failed={asked.isError} onRetry={() => void asked.refetch()} />
      <Providers screen={asked.data} />
      <EditsContext.Provider value={report}>
        <PasswordOptions screen={asked.data} />
      </EditsContext.Provider>
      <LeavePageQuestion standing={standing} name={t('admin.signIn.options.name')} changing={changing} />
    </div>
  )
}

function Providers({ screen }: { screen: A['SignInScreen'] }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const headingId = useId()
  const [adding, setAdding] = useState(false)
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()
  const [dragging, setDragging] = useState<string>()
  const [over, setOver] = useState<string>()
  // The move just made, whose button keeps the focus once the rows are drawn in its order, which the list's answer
  // brings a moment after the move's own
  const moved = useRef<{ id: string; direction: Direction; order: string[] }>(undefined)
  const buttons = useRef(new Map<string, HTMLButtonElement>())
  const providers = screen.providers
  const ids = providers.map((provider) => provider.id)

  // After every render, until the rows are in the move's order
  useEffect(() => {
    const move = moved.current
    if (move === undefined || busy || move.order.join() !== ids.join()) return
    moved.current = undefined
    const index = ids.indexOf(move.id)
    // At the top or the bottom its button is greyed, so the focus goes to the other
    const direction = (move.direction === 'up' && index === 0) || (move.direction === 'down' && index === ids.length - 1) ? (move.direction === 'up' ? 'down' : 'up') : move.direction
    buttons.current.get(`${move.id}-${direction}`)?.focus()
  })

  async function order(next: string[], id: string, direction?: Direction) {
    if (busy || next.every((one, index) => one === ids[index])) return
    setBusy(true)
    setFailure(undefined)
    try {
      const saved = await api.send<A['SignInScreen']>('PUT', '/v1/admin/sign-in/order', { ids: next } satisfies A['SignInOrder'])
      await queryClient.cancelQueries({ queryKey: signInKeys.all, exact: true })
      // The answer is the screen in its new order, which nothing else shows
      queryClient.setQueryData(signInKeys.all, saved)
      const position = saved.providers.findIndex((one) => one.id === id)
      const label = saved.providers[position]?.label ?? id
      toast(t('admin.signIn.moved', { name: label, position: position + 1, count: saved.providers.length }))
      if (direction !== undefined) moved.current = { id, direction, order: saved.providers.map((one) => one.id) }
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  function move(id: string, direction: Direction) {
    const index = ids.indexOf(id)
    void order(movedTo(ids, id, direction === 'up' ? index - 1 : index + 1), id, direction)
  }

  /**
   * Where the row being dragged would go, drawn on the row it's over: dragged up, it goes before that row, and dragged
   * down after it (`movedTo`), so the line is above or below it
   */
  function dropCue(id: string, index: number): 'before' | 'after' | undefined {
    if (dragging === undefined || over !== id || dragging === id) return undefined
    return ids.indexOf(dragging) < index ? 'after' : 'before'
  }

  const dragProps = (provider: A['SignInProviderRow']) => ({
    draggable: !busy,
    onDragStart: (event: DragEvent) => {
      event.dataTransfer?.setData('text/plain', provider.id)
      if (event.dataTransfer) event.dataTransfer.effectAllowed = 'move'
      setDragging(provider.id)
    },
    onDragOver: (event: DragEvent) => {
      if (dragging === undefined) return
      event.preventDefault()
      setOver(provider.id)
    },
    onDragLeave: () => setOver((now) => (now === provider.id ? undefined : now)),
    onDrop: (event: DragEvent) => {
      event.preventDefault()
      if (dragging !== undefined && dragging !== provider.id) void order(movedTo(ids, dragging, ids.indexOf(provider.id)), dragging)
      setDragging(undefined)
      setOver(undefined)
    },
    onDragEnd: () => {
      setDragging(undefined)
      setOver(undefined)
    },
  })

  return (
    <>
      <div className={clientStyles.head}>
        <h1 id={headingId} className={clientStyles.title}>
          {t('admin.signIn.title')}
        </h1>
        <span className={clientStyles.count}>{plural('admin.signIn.count', providers.length)}</span>
        <div className={clientStyles.actions}>
          <Button variant="default" onPress={() => setAdding(true)}>
            <Icon name="plus" size={14} /> {t('admin.signIn.add')}
          </Button>
        </div>
      </div>
      <p className={styles.about}>{t('admin.signIn.about')}</p>
      {providers.length === 0 ? (
        <p className={styles.hint}>{t('admin.signIn.none')}</p>
      ) : (
        <>
          <div className={styles.tableBox}>
            <table className={styles.table} aria-labelledby={headingId}>
              <thead>
                <tr>
                  <th scope="col">{t('admin.signIn.column.label')}</th>
                  <th scope="col">{t('admin.signIn.column.kind')}</th>
                  <th scope="col">{t('admin.signIn.column.status')}</th>
                  <th scope="col">{t('admin.signIn.column.linked')}</th>
                  <th scope="col">{t('admin.signIn.column.checked')}</th>
                  <th scope="col">{t('admin.signIn.column.order')}</th>
                </tr>
              </thead>
              <tbody>
                {providers.map((provider, index) => (
                  <tr
                    key={provider.id}
                    {...dragProps(provider)}
                    data-drop={dropCue(provider.id, index)}
                    className={dragging === provider.id ? styles.dragging : undefined}
                  >
                    <td className={styles.label}>
                      <Link to={routes.provider} search={{ id: provider.id }} className={styles.link} draggable={false}>
                        {provider.label}
                      </Link>
                    </td>
                    <td>{kindOf(provider.preset)}</td>
                    <td>
                      <StatusDot status={statusDot(provider)}>{statusWords(provider)}</StatusDot>
                    </td>
                    <td>{provider.linked}</td>
                    <td>{checkedWords(provider)}</td>
                    <td>
                      <span className={styles.moves}>
                        <IconButton
                          ref={(element) => void (element ? buttons.current.set(`${provider.id}-up`, element) : buttons.current.delete(`${provider.id}-up`))}
                          icon="arrowUp"
                          size="small"
                          label={t('admin.signIn.moveUp')}
                          name={t('admin.signIn.moveUpName', { name: provider.label })}
                          variant="quiet"
                          isDisabled={index === 0}
                          onPress={() => move(provider.id, 'up')}
                        />
                        <IconButton
                          ref={(element) => void (element ? buttons.current.set(`${provider.id}-down`, element) : buttons.current.delete(`${provider.id}-down`))}
                          icon="arrowDown"
                          size="small"
                          label={t('admin.signIn.moveDown')}
                          name={t('admin.signIn.moveDownName', { name: provider.label })}
                          variant="quiet"
                          isDisabled={index === providers.length - 1}
                          onPress={() => move(provider.id, 'down')}
                        />
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className={styles.hint}>{t('admin.signIn.dragHint')}</p>
        </>
      )}
      <Refusal failure={failure} />
      {adding && <AddProviderDialog taken={ids} onClose={() => setAdding(false)} />}
    </>
  )
}
