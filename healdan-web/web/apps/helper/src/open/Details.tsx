// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { DocumentProperties, Thumbnail, useFavorite, useProperties, Versions, type DetailsContext, type useVersions } from '@healdan/shell'
import { formatSize, formatVersion, IconButton, Notice, plural, Tabs } from '@healdan/ui'
import { t } from '../strings'
import { opensReadOnly, type ReadOnlyWhy } from './readOnly'
import styles from './open.module.css'

type S = components['schemas']

/** The details' two tabs: the one shown stays as the person left it while they choose other documents */
export type DetailsTab = 'properties' | 'versions'

export interface DetailsProps {
  /** The document chosen: its details once they've come, and its row until then */
  document: S['DocumentView']
  /** Its timeline, as useVersions gives it */
  versions: ReturnType<typeof useVersions>
  /** The row picked in Versions, by its version; none for the document as it is */
  picked: string | undefined
  onPick: (row: S['VersionView']) => void
  /** The file version that opens: the picked row's, or the document's own */
  opens: string
  /** Why it opens read-only, whatever the box says */
  why: ReadOnlyWhy
  /** The extensions the helper opens for editing */
  editable: readonly string[]
  tab: DetailsTab
  onTab: (tab: DetailsTab) => void
  /** `search` where the list comes from many folders, so Location says which this one is in */
  context: DetailsContext
}

/** The header's line on why the document opens read-only, or can't be opened at all, in the native Open window's words */
function lineOf(document: S['DocumentView'], why: ReadOnlyWhy): string | undefined {
  if (!document.canOpen) return t('helper.open.cantOpen')
  if (why === 'older') return t('helper.open.older')
  if (why === 'mayNotEdit') return t('helper.open.mayNotEdit')
  return undefined
}

/** The details' star: the document in My Favorites or not */
function Star({ docNumber }: { docNumber: number }) {
  const { favorite, isUnknown, isBusy, toggle } = useFavorite({ docNumber })
  return (
    <IconButton
      variant="quiet"
      icon={favorite ? 'starFilled' : 'star'}
      label={t(favorite ? 'favorites.removeDocument' : 'favorites.addDocument')}
      isDisabled={isUnknown}
      isPending={isBusy}
      onPress={() => void toggle()}
    />
  )
}

/**
 * The chosen document's details on the Open page (helper pages spec, section 4.1), built from the User app's details
 * panel without its buttons or its Access tab: the tinted header, with the thumbnail, the name and its star, the doc #,
 * the version that opens and the size, and why it opens read-only; then Properties and Versions, where picking a row
 * picks the version that opens.
 */
export function Details({ document, versions, picked, onPick, opens, why, editable, tab, onTab, context }: DetailsProps) {
  const properties = useProperties(document.docNumber)
  const line = lineOf(document, why)
  const items = versions.items
  return (
    <>
      <div className={styles.openHeader}>
        <div className={styles.openThumb}>
          <Thumbnail key={`${document.docNumber}v${document.fileVersion}`} document={document} />
        </div>
        <div className={styles.openTitle}>
          <h2 className={styles.openName}>{document.name}</h2>
          <p className={styles.openMeta}>{t('details.meta', { n: document.docNumber, version: formatVersion(opens), size: formatSize(document.size) })}</p>
          {line && (
            <Notice tone="caution" className={styles.openWhy}>
              {line}
            </Notice>
          )}
        </div>
        <Star docNumber={document.docNumber} />
        {/* The native window's note under the thumbnail, for a file the Mac's default app opens */}
        {opensReadOnly(document.name, editable) && (
          <p className={styles.openKind}>{t(/\.pdf$/i.test(document.name) ? 'helper.open.pdfNote' : 'helper.open.officeNote')}</p>
        )}
      </div>
      <div className={styles.openTabs}>
        <Tabs
          label={t('helper.details.tabs')}
          selected={tab}
          onSelect={(id) => onTab(id as DetailsTab)}
          tabs={[
            {
              id: 'properties',
              label: t('details.properties'),
              content:
                properties.isError && !properties.data ? (
                  <p className={styles.openNote}>{t('details.propertiesUnavailable')}</p>
                ) : properties.data ? (
                  <DocumentProperties document={document} fields={properties.data.items} context={context} />
                ) : (
                  <p className={styles.openNote}>{t('common.loading')}</p>
                ),
            },
            {
              id: 'versions',
              label: versions.total === undefined ? t('details.versions') : plural('versionsTab', versions.total),
              content:
                versions.isError && !items ? (
                  <p className={styles.openNote}>{t('details.versionsUnavailable')}</p>
                ) : items ? (
                  <Versions
                    versions={items}
                    selected={picked}
                    onPick={onPick}
                    onShowMore={versions.hasMore ? versions.loadMore : undefined}
                    loading={versions.isLoadingMore}
                    moreFailed={versions.moreFailed}
                    currentFileVersion={document.fileVersion}
                  />
                ) : (
                  <p className={styles.openNote}>{t('common.loading')}</p>
                ),
            },
          ]}
        />
      </div>
    </>
  )
}
