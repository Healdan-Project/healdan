// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useMemo, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { ErrorPanel, sortByKeys, useApi } from '@healdan/shell'
import { Button, Dialog, DialogButtons, formatCount, Table, toast, type TableSort } from '@healdan/ui'
import { useListWidths } from '../lists/useListColumns'
import { useRowsHeight } from '../lists/useRowsHeight'
import { adminKeys } from '../queries'
import { t } from '../strings'
import { stuckKey, useStuckFiles } from './queries'
import { stuckColumns, stuckRowOf, stuckSortKeys } from './stuckColumns'
import { Refusal } from '../forms/Refusal'
import styles from './Storage.module.css'

type A = adminComponents['schemas']

/** The rows the list shows before it scrolls inside */
const ROWS_SHOWN = 10

export interface StuckFilesProps {
  /** The list's route: `/v1/admin/storage/stuck-files` for the files with no Store, or a Store's `/v1/admin/stores/{id}/stuck-files` */
  list: string
  /** Its Retry's route: `/v1/admin/storage/stuck-files/retry`, or a Store's `/v1/admin/stores/{id}/stuck-files/retry` */
  retry: string
  /** How many are stuck in all (`pending.stuck` or `otherFiles.stuck`), as the list holds the newest documents' 1,000 at most */
  stuck: number
  /** What the toast says once they wait again, such as "The stuck files of Client Work wait to move again" */
  retried: string
  /** Once they wait again: what else to ask again, such as the counts beside them. The list itself is asked again. */
  onRetried?: () => void
}

/**
 * Retry (spec 8.6): every stuck file at the route goes back to waiting, its tries counted from nought again, and the
 * mover is woken. It changes something, so the caller holds what it's in while `busy`; a refusal is `failure`, said with
 * Refusal. Once done, the list at `list` and the Dashboard are asked again, and `onRetried` runs.
 */
export function useStuckRetry({ list, retry, retried, onRetried }: Pick<StuckFilesProps, 'list' | 'retry' | 'retried' | 'onRetried'>) {
  const api = useApi()
  const queryClient = useQueryClient()
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()

  async function run(): Promise<boolean> {
    setBusy(true)
    setFailure(undefined)
    try {
      await api.send<void>('POST', retry)
      toast(retried)
      void queryClient.invalidateQueries({ queryKey: stuckKey(list) })
      void queryClient.invalidateQueries({ queryKey: adminKeys.dashboard })
      onRetried?.()
      return true
    } catch (error) {
      setFailure(error)
      return false
    } finally {
      setBusy(false)
    }
  }

  return { run, busy, failure }
}

/** A stuck file whole, below the list: its file name and its last error as long as they are, each on as many lines as it takes */
function StuckFileDetails({ file }: { file: A['StuckFile'] }) {
  return (
    <section className={styles.details} aria-label={t('admin.stuck.details')} tabIndex={0}>
      <dl className={styles.detailFacts}>
        <dt>{t('admin.stuck.column.document')}</dt>
        <dd>{file.docId}</dd>
        <dt>{t('admin.stuck.column.fileName')}</dt>
        <dd>{file.fileName ?? t('admin.stuck.deleted')}</dd>
        <dt>{t('admin.stuck.column.resource')}</dt>
        <dd>{file.resource}</dd>
        <dt>{t('admin.stuck.column.attempts')}</dt>
        <dd>{formatCount(file.attempts)}</dd>
        <dt>{t('admin.stuck.column.lastError')}</dt>
        <dd>{file.lastError ?? t('admin.stuck.noError')}</dd>
      </dl>
    </section>
  )
}

/**
 * The stuck files at a route (spec 8.6), the old Storage tab's Stuck Files: each file the mover gave up on after ten
 * failures in a row, the newest documents first, with LogicalDOC's internal id of its document (not its doc #), its
 * file name, which of its files it is, its tries and why its last try failed, all drawn as text, which an author or an
 * S3 service fills. It's the shared Table: its columns resize, their widths kept in this browser, and sort, in the
 * browser, as the route sends the list whole; a sort orders only the files listed. Each row is one line, so selecting
 * one shows it whole below the list, its file name and error on as many lines as they take. It says how many it lists
 * when there are more than it holds. A Store's page can draw it as it is, with a Retry of its own from useStuckRetry;
 * StuckFilesDialog draws it in a dialog.
 */
