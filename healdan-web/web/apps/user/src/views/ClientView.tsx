// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useId, useMemo } from 'react'
import { ApiError } from '@healdan/api'
import { t, Table } from '@healdan/ui'
import { ErrorPanel } from '../frame/ErrorPanel'
import { useOrganisingTable } from '../organising/useOrganisingTable'
import { hitColumns, rowOf } from './listColumns'
import { NotFound } from './NotFound'
import { useClient, useClientMatters } from './useClientMatters'
import { useListWidths } from './useListColumns'
import { useRowSelection } from './useRowSelection'
import styles from './views.module.css'

const isNotFound = (error: unknown) => error instanceof ApiError && error.status === 404

/**
 * /clients/<number>: a client's own matters, under its name, which opening one in Recent Clients shows. Unlike the Clients
 * search, which also finds the clients whose names contain the words, it lists no other client's. The matters are rows as a
 * search's are: opening one goes to its folder, and a right-click has a matter's menu.
 */
export function ClientView({ number }: { number: number }) {
  const client = useClient(number)
  const matters = useClientMatters(number)
  const navigate = useNavigate()
  const headingId = useId()
  const { selection, change } = useRowSelection(matters.rows)
  const organising = useOrganisingTable(matters.rows, selection, change)
  // Made again when the firm's word for a matter, the heading, comes after the list first draws (setLabels). The Client
  // column would say the page's own heading on every row.
  const matterWord = t('list.matter')
  // eslint-disable-next-line react-hooks/exhaustive-deps -- matterWord is read inside hitColumns, through the heading
  const own = useMemo(() => hitColumns('clients').filter(({ id }) => id === 'matter'), [matterWord])
  const { columns, ...widths } = useListWidths('clientMatters', own)
  const rows = useMemo(() => matters.rows.map(rowOf), [matters.rows])

  if (isNotFound(client.error) || isNotFound(matters.error)) return <NotFound />
  if (client.isError)
    return (
      <section className={styles.view}>
        <ErrorPanel error={client.error} onRetry={() => void client.refetch()} />
      </section>
    )
  if (!client.data)
    return (
      <section className={styles.view}>
        <p className={styles.empty}>{t('common.loading')}</p>
      </section>
    )

  function open(key: string) {
    const matter = matters.rows.find((one) => key === `m${one.id}`)
    if (matter) void navigate({ to: '/folders/$id', params: { id: String(matter.folderId) } })
  }

  return (
    <section className={styles.withRegion} aria-labelledby={headingId}>
      <div className={`${styles.view} ${styles.folder}`}>
        <div className={styles.heading}>
          <h1 id={headingId} className={styles.title}>
            {client.data.name}
          </h1>
        </div>
        <p className={styles.lede}>{t('client.number', { n: client.data.number })}</p>
        {matters.isError ? (
          <ErrorPanel error={matters.error} onRetry={matters.refetch} />
        ) : (
          <Table
            aria-labelledby={headingId}
            columns={columns}
            {...widths}
            rows={rows}
            selectionMode="multiple"
            selection={selection}
            onSelectionChange={change}
            onOpen={open}
            // F2 and Delete on a matter say why it isn't renamed or deleted here, as in a search's list
            onRename={organising.tableProps.onRename}
            onDelete={organising.tableProps.onDelete}
            contextMenu={organising.contextMenu}
            loadMore={matters.loadMore}
            isLoadingMore={matters.isLoadingMore}
            total={matters.total}
            empty={matters.isPending ? t('common.loading') : t('search.empty')}
          />
        )}
      </div>
    </section>
  )
}
