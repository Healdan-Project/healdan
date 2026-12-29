// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useId, useMemo, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { ErrorPanel, idFrom, numberKey, sortByKeys, sortSearch, textKey, type AddressSort, type SortKeys } from '@healdan/shell'
import { Button, formatCount, Icon, PageHead, Table, type TableColumn, type TableRow, type TableSort, Tabs } from '@healdan/ui'
import { routes, templateHref } from '../addresses'
import { DeletedTemplates } from '../templates/DeletedTemplates'
import { TemplateDialog } from '../templates/TemplateDialog'
import { useTemplateMenu } from '../templates/useTemplateMenu'
import { useListSort, useListWidths } from '../lists/useListColumns'
import { t } from '../strings'
import { useDeletedTemplates, useTemplates } from '../workspace/queries'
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

/** No templates yet, the same at every render */
const NONE: A['TemplateInfo'][] = []

/** The list's own order, the server's */
const BY_NAME: TableSort = { column: 'name', direction: 'ascending' }

/** What Workspace Templates' address holds: the list's order, and the tab open, when it isn't Templates */
export interface TemplatesSearch extends AddressSort {
  tab?: 'deleted'
}

/** The address's parameters the screen reads: the list's order, and Deleted (Stage 2 spec 7.12); anything else is left out */
export function templatesSearch(search: Record<string, unknown>): TemplatesSearch {
  return { ...sortSearch(search, Object.keys(KEYS)), ...(search.tab === 'deleted' ? { tab: 'deleted' as const } : {}) }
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
 * its page. A fresh install's empty list says a template is needed before the first matter. A second tab, Deleted
 * (`?tab=deleted`, Stage 2 spec 7.12), lists the templates in the Trash, each with Restore; each tab is named with its
 * count, so both lists are read whichever is open.
 */
export function TemplatesView({ search }: { search: TemplatesSearch }) {
  const navigate = useNavigate()
  const headingId = useId()
  const templates = useTemplates()
  const deleted = useDeletedTemplates()
  const [making, setMaking] = useState(false)
  const columns = useMemo(() => templateColumns(), [])
  const widths = useListWidths('templates', columns)
  const { sort, onSort } = useListSort(columns, BY_NAME, search)
  const menu = useTemplateMenu(templates.data ?? NONE)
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
      <PageHead
        title={t('admin.templates.title')}
        titleId={headingId}
        actions={
          <Button variant="default" onPress={() => setMaking(true)}>
            <Icon name="plus" size={14} /> {t('admin.templates.new')}
          </Button>
        }
      />
      <Tabs
        label={t('admin.templates.tabs')}
        fill
        selected={search.tab ?? 'templates'}
        // A tab isn't a step of its own; the list's order stays in the address
        onSelect={(next) => void navigate({ to: routes.templates, search: (prev) => ({ ...prev, tab: next === 'deleted' ? 'deleted' : undefined }), replace: true })}
        tabs={[
          {
            id: 'templates',
            label: templates.data === undefined ? t('admin.templates.tab.templatesUncounted') : t('admin.templates.tab.templates', { count: templates.data.length }),
            content: templates.isError ? (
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
                contextMenu={menu.contextMenu}
                onOpen={(key) => {
                  const id = idFrom(key)
                  if (id !== undefined) void navigate({ href: templateHref(id) })
                }}
                empty={empty}
              />
            ),
          },
          { id: 'deleted', label: deleted.data === undefined ? t('admin.templates.tab.deletedUncounted') : t('admin.templates.tab.deleted', { count: deleted.data.length }), content: <DeletedTemplates deleted={deleted} /> },
        ]}
      />
      {menu.dialogs}
      {making && <TemplateDialog onSaved={(made) => void navigate({ href: templateHref(made.id) })} onClose={() => setMaking(false)} />}
    </div>
  )
}
