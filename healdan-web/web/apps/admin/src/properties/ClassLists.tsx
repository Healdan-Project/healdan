// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { useId, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, formatCount, Icon, IconButton, PlainTable, SectionHeading, TableBox, Tag, toast, VisuallyHidden } from '@healdan/ui'
import { routes } from '../addresses'
import { Confirm } from '../dialogs/Confirm'
import { Refusal } from '../forms/Refusal'
import { t } from '../strings'
import { MoveButtons, useOrdering } from './order'
import { changeProperties, inUseOf } from './queries'
import { RenameDialog } from './RenameDialog'
import styles from './Properties.module.css'

type A = adminComponents['schemas']

/** What a dialog of the tab is open on */
type Open =
  | { kind: 'addClass' }
  | { kind: 'renameClass'; target: A['PropertyClass'] }
  | { kind: 'removeClass'; target: A['PropertyClass'] }
  | { kind: 'addSubclass'; docClass: string }
  | { kind: 'renameSubclass'; docClass: string; target: A['PropertyWord'] }
  | { kind: 'removeSubclass'; docClass: string; target: A['PropertyWord'] }

/**
 * Class and Subclass (spec 7.7 and the mockup): the Classes on the left, each with how many Subclasses and documents it
 * has and which is the default, the chosen Class's Subclasses on the right. Add, rename and reorder by drag, or by Move Up
 * and Move Down; Remove only where nothing holds the word (`held`) and, for a Class, where it isn't the Default Class,
 * which Firm Settings sets, as the page says. Every change is made at once and answers the page.
 */
