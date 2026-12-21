// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { ErrorPanel } from '@healdan/shell'
import { Tabs } from '@healdan/ui'
import { routes, type PropertiesSearch, type PropertiesTab } from '../addresses'
import { StaleNote } from '../people/StaleNote'
import { BuiltInList } from '../properties/BuiltInList'
import { ClassLists } from '../properties/ClassLists'
import { CustomList } from '../properties/CustomList'
import { ListColumns } from '../properties/ListColumns'
import { useProperties } from '../properties/queries'
import { t } from '../strings'
import styles from '../properties/Properties.module.css'

/**
 * Settings > Properties, at /admin/settings/properties (spec 7.7): four tabs over the profile, its tab in the address
 * (`?tab=custom`, `?tab=built-in`, `?tab=columns`; Class and Subclass by default). Unlike the other Settings pages it has no Save: each
 * change is made at once, through a dialog or a move, and answers the page. While a new read fails, the page keeps what it
 * had, with a note.
 */
export function PropertiesView({ search }: { search: PropertiesSearch }) {
  const navigate = useNavigate({ from: routes.settingsProperties })
  const asked = useProperties()
  const tab: PropertiesTab = search.tab ?? 'classes'
  const page = asked.data
  return (
    <div className={styles.page}>
      <h1 className={styles.title}>{t('admin.settings.properties.title')}</h1>
      {page === undefined ? (
        asked.isError ? (
          <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} />
        ) : (
          <p className={styles.hint}>{t('common.loading')}</p>
        )
      ) : (
        <>
          <StaleNote failed={asked.isError} onRetry={() => void asked.refetch()} />
          <Tabs
            label={t('admin.settings.properties.tabs')}
            selected={tab}
            // A tab isn't a step of its own
            onSelect={(next) =>
              void navigate({ to: routes.settingsProperties, search: next === 'custom' || next === 'built-in' || next === 'columns' ? { tab: next } : {}, replace: true })
            }
            tabs={[
              { id: 'classes', label: t('admin.settings.properties.tab.classes'), content: <ClassLists page={page} /> },
              { id: 'custom', label: t('admin.settings.properties.tab.customCount', { count: page.custom.length }), content: <CustomList page={page} /> },
              { id: 'built-in', label: t('admin.settings.properties.tab.builtIn'), content: <BuiltInList page={page} /> },
              { id: 'columns', label: t('admin.settings.properties.tab.columns'), content: <ListColumns page={page} /> },
            ]}
          />
        </>
      )}
    </div>
  )
}
