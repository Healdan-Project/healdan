// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, useRef } from 'react'
import type { adminComponents } from '@healdan/api'
import { Button, Icon, Note, SectionHeading, TextField } from '@healdan/ui'
import { GroupPicker } from '../pickers/GroupPicker'
import { t } from '../strings'
import type { MapRow } from './draft'
import { providerName } from './text'
import styles from './SignIn.module.css'

type A = adminComponents['schemas']

export interface GroupMapProps {
  provider: Pick<A['SignInProvider'], 'label'>
  rows: MapRow[]
  onChange: (rows: MapRow[]) => void
}

/**
 * A provider's Group Map (spec 7.1): the two rules in words, then rows of a provider group and a Healdan group, the Healdan
 * group found by a search over the groups that can be mapped (`GET /v1/admin/groups`, which never lists a person's own),
 * each with Remove, and Add a Row. A row whose Healdan group was deleted says so, and goes at the next save. The rows are
 * the page's, which one Save sends with its Details.
 */
export function GroupMap({ provider, rows, onChange }: GroupMapProps) {
  const headingId = useId()
  // Each row added here gets a key no other row has
  const added = useRef(0)
  const set = (key: string, change: Partial<MapRow>) => onChange(rows.map((row) => (row.key === key ? { ...row, ...change } : row)))
  return (
    <section aria-labelledby={headingId} className={styles.section}>
      <SectionHeading id={headingId}>{t('admin.provider.tab.groups', { n: rows.length })}</SectionHeading>
      <p className={styles.line}>{t('admin.groupMap.rules', { provider: providerName(provider.label) })}</p>
      {rows.length === 0 && <Note>{t('admin.groupMap.none')}</Note>}
      {rows.map((row, index) => {
        const n = index + 1
        return (
          <div key={row.key} role="group" aria-label={t('admin.groupMap.row', { n })} className={styles.mapRow}>
            <TextField label={t('admin.groupMap.value')} required value={row.value} onChange={(value) => set(row.key, { value })} />
            {row.deleted ? (
              <p className={styles.deleted}>{t('admin.groupMap.deleted', { name: row.group?.name ?? '' })}</p>
            ) : (
              <GroupPicker label={t('admin.groupMap.group')} value={row.group} onChange={(group) => set(row.key, { group })} />
            )}
            <Button aria-label={t('admin.groupMap.removeName', { n })} onPress={() => onChange(rows.filter((one) => one.key !== row.key))}>
              {t('admin.groupMap.remove')}
            </Button>
          </div>
        )
      })}
      <div className={styles.buttons}>
        <Button
          onPress={() => {
            added.current += 1
            onChange([...rows, { key: `added-${added.current}`, value: '', group: null, deleted: false }])
          }}
        >
          <span className={styles.withCopy}>
            <Icon name="plus" size={14} />
            {t('admin.groupMap.add')}
          </span>
        </Button>
      </div>
    </section>
  )
}