export function ClassLists({ page }: { page: A['PropertiesPage'] }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const classesId = useId()
  const subclassesId = useId()
  const [chosen, setChosen] = useState<string>()
  const [open, setOpen] = useState<Open>()
  const classes = page.classes
  // The Class chosen, or the first while none is, or the one chosen has gone
  const current = classes.find((one) => one.name === chosen) ?? classes[0]

  const change = (method: 'POST' | 'PUT' | 'DELETE', path: Parameters<typeof changeProperties>[3], body?: object, query?: Parameters<typeof changeProperties>[5]) =>
    changeProperties(api, queryClient, method, path, body, query)

  const classOrder = useOrdering(
    classes.map((one) => one.name),
    (name) => name,
    async (names) => (await change('PUT', '/v1/admin/properties/classes/order', { names } satisfies A['PropertyOrder'])).classes.map((one) => one.name),
  )
  const subclasses = current?.subclasses ?? []
  const subclassOrder = useOrdering(
    subclasses.map((one) => one.name),
    (name) => name,
    async (names) => {
      const saved = await change('PUT', '/v1/admin/properties/subclasses/order', { names } satisfies A['PropertyOrder'], { class: current!.name })
      return saved.classes.find((one) => one.name === current!.name)?.subclasses.map((one) => one.name) ?? names
    },
    // One hook for every Class's Subclasses: a refusal or a move's focus is the Class's it was of
    current?.name,
  )

  return (
    <div className={styles.columns}>
      <section className={styles.column} aria-labelledby={classesId}>
        <div className={styles.head}>
          <SectionHeading id={classesId} className={styles.heading}>
            {t('admin.settings.properties.classes.title')}
          </SectionHeading>
          <Button onPress={() => setOpen({ kind: 'addClass' })}>
            <Icon name="plus" size={14} /> {t('admin.settings.properties.classes.add')}
          </Button>
        </div>
        {classes.length === 0 ? (
          <p className={styles.hint}>{t('admin.settings.properties.classes.none')}</p>
        ) : (
          <TableBox>
            <PlainTable className={styles.table} aria-labelledby={classesId} wrap="never">
              <thead>
                <tr>
                  <th scope="col">{t('admin.settings.properties.classes.class')}</th>
                  <th scope="col" className={styles.number}>
                    {t('admin.settings.properties.classes.subclasses')}
                  </th>
                  <th scope="col" className={styles.number}>
                    {t('admin.settings.properties.documents')}
                  </th>
                  <th scope="col">{t('admin.settings.properties.order')}</th>
                  <th scope="col">
                    <VisuallyHidden>{t('admin.settings.properties.actions')}</VisuallyHidden>
                  </th>
                </tr>
              </thead>
              <tbody>
                {classes.map((one, index) => (
                  <tr key={one.name} {...classOrder.rowProps(one.name, index)}>
                    <td className={styles.name}>
                      <button
                        type="button"
                        className={styles.choose}
                        aria-pressed={one.name === current?.name}
                        draggable={false}
                        onClick={() => setChosen(one.name)}
                      >
                        {one.name}
                      </button>
                      {one.isDefault && (
                        <>
                          {' '}
                          <Tag>{t('admin.settings.properties.default')}</Tag>
                        </>
                      )}
                    </td>
                    <td className={styles.number}>{formatCount(one.subclasses.length)}</td>
                    <td className={styles.number}>{formatCount(one.documents)}</td>
                    <td>
                      <MoveButtons id={one.name} name={one.name} index={index} count={classes.length} ordering={classOrder} />
                    </td>
                    <td>
                      {!one.held && !one.isDefault && (
                        <IconButton
                          size="small"
                          variant="quiet"
                          icon="close"
                          label={t('admin.settings.properties.removeName', { name: one.name })}
                          onPress={() => setOpen({ kind: 'removeClass', target: one })}
                        />
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </PlainTable>
          </TableBox>
        )}
        <Refusal failure={classOrder.failure} />
      </section>

      {current !== undefined && (
        <section className={styles.column} aria-labelledby={subclassesId}>
          <div className={styles.head}>
            <SectionHeading id={subclassesId} className={styles.heading}>
              {t('admin.settings.properties.subclasses.title', { name: current.name })}
            </SectionHeading>
            <Button onPress={() => setOpen({ kind: 'renameClass', target: current })}>{t('admin.settings.properties.renameClass')}</Button>
            <Button onPress={() => setOpen({ kind: 'addSubclass', docClass: current.name })}>
              <Icon name="plus" size={14} /> {t('admin.settings.properties.subclasses.add')}
            </Button>
          </div>
          {current.isDefault && (
            <p className={styles.hint}>
              {t('admin.settings.properties.defaultNote', { name: current.name })}{' '}
              <Link to={routes.settingsFirm} className={styles.link}>
                {t('admin.settings.properties.firmLink')}
              </Link>
            </p>
          )}
          {subclasses.length === 0 ? (
            <p className={styles.hint}>{t('admin.settings.properties.subclasses.none', { name: current.name })}</p>
          ) : (
            <TableBox>
              <PlainTable className={styles.table} aria-labelledby={subclassesId} wrap="never">
                <thead>
                  <tr>
                    <th scope="col">{t('admin.settings.properties.subclasses.subclass')}</th>
                    <th scope="col" className={styles.number}>
                      {t('admin.settings.properties.documents')}
                    </th>
                    <th scope="col">{t('admin.settings.properties.order')}</th>
                    <th scope="col">
                      <VisuallyHidden>{t('admin.settings.properties.actions')}</VisuallyHidden>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {subclasses.map((one, index) => (
                    <tr key={one.name} {...subclassOrder.rowProps(one.name, index)}>
                      <td className={styles.name}>{one.name}</td>
                      <td className={styles.number}>{formatCount(one.documents)}</td>
                      <td>
                        <MoveButtons id={one.name} name={one.name} index={index} count={subclasses.length} ordering={subclassOrder} />
                      </td>
                      <td>
                        <div className={styles.actions}>
                          <IconButton
                            size="small"
                            variant="quiet"
                            icon="edit"
                            label={t('admin.settings.properties.renameName', { name: one.name })}
                            onPress={() => setOpen({ kind: 'renameSubclass', docClass: current.name, target: one })}
                          />
                          {!one.held && (
                            <IconButton
                              size="small"
                              variant="quiet"
                              icon="close"
                              label={t('admin.settings.properties.removeName', { name: one.name })}
                              onPress={() => setOpen({ kind: 'removeSubclass', docClass: current.name, target: one })}
                            />
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </PlainTable>
            </TableBox>
          )}
          <Refusal failure={subclassOrder.failure} />
        </section>
      )}

      <p className={`${styles.hint} ${styles.wide}`}>
        {t('admin.settings.properties.classes.hint')} {t('admin.settings.properties.dragHint')}
      </p>

      {open?.kind === 'addClass' && (
        <RenameDialog
          title={t('admin.settings.properties.addClass.title')}
          note={t('admin.settings.properties.nameNote')}
          submit={async (name) => {
            await change('POST', '/v1/admin/properties/classes', { name } satisfies A['PropertyName'])
            setChosen(name)
            toast(t('admin.settings.properties.added', { name }))
          }}
          onClose={() => setOpen(undefined)}
        />
      )}
      {open?.kind === 'renameClass' && (
        <RenameDialog
          title={t('admin.settings.properties.renameClass.title', { name: open.target.name })}
          current={open.target.name}
          documents={open.target.documents}
          note={t('admin.settings.properties.nameNote')}
          submit={async (name) => {
            await change('PUT', '/v1/admin/properties/classes', { name } satisfies A['PropertyName'], { class: open.target.name })
            setChosen(name)
            toast(t('admin.settings.properties.renamed', { from: open.target.name, to: name }))
          }}
          onClose={() => setOpen(undefined)}
        />
      )}
      {open?.kind === 'addSubclass' && (
        <RenameDialog
          title={t('admin.settings.properties.addSubclass.title', { name: open.docClass })}
          note={t('admin.settings.properties.subclassNote')}
          submit={async (name) => {
            await change('POST', '/v1/admin/properties/subclasses', { name } satisfies A['PropertyName'], { class: open.docClass })
            toast(t('admin.settings.properties.added', { name }))
          }}
          onClose={() => setOpen(undefined)}
        />
      )}
      {open?.kind === 'renameSubclass' && (
        <RenameDialog
          title={t('admin.settings.properties.renameSubclass.title', { name: open.target.name })}
          current={open.target.name}
          documents={open.target.documents}
          note={t('admin.settings.properties.subclassNote')}
          submit={async (name) => {
            await change('PUT', '/v1/admin/properties/subclasses', { name } satisfies A['PropertyName'], { class: open.docClass, subclass: open.target.name })
            toast(t('admin.settings.properties.renamed', { from: open.target.name, to: name }))
          }}
          onClose={() => setOpen(undefined)}
        />
      )}
      {open?.kind === 'removeClass' && (
        <Confirm
          title={t('admin.settings.properties.removeClass.title', { name: open.target.name })}
          confirm={t('admin.settings.properties.removeConfirm')}
          run={async () => {
            try {
              await change('DELETE', '/v1/admin/properties/classes', undefined, { class: open.target.name })
            } catch (error) {
              throw inUseOf(error, open.target.name)
            }
            toast(t('admin.settings.properties.removed', { name: open.target.name }))
          }}
          onClose={() => setOpen(undefined)}
        >
          <p>{t('admin.settings.properties.removeClass.what')}</p>
        </Confirm>
      )}
      {open?.kind === 'removeSubclass' && (
        <Confirm
          title={t('admin.settings.properties.removeSubclass.title', { name: open.target.name })}
          confirm={t('admin.settings.properties.removeConfirm')}
          run={async () => {
            try {
              await change('DELETE', '/v1/admin/properties/subclasses', undefined, { class: open.docClass, subclass: open.target.name })
            } catch (error) {
              throw inUseOf(error, open.target.name)
            }
            toast(t('admin.settings.properties.removed', { name: open.target.name }))
          }}
          onClose={() => setOpen(undefined)}
        >
          <p>{t('admin.settings.properties.removeWord.what')}</p>
        </Confirm>
      )}
    </div>
  )
}
