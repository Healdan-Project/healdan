// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useCallback, useId, useMemo, useRef, useState } from 'react'
import { ApiError, apiPath, type adminComponents } from '@healdan/api'
import { ErrorPanel, numberKey, sortByKeys, textKey, timeKey, useApi, type SortKeys } from '@healdan/shell'
import { Button, formatCount, formatDate, formatDateTime, Table, toast, type TableColumn, type TableRow, type TableSort } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { useFocusWhenGone } from '../focus'
import { useListWidths } from '../lists/useListColumns'
import { plural, t } from '../strings'
import { workspaceKeys, type useDeletedTemplates } from '../workspace/queries'
import styles from '../clients/Clients.module.css'
import people from '../people/People.module.css'
import own from './Templates.module.css'

type A = adminComponents['schemas']

interface DeletedTemplateRow extends TableRow {
  template: A['DeletedTemplate']
}

/** Until when a deleted template is kept: while it's in the Trash, or, once removed, until the night it's destroyed */
export function keptUntil(template: A['DeletedTemplate']): string {
  if (template.state === 'deleted') return t('admin.deletedTemplates.inTrash')
  return template.destroyAfter === null ? t('admin.deletedTemplates.removedUndated') : formatDate(template.destroyAfter)
}

/** What each column sorts by, in the browser, as the server sends the short list whole, the most recently deleted first */
const KEYS: SortKeys<DeletedTemplateRow> = {
  name: ({ template }) => textKey(template.name),
  folders: ({ template }) => numberKey(template.folders),
  deletedBy: ({ template }) => textKey(template.deletedBy?.name),
  deletedAt: ({ template }) => timeKey(template.deletedAt),
  keptUntil: ({ template }) => (template.state === 'deleted' ? null : timeKey(template.destroyAfter)),
}

function deletedColumns(onRestore: (template: A['DeletedTemplate']) => void): TableColumn<DeletedTemplateRow>[] {
  const columns: TableColumn<DeletedTemplateRow>[] = [
    { id: 'name', name: t('admin.deletedTemplates.column.name'), isRowHeader: true, width: '2fr', minWidth: 160, cell: ({ template }) => <span className={people.cellText}>{template.name}</span> },
    { id: 'folders', name: t('admin.deletedTemplates.column.folders'), align: 'end', width: 100, cell: ({ template }) => formatCount(template.folders) },
    {
      id: 'deletedBy',
      name: t('admin.deletedTemplates.column.deletedBy'),
      width: '1fr',
      minWidth: 130,
      cell: ({ template }) => (template.deletedBy === null ? <span className={people.muted}>{t('admin.deletedTemplates.byUnknown')}</span> : <span className={people.cellText}>{template.deletedBy.name}</span>),
    },
    { id: 'deletedAt', name: t('admin.deletedTemplates.column.deletedAt'), newestFirst: true, width: 170, cell: ({ template }) => formatDateTime(template.deletedAt) },
    { id: 'keptUntil', name: t('admin.deletedTemplates.column.keptUntil'), width: '1fr', minWidth: 150, cell: ({ template }) => <span className={people.cellText}>{keptUntil(template)}</span> },
    {
      id: 'actions',
      name: t('admin.deletedTemplates.column.actions'),
      width: 110,
      cell: ({ template }) => (
        <Button aria-label={t('admin.deletedTemplates.restoreName', { name: template.name })} onPress={() => onRestore(template)}>
          {t('admin.deletedTemplates.restore')}
        </Button>
      ),
    },
  ]
  return columns.map((column) => ({ ...column, allowsSorting: column.id !== 'actions' }))
}

/**
 * Workspace Templates' Deleted tab (Stage 2 spec 7.12, 03-the-rest.html): each template in the Trash, deleted or removed
 * from it and not destroyed yet, with its folders, who deleted it, when, and until when it's kept; the most recently
 * deleted first, sorted by any column in the browser, as the list is short. Restore asks first, then puts it back in the
 * Templates Store with its folders (`POST /v1/admin/templates/deleted/{trashItemId}/restore`); a refusal, as for a name
 * another template now has, is said in the question in the rule's words, one restored or destroyed meanwhile (`404`)
 * closes the question with a toast that says so, and both tabs are read again either way. Once
 * the template restored has gone from the list, the focus its Restore had goes to the tab's heading.
 */
export function DeletedTemplates({ deleted }: { deleted: ReturnType<typeof useDeletedTemplates> }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const headingId = useId()
  const heading = useRef<HTMLHeadingElement>(null)
  const [restoring, setRestoring] = useState<A['DeletedTemplate']>()
  const [restored, setRestored] = useState<number>()
  const [sort, setSort] = useState<TableSort>()
  const onRestore = useCallback((template: A['DeletedTemplate']) => setRestoring(template), [])
  const columns = useMemo(() => deletedColumns(onRestore), [onRestore])
  const widths = useListWidths('deletedTemplates', columns)
  const rows = useMemo(
    () => sortByKeys((deleted.data ?? []).map((template): DeletedTemplateRow => ({ id: String(template.trashItemId), textValue: template.name, template })), sort, KEYS),
    [deleted.data, sort],
  )
  useFocusWhenGone(restoring === undefined && restored !== undefined && deleted.data !== undefined && !deleted.data.some((one) => one.trashItemId === restored), heading)

  async function restore(template: A['DeletedTemplate']) {
    try {
      await api.send<A['TemplateInfo']>('POST', apiPath`/v1/admin/templates/deleted/${template.trashItemId}/restore`)
      toast(t('admin.restoreTemplate.done', { name: template.name }))
      setRestored(template.trashItemId)
    } catch (failure) {
      // Restored or destroyed since the list was read: no refusal to show, so the question closes and the list follows
      if (!(failure instanceof ApiError && failure.status === 404)) throw failure
      toast(t('admin.restoreTemplate.gone', { name: template.name }))
      setRestored(template.trashItemId)
    } finally {
      // Refused or not, both tabs may have changed: another administrator restored it, or the nightly job destroyed it
      void queryClient.invalidateQueries({ queryKey: workspaceKeys.templates })
    }
  }

  return (
    <section aria-labelledby={headingId} className={own.deleted}>
      <h2 id={headingId} ref={heading} tabIndex={-1} className={own.heading}>
        {t('admin.deletedTemplates.title')}
      </h2>
      <p className={people.note}>{t('admin.deletedTemplates.about')}</p>
      {deleted.isError ? (
        <ErrorPanel error={deleted.error} onRetry={() => void deleted.refetch()} />
      ) : (
        <Table
          aria-labelledby={headingId}
          columns={columns}
          {...widths}
          sort={sort}
          onSort={setSort}
          rows={rows}
          selectionMode="none"
          empty={<p className={styles.empty}>{deleted.isPending ? t('common.loading') : t('admin.deletedTemplates.none')}</p>}
        />
      )}
      {restoring !== undefined && (
        <Confirm
          title={t('admin.restoreTemplate.title', { name: restoring.name })}
          confirm={t('admin.restoreTemplate.confirm')}
          run={() => restore(restoring)}
          onClose={() => setRestoring(undefined)}
        >
          <p className={people.line}>{t('admin.restoreTemplate.with', { name: restoring.name, folders: plural('folders', restoring.folders) })}</p>
        </Confirm>
      )}
    </section>
  )
}
