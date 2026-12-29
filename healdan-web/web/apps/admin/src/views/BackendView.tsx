// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link, useNavigate } from '@tanstack/react-router'
import { useRef, useState } from 'react'
import { ApiError, type adminComponents } from '@healdan/api'
import { ErrorPanel, idFrom } from '@healdan/shell'
import { ButtonGroup, formatList, formatSize, Icon, IconButton, Menu, MenuItem, MenuSeparator, PageHead, StatusDot } from '@healdan/ui'
import { Crumbs } from '../frame/Crumbs'
import { useFocusWhenGone } from '../focus'
import { routes } from '../addresses'
import { Fact } from '../facts/Fact'
import { BackendDialog } from '../storage/BackendDialog'
import { TestOutcome, useBackendTest, type Tested } from '../storage/BackendTest'
import { isStorageUnavailable, useBackend } from '../storage/queries'
import { RecoveryKeyDialog } from '../storage/RecoveryKeyDialog'
import { RemoveBackendDialog } from '../storage/RemoveBackendDialog'
import { filesOf, keyShownOf, kindOf, statusDot, statusWords, whereOf } from '../storage/text'
import { t } from '../strings'
import clientStyles from '../clients/Clients.module.css'
import styles from '../storage/Storage.module.css'
import pageStyles from './views.module.css'

type A = adminComponents['schemas']

/**
 * A backend's page, at /admin/backends/{id} (spec 8.6): its name and status, its facts (where it is, what it holds,
 * whether it's encrypted, its recovery key confirmed and last shown, the Stores on it, and those in the Trash on it) and
 * the old Storage tab's actions: Test, Edit and Remove, icons, and for an encrypted backend the Recovery Key menu: Show
 * Recovery Key, Confirm Recovery Key (while it isn't), Enter Recovery Key and Key History. Remove asks first; while something keeps the
 * backend (a Store, live or in the Trash, or files recorded or held there), it says what and how to free it instead,
 * with no Remove (spec 7.2, P3-R38). An address that names no backend, as every one does while storage backends are
 * off, says so in the app's words.
 */
export function BackendView({ id }: { id: string }) {
  const backendId = idFrom(id)
  return backendId === undefined ? <BackendNotFound /> : <BackendPage id={backendId} />
}

function BackendPage({ id }: { id: number }) {
  const asked = useBackend(id)
  if (asked.isError) {
    if (asked.error instanceof ApiError && asked.error.status === 404) return <BackendNotFound />
    return (
      <div className={styles.page}>
        {isStorageUnavailable(asked.error) ? <p className={styles.about}>{t('admin.backends.unavailable')}</p> : <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} />}
      </div>
    )
  }
  if (asked.data === undefined) {
    return (
      <div className={styles.page}>
        <p className={styles.muted}>{t('common.loading')}</p>
      </div>
    )
  }
  // By its id, so another backend's page, by Back or Forward too, starts afresh: no dialog or Test's answer carried over
  return <Backend key={asked.data.id} backend={asked.data} />
}

type Open = 'edit' | 'remove' | 'show' | 'confirm' | 'enter' | 'history'

