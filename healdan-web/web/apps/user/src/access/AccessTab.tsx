// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useMemo } from 'react'
import type { components } from '@healdan/api'
import { grantOf, sortGrants } from '@healdan/shell'
import { Button, t } from '@healdan/ui'
import { AccessLists } from './AccessLists'
import { useAccess } from './AccessProvider'
import { useDocumentAccess } from './queries'
import styles from './access.module.css'

type S = components['schemas']

/**
 * The details' Access tab (spec 9.6, D9), third after Properties and Versions: who can use the document, for anyone who
 * can read it, as From the Folder {name} and Exceptions for This Document (AccessLists), and **Change…**, which opens
 * the permissions dialog, only for someone who may change them (`canChange`: the Security permission on it).
 */
export function AccessTab({ document }: { document: S['DocumentView'] }) {
  const asked = useDocumentAccess(document.docNumber)
  const access = useAccess()
  const exceptions = useMemo(() => sortGrants((asked.data?.exceptions ?? []).map(grantOf)), [asked.data])
  // A refresh that fails keeps what's shown, as the other tabs do
  if (asked.isError && asked.data === undefined) return <p className={styles.note}>{t('access.unavailable')}</p>
  if (!asked.data) return <p className={styles.note}>{t('common.loading')}</p>
  return (
    <div className={styles.tab}>
      <AccessLists access={asked.data} exceptions={exceptions} />
      {asked.data.canChange && (
        <div className={styles.change}>
          <Button onPress={() => access.open({ kind: 'document', docNumber: document.docNumber, name: document.name })}>{t('access.change')}</Button>
        </div>
      )}
    </div>
  )
}
