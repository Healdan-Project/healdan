// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate } from '@tanstack/react-router'
import { useCallback, useEffect, useId, useRef, useState, type ReactNode } from 'react'
import { ApiError, apiPath, type adminComponents } from '@healdan/api'
import { ErrorPanel, fieldErrors, useApi } from '@healdan/shell'
import { Button, formatDateTime, Icon, StatusDot, Tabs, toast, type IconName } from '@healdan/ui'
import { providerIdFrom, routes } from '../addresses'
import { Confirm } from '../dialogs/Confirm'
import { Problems, type Problem } from '../forms/Problems'
import { Refusal } from '../forms/Refusal'
import { ActivityPanel } from '../monitoring/ActivityPanel'
import { StaleNote } from '../people/StaleNote'
import { idRefusal } from '../signin/AddProviderDialog'
import { changed, changeOf, draftOf, FIELDS, problemsOf, type Draft } from '../signin/draft'
import { GroupMap } from '../signin/GroupMap'
import { LinkedPeople } from '../signin/LinkedPeople'
import { NewKeyQuestion } from '../signin/NewKeyQuestion'
import { ProviderDetails } from '../signin/ProviderDetails'
import { signInChanged, signInKeys, useNewProvider, useProvider } from '../signin/queries'
import { providerName } from '../signin/text'
import { plural, t } from '../strings'
import { keyMissingOf, useRefusalFor, type KeyMissing } from '../strings/refusals'
import { LeavePageQuestion } from '../workspace/LeavePageQuestion'
import clientStyles from '../clients/Clients.module.css'
import page from '../matters/MatterPage.module.css'
import styles from '../signin/SignIn.module.css'
import pageStyles from './views.module.css'

type A = adminComponents['schemas']

/** A provider's page's tabs */
export type ProviderTab = 'details' | 'groups' | 'people' | 'activity'

const PRESETS: readonly A['SignInPreset'][] = ['entra', 'authentik', 'other']

/**
 * What a provider's page's address holds, all in its query: the provider's id, never a path segment, as an administrator
 * chooses it (spec 6.3); the tab open, when it isn't Details; and, for a new provider's page, which nothing stores until
 * its first save, the kind Add Provider chose (`new`)
 */
export interface ProviderSearch {
  id?: string
  tab?: Exclude<ProviderTab, 'details'>
  new?: A['SignInPreset']
}

/** The address's parameters the page reads; an id that isn't one, or a tab or a kind it doesn't know, is left out */
export function providerSearch(search: Record<string, unknown>): ProviderSearch {
  const tab = search.tab === 'groups' || search.tab === 'people' || search.tab === 'activity' ? search.tab : undefined
  return { id: providerIdFrom(search.id), tab, new: PRESETS.find((preset) => preset === search.new) }
}

/**
 * A sign-in provider's page, at /admin/sign-in/provider?id={id} (spec 7.1): its button's words and status; Check, Turn Off or Turn On,
 * and Remove; and the tabs Details, Group Map, Linked People and Activity, the tab in the address. With `?new=<kind>` it's
 * a new provider's page, filled from its kind's preset and off, with Details and Group Map only, until its first save
 * stores it. An address that names no provider says so in the app's words.
 */
export function ProviderView({ search = {} }: { search?: ProviderSearch }) {
  const providerId = search.id
  if (providerId === undefined) return <ProviderNotFound />
  const tab = search.tab ?? 'details'
  return search.new === undefined ? <StoredProvider id={providerId} tab={tab} /> : <NewProvider id={providerId} preset={search.new} tab={tab} />
}

function StoredProvider({ id, tab }: { id: string; tab: ProviderTab }) {
  const asked = useProvider(id)
  if (asked.isError && asked.error instanceof ApiError && asked.error.status === 404) return <ProviderNotFound />
  if (asked.data === undefined) {
    return <div className={styles.page}>{asked.isError ? <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} /> : <p className={styles.note}>{t('common.loading')}</p>}</div>
  }
  // By its id, so another provider's page, by Back or Forward too, starts afresh: no change or answer carried over
  return <Provider key={`${id}:stored`} provider={asked.data} tab={tab} isNew={false} stale={asked.isError} onRetry={() => void asked.refetch()} />
}

