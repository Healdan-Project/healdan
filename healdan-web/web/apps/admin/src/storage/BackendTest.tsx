// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { apiPath, type adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, Dialog, DialogButtons } from '@healdan/ui'
import { Problems } from '../forms/Problems'
import { Refusal } from '../forms/Refusal'
import { plural, t } from '../strings'
import { backendsChanged } from './queries'
import clientStyles from '../clients/Clients.module.css'
import styles from './Storage.module.css'

type A = adminComponents['schemas']

/** What Test found, or why it couldn't be run */
export type Tested = { problems: string[] } | { failure: unknown }

/** Test (spec 8.6): the problems it finds, none when it passed. What the server refuses is thrown. */
export function useBackendTest(): (id: number) => Promise<string[]> {
  const api = useApi()
  const queryClient = useQueryClient()
  return useCallback(
    async (id) => {
      const found = await api.send<A['BackendTestResult']>('POST', apiPath`/v1/admin/backends/${id}/test`)
      // Its status now says what Test found
      backendsChanged(queryClient)
      return found.problems
    },
    [api, queryClient],
  )
}

/** What Test found, said as it comes: the region is always there, so a screen reader hears it change */
export function TestOutcome({ tested, testing = false }: { tested: Tested | undefined; testing?: boolean }) {
  return (
    <>
      <div className={styles.result} role="status">
        {testing && <p>{t('admin.testBackend.testing')}</p>}
        {tested !== undefined &&
          'problems' in tested &&
          (tested.problems.length === 0 ? (
            <p>{t('admin.storage.passed')}</p>
          ) : (
            <Problems lead={plural('admin.storage.testFound', tested.problems.length)} problems={tested.problems} />
          ))}
      </div>
      {tested !== undefined && 'failure' in tested && <Refusal failure={tested.failure} />}
    </>
  )
}

/** Test from a backend's menu in the list, which has no place of its own for the answer: `tested` is undefined until it comes */
export function TestBackendDialog({ name, tested, onClose }: { name: string; tested: Tested | undefined; onClose: () => void }) {
  return (
    <Dialog title={t('admin.testBackend.title', { name })} isOpen onOpenChange={(open) => !open && onClose()}>
      {(close) => (
        <div className={clientStyles.form}>
          <TestOutcome tested={tested} testing={tested === undefined} />
          <DialogButtons>
            <Button variant="default" onPress={close}>
              {t('admin.testBackend.close')}
            </Button>
          </DialogButtons>
        </div>
      )}
    </Dialog>
  )
}