export function StuckFiles({ list, stuck }: Pick<StuckFilesProps, 'list' | 'stuck'>) {
  const files = useStuckFiles(list)
  // Built once, and kept, so a new read doesn't draw every row again
  const columns = useMemo(() => stuckColumns(), [])
  const widths = useListWidths('stuckFiles', columns)
  // None until a heading is chosen: the route's own order, the newest documents first, which no column shows
  const [sort, setSort] = useState<TableSort>()
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const rows = useMemo(() => sortByKeys((files.data ?? []).map(stuckRowOf), sort, stuckSortKeys), [files.data, sort])
  const selection = useMemo(() => new Set(selectedId === null ? [] : [selectedId]), [selectedId])
  const selected = rows.find((row) => row.id === selectedId)?.file
  const { boxRef, height } = useRowsHeight(rows.length, ROWS_SHOWN)

  if (files.isError) return <ErrorPanel error={files.error} onRetry={() => void files.refetch()} />
  if (files.data === undefined) return <p className={styles.muted}>{t('common.loading')}</p>
  if (files.data.length === 0) return <p className={styles.muted}>{t('admin.stuck.none')}</p>
  const partial = rows.length < stuck
  return (
    <>
      {partial && (
        <p className={styles.note}>
          {t('admin.stuck.listed', { shown: formatCount(rows.length), stuck: formatCount(stuck) })}
          {sort !== undefined && ` ${t('admin.stuck.sortedListed')}`}
        </p>
      )}
      <p className={styles.note}>{t('admin.stuck.select')}</p>
      <div ref={boxRef} className={styles.stuckList} style={{ height }}>
        <Table
          aria-label={t('admin.stuck.list')}
          columns={columns}
          {...widths}
          rows={rows}
          selectionMode="single"
          selection={selection}
          onSelectionChange={(keys) => setSelectedId([...keys][0] ?? null)}
          sort={sort}
          onSort={setSort}
        />
      </div>
      {selected && <StuckFileDetails file={selected} />}
    </>
  )
}

export interface StuckFilesDialogProps extends StuckFilesProps {
  /** Its title, such as "Stuck Files of Client Work" */
  title: string
  /** The dialog closes: Close, Esc, a click outside, or once retried. While a retry is on its way it can't be closed. */
  onClose: () => void
}

/**
 * The stuck files in a dialog, as the old Storage tab opened them from a count, with Retry, which closes it once they
 * wait again, and stays to say why when it's refused. While a retry is on its way, Close is greyed out and Esc and a
 * click outside do nothing.
 */
export function StuckFilesDialog({ title, onClose, ...props }: StuckFilesDialogProps) {
  const retrying = useStuckRetry(props)
  const files = useStuckFiles(props.list)
  const any = props.stuck > 0 || (files.data?.length ?? 0) > 0

  return (
    <Dialog title={title} size="wide" isOpen onOpenChange={(open) => !open && !retrying.busy && onClose()}>
      {(close) => (
        <div className={styles.form}>
          <p className={styles.line}>{t('admin.stuck.about')}</p>
          <StuckFiles list={props.list} stuck={props.stuck} />
          <Refusal failure={retrying.failure} />
          <DialogButtons>
            <Button onPress={close} isDisabled={retrying.busy}>
              {t('admin.recoveryKey.close')}
            </Button>
            {any && (
              <Button
                variant="default"
                isPending={retrying.busy}
                onPress={() =>
                  void retrying.run().then((done) => {
                    if (done) onClose()
                  })
                }
              >
                {t('admin.stuck.retry')}
              </Button>
            )}
          </DialogButtons>
        </div>
      )}
    </Dialog>
  )
}