function NewProvider({ id, preset, tab }: { id: string; preset: A['SignInPreset']; tab: ProviderTab }) {
  const asked = useNewProvider(id, preset)
  if (asked.isError) {
    return (
      <div className={pageStyles.view}>
        <Refusal failure={idRefusal(asked.error) === undefined ? asked.error : undefined}>{idRefusal(asked.error)}</Refusal>
        <Link to={routes.signIn} className={pageStyles.link}>
          {t('admin.provider.notFound.back')}
        </Link>
      </div>
    )
  }
  if (asked.data === undefined) {
    return (
      <div className={styles.page}>
        <p className={styles.note}>{t('common.loading')}</p>
      </div>
    )
  }
  return <Provider key={`${id}:new`} provider={asked.data} tab={tab === 'people' || tab === 'activity' ? 'details' : tab} isNew stale={false} onRetry={() => undefined} />
}

/** A page's action: its icon and words */
function Action({ icon, children }: { icon: IconName; children: ReactNode }) {
  return (
    <span className={page.withIcon}>
      <Icon name={icon} size={14} />
      {children}
    </span>
  )
}

/** What Check found, as its answer came, or that it couldn't be asked */
type Checked = { found: A['SignInCheck'] } | { failure: unknown }

interface ProviderProps {
  provider: A['SignInProvider']
  tab: ProviderTab
  isNew: boolean
  stale: boolean
  onRetry: () => void
}

