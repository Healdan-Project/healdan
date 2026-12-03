// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useId, useMemo, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { ErrorPanel, idFrom, numberKey, sortByKeys, sortSearch, textKey, type AddressSort, type SortKeys } from '@healdan/shell'
import { Button, formatCount, Icon, Table, type TableColumn, type TableRow, type TableSort } from '@healdan/ui'
import { templateHref } from '../addresses'
import { TemplateDialog } from '../templates/TemplateDialog'
import { useListSort, useListWidths } from '../lists/useListColumns'
import { t } from '../strings'
import { useTemplates } from '../workspace/queries'
import styles from '../clients/Clients.module.css'

type A = adminComponents['schemas']

interface TemplateRow extends TableRow {
  template: A['TemplateInfo']
}

/** What each column sorts by, in the browser, as the server sends every template at once */
const KEYS: SortKeys<TemplateRow> = {
  name: ({ template }) => textKey(template.name),
  folders: ({ template }) => numberKey(template.folders),
  matters: ({ template }) => numberKey(template.matters),
}

/** The list's own order, the server's */
const BY_NAME: TableSort = { column: 'name', direction: 'ascending' }

/** The address's parameters the list reads: its order */
export function templatesSearch(search: Record<string, unknown>): AddressSort {
  return sortSearch(search, Object.keys(KEYS))
}

/** The list's columns, built when it first draws, so the firm's own word for a matter heads the last */
function templateColumns(): TableColumn<TemplateRow>[] {
  const columns: TableColumn<TemplateRow>[] = [
    {
      id: 'name',
      name: t('admin.templates.column.name'),
      isRowHeader: true,
      width: '3fr',
      minWidth: 160,
      cell: ({ template }) => (
        <span className={styles.number}>
          <Icon name="template" />
          {template.name}
        </span>
      ),
    },
    { id: 'folders', name: t('admin.templates.column.folders'), align: 'end', width: 120, cell: ({ template }) => formatCount(template.folders) },
    { id: 'matters', name: t('admin.templates.column.matters'), align: 'end', width: 200, cell: ({ template }) => formatCount(template.matters) },
  ]
  return columns.map((column) => ({ ...column, allowsSorting: true }))
}

/**
 * Workspace Templates, at /admin/templates (spec 8.5): each template with its folders and the matters made from it, a
 * short list by name, sorted by any column, the order in the address. New Template makes one, empty or a copy, and opens its page; a row opens
 * its page. A fresh install's empty list says a template is needed before the first matter.
 */
export function TemplatesView({ search }: { search: AddressSort }) {
  const navigate = useNavigate()
  const headingId = useId()
  const templates = useTemplates()
  const [making, setMaking] = useState(false)
  const columns = useMemo(() => templateColumns(), [])
  const widths = useListWidths('templates', columns)
  const { sort, onSort } = useListSort(columns, BY_NAME, search)
  const rows = useMemo(
    () => sortByKeys((templates.data ?? []).map((template): TemplateRow => ({ id: String(template.id), textValue: template.name, template })), sort, KEYS),
    [templates.data, sort],
  )
  const empty = templates.isPending ? (
    t('common.loading')
  ) : (
    <div className={styles.form}>
      <p className={styles.empty}>{t('admin.templates.none')}</p>
      <p className={styles.empty}>{t('admin.templates.noneLine')}</p>
    </div>
  )

  return (
    <div className={styles.view}>
      <div className={styles.head}>
        <h1 id={headingId} className={styles.title}>
          {t('admin.templates.title')}
        </h1>
        <div className={styles.actions}>
          <Button variant="default" onPress={() => setMaking(true)}>
            <Icon name="plus" size={14} /> {t('admin.templates.new')}
          </Button>
        </div>
      </div>
      {templates.isError ? (
        <ErrorPanel error={templates.error} onRetry={() => void templates.refetch()} />
      ) : (
        <Table
          aria-labelledby={headingId}
          columns={columns}
          {...widths}
          sort={sort}
          onSort={onSort}
          rows={rows}
          selectionMode="none"
          onOpen={(key) => {
            const id = idFrom(key)
            if (id !== undefined) void navigate({ href: templateHref(id) })
          }}
          empty={empty}
        />
      )}
      {making && <TemplateDialog onSaved={(made) => void navigate({ href: templateHref(made.id) })} onClose={() => setMaking(false)} />}
    </div>
  )
}
