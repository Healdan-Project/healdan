// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { ApiError, type adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button, formatCount, Icon, PlainTable, StatusDot, TableBox, toast, VisuallyHidden } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { Refusal } from '../forms/Refusal'
import { plural, t } from '../strings'
import { appliesToText, hiddenCount } from './appliesTo'
import { ClearHidden, HiddenHolders } from './ClearHidden'
import { MoveButtons, useOrdering } from './order'
import { PropertyDialog } from './PropertyDialog'
import { changeProperties, inUseOf, kindLabel } from './queries'
import styles from './Properties.module.css'

type A = adminComponents['schemas']

type Open = { kind: 'add' } | { kind: 'edit'; target: A['CustomProperty'] } | { kind: 'remove'; target: A['CustomProperty'] }

/**
 * Custom Properties (spec 7.7 and the mockup): the properties the firm adds, each with its kind, a List's choices and how
 * many documents hold a value of it, in the order the forms show them, reordered by drag or by Move Up and Move Down; Add
 * Property and each one's Edit…, whose dialog offers Remove only where nothing holds a value (`held`), asking first.
 */
export function CustomList({ page }: { page: A['PropertiesPage'] }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const [open, setOpen] = useState<Open>()
  // Whether the removal asked about was refused as in use, and whether Clear Hidden Values… is asking over it
  const [refused, setRefused] = useState(false)
  const [clearing, setClearing] = useState(false)
  // Counts the clears, to ask a removal afresh after one: the refusal goes, and the question takes the focus
  const [cleared, setCleared] = useState(0)
  const custom = page.custom
  // The property the open dialog is of, as the page has it now
  const target = open === undefined || open.kind === 'add' ? undefined : (custom.find((one) => one.name === open.target.name) ?? open.target)
  const labelOf = (name: string) => custom.find((one) => one.name === name)?.label ?? name
  const ordering = useOrdering(
    custom.map((one) => one.name),
    labelOf,
    async (names) =>
      (await changeProperties(api, queryClient, 'PUT', '/v1/admin/properties/custom/order', { names } satisfies A['PropertyOrder'])).custom.map((one) => one.name),
  )

  return (
    <div>
      <div className={styles.head}>
        <p className={styles.about}>{t('admin.settings.properties.custom.about')}</p>
        <Button onPress={() => setOpen({ kind: 'add' })}>
          <Icon name="plus" size={14} /> {t('admin.settings.properties.custom.add')}
        </Button>
      </div>
      {custom.length === 0 ? (
        <p className={styles.hint}>{t('admin.settings.properties.custom.none')}</p>
      ) : (
        <TableBox>
          <PlainTable className={styles.table} aria-label={t('admin.settings.properties.tab.custom')} wrap="never">
            <thead>
              <tr>
                <th scope="col">{t('admin.settings.properties.custom.name')}</th>
                <th scope="col">{t('admin.settings.properties.custom.kind')}</th>
                <th scope="col">{t('admin.settings.properties.custom.appliesTo')}</th>
                <th scope="col">{t('admin.settings.properties.custom.choices')}</th>
                <th scope="col" className={styles.number}>
                  {t('admin.settings.properties.custom.documents')}
                </th>
                <th scope="col">{t('admin.settings.properties.order')}</th>
                <th scope="col">
                  <VisuallyHidden>{t('admin.settings.properties.actions')}</VisuallyHidden>
                </th>
              </tr>
            </thead>
            <tbody>
              {custom.map((one, index) => (
                <tr key={one.name} {...ordering.rowProps(one.name, index)}>
                  <td className={styles.name}>{one.label}</td>
                  <td>{kindLabel(one.kind)}</td>
                  <td className={styles.choices}>
                    {one.classes?.length === 0 ? <StatusDot status="attention">{appliesToText(one, page.classes)}</StatusDot> : appliesToText(one, page.classes)}
                  </td>
                  <td className={styles.choices}>{one.kind === 'LIST' ? one.choices.map((choice) => choice.name).join(', ') : t('admin.settings.properties.custom.noChoices')}</td>
                  <td className={styles.number}>{formatCount(one.documents)}</td>
                  <td>
                    <MoveButtons id={one.name} name={one.label} index={index} count={custom.length} ordering={ordering} />
                  </td>
                  <td>
                    <Button variant="quiet" aria-label={t('admin.settings.properties.editName', { name: one.label })} onPress={() => setOpen({ kind: 'edit', target: one })}>
                      {t('admin.settings.properties.edit')}
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </PlainTable>
        </TableBox>
      )}
      <Refusal failure={ordering.failure} />
      {custom.length > 1 && <p className={styles.hint}>{t('admin.settings.properties.dragHint')}</p>}

      {open?.kind === 'add' && <PropertyDialog classes={page.classes} onClose={() => setOpen(undefined)} />}
      {open?.kind === 'edit' && (
        <PropertyDialog
          property={target}
          classes={page.classes}
          onClose={() => setOpen(undefined)}
          onRemove={() => {
            setRefused(false)
            setOpen({ kind: 'remove', target: target! })
          }}
        />
      )}
      {open?.kind === 'remove' && (
        <Confirm
          key={cleared}
          title={t('admin.settings.properties.removeProperty.title', { name: open.target.label })}
          confirm={t('admin.settings.properties.removeConfirm')}
          run={async () => {
            try {
              await changeProperties(api, queryClient, 'DELETE', '/v1/admin/properties/custom', undefined, { name: open.target.name })
            } catch (error) {
              if (error instanceof ApiError && error.code === 'in-use') setRefused(true)
              throw inUseOf(error, open.target.label)
            }
            toast(t('admin.settings.properties.removed', { name: open.target.label }))
          }}
          onClose={() => setOpen(undefined)}
        >
          <p>{t('admin.settings.properties.removeProperty.what')}</p>
          {refused && hiddenCount(target!) > 0 && (
            <HiddenHolders said={plural('admin.settings.properties.property.hiddenValues', hiddenCount(target!))} clearable={target!.hiddenClearable} onClear={() => setClearing(true)} />
          )}
        </Confirm>
      )}
      {open?.kind === 'remove' && clearing && (
        <ClearHidden
          property={target!}
          count={target!.hiddenClearable}
          onClose={() => setClearing(false)}
          onCleared={() => {
            setRefused(false)
            setCleared((n) => n + 1)
          }}
        />
      )}
    </div>
  )
}