function Provider({ provider, tab, isNew, stale, onRetry }: ProviderProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const refusalFor = useRefusalFor()
  const why = { unsaved: useId(), remove: useId() }
  // The page's change, Details and Group Map together; null while it's the server's
  const [edits, setEdits] = useState<Draft | null>(null)
  const [saving, setSaving] = useState(false)
  const [failure, setFailure] = useState<unknown>()
  const [keyMissing, setKeyMissing] = useState<KeyMissing>()
  const [checking, setChecking] = useState(false)
  const [checked, setChecked] = useState<Checked>()
  const [toggling, setToggling] = useState(false)
  const [actionFailure, setActionFailure] = useState<unknown>()
  const [open, setOpen] = useState<'turnOff' | 'remove' | null>(null)
  const draft = edits ?? draftOf(provider)
  const dirty = edits !== null && changed(edits, provider)
  const problems = problemsOf(draft, isNew || !provider.hasSecret, provider.httpAllowed)
  const ready = (dirty || isNew) && problems.length === 0
  const name = providerName(provider.label)
  // Read at the moment the page would be left, as a change can come before it's drawn
  const unsaved = useRef(false)
  useEffect(() => {
    unsaved.current = dirty || saving
  })
  const changing = useCallback(() => unsaved.current, [])

  const errors = fieldErrors(failure)
  // A refusal that names none of the page's fields is said before Save: the id's, as Add Provider says it, or else in
  // the rule's words or the catalogue's
  const refusal = failure !== undefined && !FIELDS.some((field) => errors.has(field)) ? (idRefusal(failure) ?? refusalFor(failure)) : undefined

  function change(next: Partial<Draft>) {
    setEdits({ ...draft, ...next })
    setFailure(undefined)
  }

  function discard() {
    setEdits(null)
    setFailure(undefined)
  }

  async function save(newKey = false) {
    setSaving(true)
    setFailure(undefined)
    try {
      const body = changeOf(draft, isNew ? false : provider.enabled, { preset: isNew ? provider.preset : undefined, newKey, adding: isNew })
      const saved = await api.send<A['SignInProvider']>('PUT', apiPath`/v1/admin/sign-in/providers/${provider.id}`, body)
      await queryClient.cancelQueries({ queryKey: signInKeys.provider(provider.id), exact: true })
      signInChanged(queryClient, saved)
      setEdits(null)
      setChecked(undefined)
      toast(t(isNew ? 'admin.provider.added' : 'admin.provider.saved', { name: saved.label }))
      if (isNew) await navigate({ to: routes.provider, search: tab === 'details' ? { id: saved.id } : { id: saved.id, tab }, replace: true, ignoreBlocker: true })
    } catch (error) {
      const missing = keyMissingOf(error)
      if (missing !== undefined && !newKey) setKeyMissing(missing)
      else if (newKey) throw error
      else setFailure(error)
    } finally {
      setSaving(false)
    }
  }

  async function check() {
    setChecking(true)
    setChecked(undefined)
    setActionFailure(undefined)
    try {
      const found = await api.send<A['SignInCheck']>('POST', apiPath`/v1/admin/sign-in/providers/${provider.id}/check`)
      setChecked({ found })
      // The list and the page show the last Check
      signInChanged(queryClient)
    } catch (error) {
      setChecked({ failure: error })
    } finally {
      setChecking(false)
    }
  }

  /** Turn On and Turn Off: whether it's on, alone, which the server checks against the stored settings */
  async function turn(enabled: boolean) {
    const saved = await api.send<A['SignInProvider']>('POST', apiPath`/v1/admin/sign-in/providers/${provider.id}/enabled`, { enabled } satisfies A['SignInProviderEnabled'])
    signInChanged(queryClient, saved)
    toast(t(enabled ? 'admin.provider.turnedOn' : 'admin.provider.turnedOff', { name }))
  }

  async function turnNow(enabled: boolean) {
    setToggling(true)
    setActionFailure(undefined)
    try {
      await turn(enabled)
    } catch (error) {
      setActionFailure(error)
    } finally {
      setToggling(false)
    }
  }

  async function remove() {
    await api.send<void>('DELETE', apiPath`/v1/admin/sign-in/providers/${provider.id}`)
    toast(t('admin.provider.removed', { name }))
    await navigate({ to: routes.signIn, ignoreBlocker: true })
    queryClient.removeQueries({ queryKey: signInKeys.provider(provider.id) })
    signInChanged(queryClient)
  }

  function choose(next: string) {
    const nextTab = next === 'groups' || next === 'people' || next === 'activity' ? next : undefined
    // A tab isn't a step of its own, as an order isn't
    void navigate({ to: routes.provider, search: { id: provider.id, tab: nextTab, new: isNew ? provider.preset : undefined }, replace: true })
  }

  // The why of what's greyed or left out, under the actions
  const refused: Problem[] = [
    ...(!isNew && dirty ? [{ key: 'unsaved', id: why.unsaved, sentence: t('admin.provider.unsavedFirst') }] : []),
    ...(!isNew && provider.linked > 0 ? [{ key: 'remove', id: why.remove, sentence: plural('admin.provider.removeLinked', provider.linked) }] : []),
  ]

  const saveBar = (
    <div className={styles.section}>
      <Problems problems={problems.map(({ key, sentence }) => ({ key, sentence }))} />
      <Refusal>{refusal}</Refusal>
      <div className={styles.buttons}>
        <Button type="submit" variant="default" isDisabled={!ready} isPending={saving}>
          {t('admin.provider.save')}
        </Button>
        {dirty && (
          <Button isDisabled={saving} onPress={discard}>
            {t('admin.provider.discard')}
          </Button>
        )}
      </div>
    </div>
  )

  const form = (content: ReactNode) => (
    // A form, so Enter in a field saves while Save is offered
    <form
      onSubmit={(event) => {
        event.preventDefault()
        if (ready && !saving) void save()
      }}
    >
      {/* Held while the save is on its way, so nothing changed meanwhile is dropped under its Saved */}
      <fieldset disabled={saving} className={styles.hold}>
        {content}
        {saveBar}
      </fieldset>
    </form>
  )

  const tabs = [
    { id: 'details', label: t('admin.provider.tab.details'), content: form(<ProviderDetails provider={provider} draft={draft} onChange={change} errors={errors} />) },
    { id: 'groups', label: t('admin.provider.tab.groups', { n: draft.groups.length }), content: form(<GroupMap provider={provider} rows={draft.groups} onChange={(groups) => change({ groups })} />) },
    ...(isNew
      ? []
      : [
          { id: 'people', label: t('admin.provider.tab.people', { n: provider.linked }), content: <LinkedPeople provider={provider} /> },
          { id: 'activity', label: t('admin.provider.tab.activity'), content: <ActivityPanel fixed={{ provider: provider.id }} name={name} /> },
        ]),
  ]

  return (
    <div className={styles.page}>
      <nav aria-label={t('admin.crumbs.label')} className={clientStyles.crumbs}>
        <ol>
          <li>
            <Link to={routes.signIn} className={clientStyles.crumbLink}>
              {t('admin.signIn.title')}
            </Link>
          </li>
          <li aria-current="page">{name}</li>
        </ol>
      </nav>
      <div className={clientStyles.head}>
        <h1 className={clientStyles.title}>{provider.label}</h1>
        <StatusDot status={!isNew && provider.enabled ? 'ok' : 'off'}>{t(isNew ? 'admin.provider.notSaved' : provider.enabled ? 'admin.provider.on' : 'admin.provider.off')}</StatusDot>
        {!isNew && (
          <div className={clientStyles.actions}>
            <Button isDisabled={dirty} aria-describedby={dirty ? why.unsaved : undefined} isPending={checking} onPress={() => void check()}>
              <Action icon="check">{t('admin.provider.check')}</Action>
            </Button>
            {provider.enabled ? (
              <Button
                isDisabled={dirty}
                aria-describedby={dirty ? why.unsaved : undefined}
                isPending={toggling}
                onPress={() => {
                  setActionFailure(undefined)
                  if (provider.linked > 0) setOpen('turnOff')
                  else void turnNow(false)
                }}
              >
                <Action icon="userOff">{t('admin.provider.turnOff')}</Action>
              </Button>
            ) : (
              <Button isDisabled={dirty} aria-describedby={dirty ? why.unsaved : undefined} isPending={toggling} onPress={() => void turnNow(true)}>
                <Action icon="userCheck">{t('admin.provider.turnOn')}</Action>
              </Button>
            )}
            {provider.linked === 0 && (
              <Button
                onPress={() => {
                  setActionFailure(undefined)
                  setOpen('remove')
                }}
              >
                <Action icon="trash">{t('admin.provider.remove')}</Action>
              </Button>
            )}
          </div>
        )}
      </div>
      <StaleNote failed={stale} onRetry={onRetry} />
      {refused.length > 0 && (
        <div className={styles.refused}>
          <Problems problems={refused} />
        </div>
      )}
      <Refusal failure={actionFailure} />
      {!isNew && <CheckLine provider={provider} checked={checked} />}
      <Tabs label={t('admin.provider.tabs')} selected={tabs.some((one) => one.id === tab) ? tab : 'details'} onSelect={choose} tabs={tabs} />
      <LeavePageQuestion standing={saving ? 'saving' : dirty ? 'dirty' : 'clean'} name={provider.label} changing={changing} />
      {keyMissing !== undefined && <NewKeyQuestion {...keyMissing} run={() => save(true)} onClose={() => setKeyMissing(undefined)} />}
      {open === 'turnOff' && (
        <Confirm title={t('admin.provider.turnOffTitle', { name })} confirm={t('admin.provider.turnOff')} run={() => turn(false)} onClose={() => setOpen(null)}>
          <p className={styles.line}>{plural('admin.provider.turnOffLinked', provider.linked)}</p>
          <p className={styles.line}>{t('admin.provider.turnOffNobody')}</p>
        </Confirm>
      )}
      {open === 'remove' && (
        <Confirm title={t('admin.provider.removeTitle', { name })} confirm={t('admin.provider.remove')} run={remove} onClose={() => setOpen(null)}>
          <p className={styles.line}>{t('admin.provider.removeLine')}</p>
          <p className={styles.line}>{t('admin.provider.removeKept')}</p>
        </Confirm>
      )}
    </div>
  )
}

