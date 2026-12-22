// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useId } from 'react'
import type { adminComponents } from '@healdan/api'
import { useApi } from '@healdan/shell'
import { Button } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { plural, t } from '../strings'
import { changeProperties } from './queries'
import styles from './Properties.module.css'

type A = adminComponents['schemas']

/**
 * The question before a property's hidden values, or one choice's, are removed: it names how many documents and folders
 * lose them and that it can't be undone, sends the DELETE, and closes once the page is back, so a removal they blocked
 * can be tried again.
 */
export function ClearHidden({ property, choice, count, onClose }: { property: A['CustomProperty']; choice?: string; count: number; onClose: () => void }) {
  const api = useApi()
  const queryClient = useQueryClient()
  return (
    <Confirm
      title={t('admin.settings.properties.property.clearHidden.title')}
      confirm={t('admin.settings.properties.property.clearHidden.confirm')}
      run={async () => {
        await changeProperties(api, queryClient, 'DELETE', '/v1/admin/properties/custom/hidden', undefined, { name: property.name, choice })
      }}
      onClose={onClose}
    >
      <p>{plural('admin.settings.properties.property.clearHidden.body', count, { label: property.label })}</p>
    </Confirm>
  )
}

/** How many hold a value hidden, and Clear Hidden Values…, where a removal is blocked by them */
export function HiddenHolders({ count, onClear }: { count: number; onClear: () => void }) {
  const id = useId()
  return (
    <div className={styles.hidden}>
      <p id={id}>{plural('admin.settings.properties.property.hiddenHolders', count)}</p>
      <Button aria-describedby={id} onPress={onClear}>
        {t('admin.settings.properties.property.clearHidden')}
      </Button>
    </div>
  )
}
