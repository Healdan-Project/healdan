// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId, useLayoutEffect, useRef, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { folderColumnNames, STANDARD_FOLDER_COLUMNS, useApi, useRefusalFor } from '@healdan/shell'
import { Button, ColumnsChooser, PlainTable, TableBox, toast } from '@healdan/ui'
import { Refusal } from '../forms/Refusal'
import { plural, t } from '../strings'
import { changeProperties, propertiesKeys } from './queries'
import styles from './Properties.module.css'

type A = adminComponents['schemas']

/** A Class's columns as drawn: its own list, or null for Standard */
type Layout = string[] | null

/**
 * List Columns (spec §7): the Classes on the left, each Standard or with its count of columns, the chosen Class's
 * chooser on the right, with Use Standard and a preview of the headings. The chooser offers the built-in columns and the
 * Class's own properties (`propertyColumns`). A Class on Standard shows the standard columns
 * ticked and the first change sends the whole list; every change is made at once and answers the page, with no Save.
 *
 * A change is drawn at once, from a draft kept per Class over the server's list, and every request carries the Class's
 * whole list, so only its latest draft waits. The tab has one sender for every Class, one request at a time, so no two
 * answers, each the whole page, can arrive out of order. Once a Class's last answer is in, its draft goes, as the answered
 * page holds it. A refusal drops the Class's draft and what waited, so the lists show what the server last answered, and is
 * said under that Class until its next change or another Class is chosen; one for a Class that isn't on screen, as when
 * another was chosen or the tab left meanwhile, is said in a toast that names it.
 */
export function ListColumns({ page }: { page: A['PropertiesPage'] }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const refusalFor = useRefusalFor()
  const classesId = useId()
  const editId = useId()
  const [chosen, setChosen] = useState<string>()
  const [drafts, setDrafts] = useState<ReadonlyMap<string, Layout>>(new Map())
  const [failure, setFailure] = useState<{ error: unknown; scope: string }>()
  // The Classes whose change waits to be sent, each with its latest layout, and whether the sender is at work
  const waiting = useRef(new Map<string, Layout>())
  const sending = useRef(false)
  // The page as the cache holds it now: an answer is there before the page is drawn again with it, so a draft dropped at the
  // answer is never drawn over by the list from before, which would take the focused column out of the page
  const classes = (queryClient.getQueryData<A['PropertiesPage']>(propertiesKeys.page) ?? page).classes
  const current = classes.find((one) => one.name === chosen) ?? classes[0]
  // The Class chosen has gone from the page: the first is shown, and nothing stays chosen (set while drawing)
  if (chosen !== undefined && !classes.some((one) => one.name === chosen)) setChosen(undefined)
  // The Class on screen, none once the tab is left: where a failure can be said beside its lists
  const onScreen = useRef<string>(undefined)
  const currentName = current?.name
  useLayoutEffect(() => {
    onScreen.current = currentName
    return () => {
      onScreen.current = undefined
    }
  }, [currentName])

  if (current === undefined) {
    return (
      <div className={styles.columns}>
        <p className={styles.hint}>{t('admin.settings.properties.classes.none')}</p>
      </div>
    )
  }

  // The built-in columns, then the Class's properties under a heading of their own, named by their labels
  const propertiesOf = t('admin.settings.properties.columns.propertiesOf', { class: current.name })
  const offered = [...folderColumnNames(), ...current.propertyColumns.map(({ id, label }) => ({ id, name: label, group: propertiesOf }))]
  const nameOf = (id: string) => offered.find((column) => column.id === id)?.name
  /** A Class's columns as drawn: its draft, or the server's list */
  const layoutOf = (one: A['PropertyClass']): Layout => (drafts.has(one.name) ? drafts.get(one.name)! : one.columns)
  const layout = layoutOf(current)
  // The columns the Class's folders start with: its own, or the standard ones while it has none
  const shown = (layout ?? [...STANDARD_FOLDER_COLUMNS]).filter((id) => nameOf(id) !== undefined)

  const withoutDraft = (scope: string) =>
    setDrafts((before) => {
      if (!before.has(scope)) return before
      const after = new Map(before)
      after.delete(scope)
      return after
    })

  /** Sends what waits, one Class's latest layout at a time, until nothing does; a refusal drops what its Class had waiting */
  const send = async () => {
    if (sending.current) return
    sending.current = true
    for (let next = waiting.current.entries().next().value; next !== undefined; next = waiting.current.entries().next().value) {
      const [scope, layout] = next
      waiting.current.delete(scope)
      const query = { class: scope }
      try {
        if (layout === null) await changeProperties(api, queryClient, 'DELETE', '/v1/admin/properties/classes/columns', undefined, query)
        else await changeProperties(api, queryClient, 'PUT', '/v1/admin/properties/classes/columns', { columns: layout } as A['PropertyColumns'], query)
      } catch (error) {
        waiting.current.delete(scope)
        if (onScreen.current === scope) setFailure({ error, scope })
        else toast(t('admin.settings.properties.columns.failed', { name: scope, reason: refusalFor(error) }))
      }
      if (!waiting.current.has(scope)) withoutDraft(scope)
    }
    sending.current = false
  }

  /** A change to the chosen Class: drawn at once, and sent now or once the requests before it are answered */
  const change = (next: Layout) => {
    const scope = current.name
    setDrafts((before) => new Map(before).set(scope, next))
    setFailure((before) => (before?.scope === scope ? undefined : before))
    waiting.current.set(scope, next)
    void send()
  }

  /** The list with the column at the place `to` among those shown, as the lists' own layout moves one */
  const moved = (id: string, to: number) => {
    const others = shown.filter((one) => one !== id)
    const at = Math.min(Math.max(to, 1), others.length)
    return [...others.slice(0, at), id, ...others.slice(at)]
  }

  const choose = (name: string) => {
    setChosen(name)
    // A refusal stays with its Class: choosing another lets it go
    setFailure((before) => (before?.scope === name ? before : undefined))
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
              {classes.map((one) => {
                const own = layoutOf(one)
                return (
                  <tr key={one.name}>
                    <td className={styles.name}>
                      <button type="button" className={styles.choose} aria-pressed={one.name === current.name} onClick={() => choose(one.name)}>
                        {one.name}
                      </button>
                    </td>
                    <td>{own === null ? t('admin.settings.properties.columns.standard') : plural('admin.settings.properties.columns.count', own.length)}</td>
                  </tr>
                )
              })}
            </tbody>
          </PlainTable>
        </TableBox>
      </section>

      <section className={styles.column} aria-labelledby={editId}>
        <div className={styles.head}>
          <h2 id={editId} className={styles.heading}>
            {current.name}
          </h2>
          <Button onPress={() => change(null)} isDisabled={layout === null}>
            {t('admin.settings.properties.columns.useStandard')}
          </Button>
        </div>
        <p className={styles.hint}>{t('admin.settings.properties.columns.hint')}</p>
        {/* One chooser per Class, so the column chosen to move (the chooser's own) isn't carried to the next Class */}
        <ColumnsChooser
          key={current.name}
          offered={offered}
          shown={shown}
          onShow={(id) => change(shown.includes(id) ? shown : [...shown, id])}
          onHide={(id) => change(shown.filter((one) => one !== id))}
          onMove={(id, to) => change(moved(id, to))}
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
