// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId, useRef } from 'react'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { plural, t } from '../strings'
import { changeProperties } from './queries'
import styles from './Properties.module.css'

type A = adminComponents['schemas']

/**
 * The question before a property's hidden values, or one choice's, are removed: it names the choice and how many
 * documents and folders lose a value, and that it can't be undone, sends the DELETE, and closes once the page is back,
 * so a removal they blocked can be tried again. `onCleared` follows `onClose` once the values are gone, not on Cancel.
 */
export function ClearHidden({ property, choice, count, onClose, onCleared }: ClearHiddenProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const cleared = useRef(false)
  const { label } = property
  return (
    <Confirm
      title={t('admin.settings.properties.property.clearHidden.title')}
      confirm={t('admin.settings.properties.property.clearHidden.confirm')}
      run={async () => {
        await changeProperties(api, queryClient, 'DELETE', '/v1/admin/properties/custom/hidden', undefined, { name: property.name, choice })
        cleared.current = true
      }}
      onClose={() => {
        onClose()
        if (cleared.current) onCleared()
      }}
    >
      <p>
        {choice === undefined
          ? plural('admin.settings.properties.property.clearHidden.body', count, { label })
          : plural('admin.settings.properties.property.clearHidden.choiceBody', count, { label, choice })}
      </p>
    </Confirm>
  )
}

export interface ClearHiddenProps {
  property: A['CustomProperty']
  choice?: string
  count: number
  onClose: () => void
  onCleared: () => void
}

export interface HiddenHoldersProps {
  /** How many documents and folders hold a value, or the choice, hidden */
  count: number
  /** How many values a clear would delete now; with none there is no button, and it says why */
  clearable: number
  /** The choice that is counted and that the button clears, which the line and its name say; none for every value */
  choice?: string
  /** Applies To has changes not saved, which a clear, acting on the stored Classes, would not heed */
  unsaved?: boolean
  onClear: () => void
}

/** The hidden values that block a removal, and Clear Hidden Values… where any of them can be cleared */
export function HiddenHolders({ count, clearable, choice, unsaved = false, onClear }: HiddenHoldersProps) {
  const id = useId()
  return (
    <div className={styles.hidden}>
      <p id={id}>
        {choice === undefined
          ? plural('admin.settings.properties.property.hiddenValues', count)
          : plural('admin.settings.properties.property.hiddenHolders', count, { choice })}
      </p>
      {clearable === 0 ? (
        <p>{plural('admin.settings.properties.property.hiddenKept', count)}</p>
      ) : (
        <>
          <Button
            aria-describedby={unsaved ? `${id} ${id}-first` : id}
            aria-label={choice === undefined ? undefined : t('admin.settings.properties.property.clearHiddenName', { choice })}
            isDisabled={unsaved}
            onPress={onClear}
          >
            {t('admin.settings.properties.property.clearHidden')}
          </Button>
          {unsaved && <p id={`${id}-first`}>{t('admin.settings.properties.property.saveFirst')}</p>}
        </>
      )}
    </div>
  )
}