function Backend({ backend }: { backend: A['Backend'] }) {
  const testBackend = useBackendTest()
  const navigate = useNavigate()
  const [open, setOpen] = useState<Open | null>(null)
  // Show's question gives way to the key's dialog, which then has no button of the page's to hand the focus back to
  const keyButton = useRef<HTMLButtonElement>(null)
  useFocusWhenGone(open !== 'show', keyButton)
  const [testing, setTesting] = useState(false)
  const [tested, setTested] = useState<Tested>()
  const close = () => setOpen(null)

  async function test() {
    setTesting(true)
    setTested(undefined)
    try {
      setTested({ problems: await testBackend(backend.id) })
    } catch (error) {
      setTested({ failure: error })
    } finally {
      setTesting(false)
    }
  }

  return (
    <div className={styles.page}>
      <Crumbs crumbs={[{ text: t('admin.backends.title'), to: routes.backends }, { text: backend.name }]} />
      <PageHead
        title={backend.name}
        actions={
          <>
            <ButtonGroup label={t('admin.page.actions')}>
              <IconButton icon="plugConnected" label={t('admin.backend.test')} isPending={testing} onPress={() => void test()} />
              <IconButton icon="pencil" label={t('admin.backend.edit')} onPress={() => setOpen('edit')} />
              {backend.encrypted && (
                <Menu buttonRef={keyButton} icon="key" tooltip={t('admin.backend.recoveryKey')} badge={<Icon name="chevronDown" size={12} />}>
                  <MenuItem id="show" icon="eye" onAction={() => setOpen('show')}>
                    {t('admin.backend.showKey')}
                  </MenuItem>
                  {!backend.keyConfirmed && (
                    <MenuItem id="confirm" icon="check" onAction={() => setOpen('confirm')}>
                      {t('admin.backend.confirmKey')}
                    </MenuItem>
                  )}
                  <MenuItem id="enter" icon="key" onAction={() => setOpen('enter')}>
                    {t('admin.backend.enterKey')}
                  </MenuItem>
                  <MenuSeparator />
                  <MenuItem id="history" icon="history" onAction={() => setOpen('history')}>
                    {t('admin.backend.keyHistory')}
                  </MenuItem>
                </Menu>
              )}
            </ButtonGroup>
            {!backend.original && <IconButton icon="trash" label={t('admin.backend.remove')} onPress={() => setOpen('remove')} />}
          </>
        }
      />
      <p className={styles.line}>
        <StatusDot status={statusDot(backend)}>{statusWords(backend)}</StatusDot>
      </p>
      {!backend.offered && <p className={styles.line}>{t('admin.backends.notOffered')}</p>}
      <TestOutcome tested={tested} />
      <dl className={clientStyles.facts}>
        <Fact term="admin.backend.kind">{kindOf(backend)}</Fact>
        <Fact term="admin.backend.where">{whereOf(backend)}</Fact>
        <Fact term="admin.backend.holds">{t('admin.backend.holdsWhat', { files: filesOf(backend.files), size: formatSize(backend.bytes) })}</Fact>
        <Fact term="admin.backend.encrypted">{t(backend.encrypted ? 'admin.backends.yes' : 'admin.backends.no')}</Fact>
        {backend.encrypted && (
          <>
            <Fact term="admin.backend.key">{t(backend.keyConfirmed ? 'admin.backend.keyConfirmed' : 'admin.backend.keyNotConfirmed')}</Fact>
            <Fact term="admin.backend.keyShown">{keyShownOf(backend)}</Fact>
          </>
        )}
        <Fact term="admin.backend.stores">{backend.stores.length === 0 ? t('admin.backend.noStores') : formatList(backend.stores)}</Fact>
        {backend.storesInTrash.length > 0 && <Fact term="admin.backend.storesInTrash">{formatList(backend.storesInTrash)}</Fact>}
      </dl>
      {backend.original && <p className={styles.about}>{t('admin.backend.original')}</p>}
      {open === 'edit' && <BackendDialog backend={backend} onClose={close} />}
      {/* Off its page first, so nothing asks for it again */}
      {open === 'remove' && <RemoveBackendDialog backend={backend} onRemoved={() => navigate({ to: routes.backends })} onClose={close} />}
      {open === 'show' && <RecoveryKeyDialog mode="show" backend={backend} onClose={close} />}
      {open === 'confirm' && <RecoveryKeyDialog mode="confirm" backend={backend} onClose={close} />}
      {open === 'enter' && <RecoveryKeyDialog mode="enter" backend={backend} onClose={close} />}
      {open === 'history' && <RecoveryKeyDialog mode="history" backend={backend} onClose={close} />}
    </div>
  )
}

/** No backend at the address: in the app's words, with the way to the Backends list */
function BackendNotFound() {
  return (
    <div className={pageStyles.view}>
      <h1 className={pageStyles.title}>{t('admin.backend.notFound.title')}</h1>
      <p className={pageStyles.line}>{t('admin.backend.notFound.message')}</p>
      <Link to={routes.backends} className={pageStyles.link}>
        {t('admin.backend.notFound.backends')}
      </Link>
    </div>
  )
}