/** What Check found, at the top of the page: this Check's answer, or else the last one's outcome, said as a status */
function CheckLine({ provider, checked }: { provider: A['SignInProvider']; checked: Checked | undefined }) {
  let said: ReactNode
  if (checked !== undefined && 'found' in checked) {
    const when = formatDateTime(checked.found.checked)
    said =
      checked.found.problems.length === 0 ? (
        <p>{t('admin.provider.checkPassed', { when, provider: providerName(provider.label) })}</p>
      ) : (
        <Problems lead={plural('admin.provider.checkFound', checked.found.problems.length, { when })} problems={checked.found.problems} />
      )
  } else if (provider.checked !== null && provider.checkedOk !== null) {
    said = <p>{t(provider.checkedOk ? 'admin.provider.lastPassed' : 'admin.provider.lastFailed', { when: formatDateTime(provider.checked) })}</p>
  } else {
    said = <p>{t('admin.provider.neverChecked')}</p>
  }
  return (
    <>
      <div className={styles.result} role="status">
        {said}
      </div>
      {checked !== undefined && 'failure' in checked && <Refusal failure={checked.failure} />}
    </>
  )
}

/** No provider at the address: in the app's words, with the way to Sign-In */
function ProviderNotFound() {
  return (
    <div className={pageStyles.view}>
      <h1 className={pageStyles.title}>{t('admin.provider.notFound.title')}</h1>
      <p className={pageStyles.line}>{t('admin.provider.notFound.message')}</p>
      <Link to={routes.signIn} className={pageStyles.link}>
        {t('admin.provider.notFound.back')}
      </Link>
    </div>
  )
}
