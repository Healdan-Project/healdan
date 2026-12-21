// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { folderColumnNames, STANDARD_FOLDER_COLUMNS, useApi } from '@healdan/shell'
import { Button, ColumnsChooser, PlainTable, TableBox } from '@healdan/ui'
import { Refusal } from '../forms/Refusal'
import { t } from '../strings'
import { changeProperties } from './queries'
import styles from './Properties.module.css'

type A = adminComponents['schemas']

/**
 * List Columns (spec §7): the Classes on the left, each Standard or with its count of columns, the chosen Class's
 * chooser on the right, with Use Standard and a preview of the headings. A Class on Standard shows the standard columns
 * ticked and the first change sends the whole list; every change is made at once and answers the page, with no Save.
 */
export function ListColumns({ page }: { page: A['PropertiesPage'] }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const classesId = useId()
  const editId = useId()
  const [chosen, setChosen] = useState<string>()
  const [failure, setFailure] = useState<{ error: unknown; scope: string }>()
  const classes = page.classes
  const current = classes.find((one) => one.name === chosen) ?? classes[0]

  if (current === undefined) {
    return (
      <div className={styles.columns}>
        <p className={styles.hint}>{t('admin.settings.properties.classes.none')}</p>
      </div>
    )
  }

  const offered = folderColumnNames()
  const nameOf = (id: string) => offered.find((column) => column.id === id)?.name
  // The columns the Class's folders start with: its own, or the standard ones while it has none
  const list: string[] = current.columns ?? [...STANDARD_FOLDER_COLUMNS]
  const shown = list.filter((id) => nameOf(id) !== undefined)

  /** Sends a change, which answers the page; a refusal is said and the lists stay as last answered */
  const send = async (make: () => ReturnType<typeof changeProperties>) => {
    const scope = current.name
    setFailure(undefined)
    try {
      await make()
    } catch (error) {
      setFailure({ error, scope })
    }
  }
  const query = { class: current.name }
  const setColumns = (columns: string[]) =>
    send(() => changeProperties(api, queryClient, 'PUT', '/v1/admin/properties/classes/columns', { columns } as A['PropertyColumns'], query))
  const clear = () => send(() => changeProperties(api, queryClient, 'DELETE', '/v1/admin/properties/classes/columns', undefined, query))

  /** The list with the column at the place `to` among those shown, as the lists' own layout moves one */
  const moved = (id: string, to: number) => {
    const others = shown.filter((one) => one !== id)
    const at = Math.min(Math.max(to, 1), others.length)
    return [...others.slice(0, at), id, ...others.slice(at)]
  }

  return (
    <div className={styles.columns}>
      <section className={styles.column} aria-labelledby={classesId}>
        <div className={styles.head}>
          <h2 id={classesId} className={styles.heading}>
            {t('admin.settings.properties.classes.title')}
          </h2>
        </div>
        <TableBox>
          <PlainTable className={styles.table} aria-label={t('admin.settings.properties.columns.classes')} wrap="never">
            <thead>
              <tr>
                <th scope="col">{t('admin.settings.properties.columns.classes')}</th>
                <th scope="col">{t('admin.settings.properties.tab.columns')}</th>
              </tr>
            </thead>
            <tbody>
              {classes.map((one) => (
                <tr key={one.name}>
                  <td className={styles.name}>
                    <button type="button" className={styles.choose} aria-pressed={one.name === current.name} onClick={() => setChosen(one.name)}>
                      {one.name}
                    </button>
                  </td>
                  <td>{one.columns === null ? t('admin.settings.properties.columns.standard') : t('admin.settings.properties.columns.count', { count: one.columns.length })}</td>
                </tr>
              ))}
            </tbody>
          </PlainTable>
        </TableBox>
      </section>

      <section className={styles.column} aria-labelledby={editId}>
        <div className={styles.head}>
          <h2 id={editId} className={styles.heading}>
            {current.name}
          </h2>
          <Button onPress={() => void clear()} isDisabled={current.columns === null}>
            {t('admin.settings.properties.columns.useStandard')}
          </Button>
        </div>
        <p className={styles.hint}>{t('admin.settings.properties.columns.hint')}</p>
        <ColumnsChooser
          offered={offered}
          shown={shown}
          onShow={(id) => void setColumns([...shown, id])}
          onHide={(id) => void setColumns(shown.filter((one) => one !== id))}
          onMove={(id, to) => void setColumns(moved(id, to))}
        />
        <p className={styles.preview}>
          <span className={styles.previewName}>{t('admin.settings.properties.columns.preview')}</span>
          {shown.map((id) => nameOf(id)).join(' | ')}
        </p>
        <Refusal failure={failure?.scope === current.name ? failure.error : undefined} />
      </section>
    </div>
  )
}
