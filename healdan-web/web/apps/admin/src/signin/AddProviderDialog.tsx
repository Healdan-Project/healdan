// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useNavigate } from '@tanstack/react-router'
import { useState } from 'react'
import { ApiError, type adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, Dialog, RadioChoices, TextField } from '@healdan/ui'
import { Problems } from '../forms/Problems'
import { Refusal } from '../forms/Refusal'
import { routes } from '../addresses'
import { t } from '../strings'
import formStyles from '../forms/Form.module.css'
import { signInKeys } from './queries'
import { kindOf } from './text'

type A = adminComponents['schemas']

const PRESETS: A['SignInPreset'][] = ['entra', 'authentik', 'other']

/** The ids Healdan keeps for its own pages around the providers' (SignInProviders.RESERVED_IDS) */
const RESERVED = ['done', 'password', 'recheck']

/** An id is lower-case letters, digits and hyphens, at most 32 characters (SignInProviders.ID) */
const ID = /^[a-z0-9-]{1,32}$/

/**
 * The id suggested for a kind: the kind itself (`entra`, `authentik`), or with a number after it when a provider has it
 * (`entra-2`); none for Other, which has no name to give it
 */
export function suggestedId(preset: A['SignInPreset'], taken: readonly string[]): string {
  if (preset === 'other') return ''
  if (!taken.includes(preset)) return preset
  for (let n = 2; ; n += 1) if (!taken.includes(`${preset}-${n}`)) return `${preset}-${n}`
}

/** What's wrong with an id, in the words the server's refusal has, or undefined */
function idProblem(id: string, taken: readonly string[]): string | undefined {
  if (id === '') return undefined
  if (!ID.test(id)) return t('admin.addProvider.idInvalid')
  if (RESERVED.includes(id)) return t('admin.addProvider.idReserved')
  if (taken.includes(id)) return t('admin.addProvider.idTaken')
  return undefined
}

/** The server's `422` on the id, as its field's code says it, or undefined for any other refusal */
export function idRefusal(error: unknown): string | undefined {
  if (!(error instanceof ApiError) || error.code !== 'validation') return undefined
  const fields = (error.body as { fields?: { field?: unknown; code?: unknown }[] } | null)?.fields
  const code = Array.isArray(fields) ? fields.find((one) => one?.field === 'id')?.code : undefined
  if (code === 'id-taken') return t('admin.addProvider.idTaken')
  if (code === 'id-reserved') return t('admin.addProvider.idReserved')
  if (code === undefined) return undefined
  return t('admin.addProvider.idInvalid')
}

/**
 * Add Provider (spec 7.1): the kind (Microsoft Entra ID, Authentik or Other) and an id, suggested from the kind and
 * editable, which is part of the redirect address and can't change afterwards, as it says. What the server would refuse
 * of the id is said before Continue, which then asks the server for the kind's preset (`POST /sign-in/providers`, which
 * stores nothing) and opens the new provider's page with it, off until it's saved with what it needs. While that's on its
 * way the dialog holds.
 */
export function AddProviderDialog({ taken, onClose }: { taken: readonly string[]; onClose: () => void }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [preset, setPreset] = useState<A['SignInPreset']>('entra')
  const [id, setId] = useState(() => suggestedId('entra', taken))
  // Typed by the person: a new kind no longer suggests over it
  const [own, setOwn] = useState(false)
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()
  const problem = idProblem(id, taken)
  const besideId = idRefusal(failure)
  const ready = id !== '' && problem === undefined

  function choose(next: A['SignInPreset']) {
    setPreset(next)
    setFailure(undefined)
    if (!own) setId(suggestedId(next, taken))
  }

  async function go() {
    setBusy(true)
    setFailure(undefined)
    try {
      const page = await api.send<A['SignInProvider']>('POST', '/v1/admin/sign-in/providers', { id, preset } satisfies A['NewSignInProvider'])
      // The page opens on this answer rather than ask again
      queryClient.setQueryData(signInKeys.newProvider(page.id, preset), page)
      onClose()
      await navigate({ to: routes.provider, params: { id: page.id }, search: { new: preset } })
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog title={t('admin.addProvider.title')} isOpen onOpenChange={(open) => !open && !busy && onClose()}>
      {(close) => (
        <form
          className={formStyles.form}
          onSubmit={(event) => {
            event.preventDefault()
            if (ready && !busy) void go()
          }}
        >
          <fieldset disabled={busy} className={formStyles.hold}>
            <RadioChoices
              label={t('admin.addProvider.kind')}
              choices={PRESETS.map((value) => ({ value, label: kindOf(value) }))}
              value={preset}
              onChange={(value) => choose(PRESETS.find((one) => one === value) ?? 'other')}
            />
            <TextField
              label={t('admin.addProvider.id')}
              required
              autoComplete="off"
              value={id}
              onChange={(next) => {
                setId(next)
                setOwn(true)
                setFailure(undefined)
              }}
              description={t('admin.addProvider.idNote')}
              error={besideId}
            />
            {problem !== undefined && <Problems problems={[problem]} />}
            <p className={formStyles.note}>{t('admin.addProvider.nothingYet')}</p>
          </fieldset>
          {besideId === undefined && <Refusal failure={failure} />}
          <div className={formStyles.buttons}>
            <Button onPress={close} isDisabled={busy}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" variant="default" isDisabled={!ready} isPending={busy}>
              {t('admin.addProvider.continue')}
            </Button>
          </div>
        </form>
      )}
    </Dialog>
  )
}
