// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { DocumentProperties, Thumbnail, useProperties, Versions, type DetailsContext, type useVersions } from '@healdan/shell'
import { formatSize, Notice, plural, Tabs } from '@healdan/ui'
import { Star } from '../browse/Star'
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
  /** The id the line that says why takes, which describes Open Read-Only */
  whyId: string
  /** A version a doc # named that the document doesn't have, which keeps Open off */
  lacking?: string
  /** The extensions the helper opens for editing */
  editable: readonly string[]
  tab: DetailsTab
  onTab: (tab: DetailsTab) => void
  /** `search` where the list comes from many folders, so Location says which this one is in */
  context: DetailsContext
}

/**
 * The header's line on why the document opens read-only, or can't be opened at all, in the native Open window's words,
 * or doesn't have the version a doc # named, with the read-only reason it gives, if it gives one (`said`): only such a line
 * describes Open Read-Only
 */
function lineOf(document: S['DocumentView'], why: ReadOnlyWhy, lacking: string | undefined): { text: string; said: ReadOnlyWhy } | undefined {
  if (!document.canOpen) return { text: t('helper.open.cantOpen'), said: null }
  if (lacking !== undefined) return { text: t('helper.open.noVersion', { version: lacking }), said: null }
  if (why === 'older') return { text: t('helper.open.older'), said: 'older' }
  if (why === 'mayNotEdit') return { text: t('helper.open.mayNotEdit'), said: 'mayNotEdit' }
  return undefined
}

/**
 * The chosen document's details on the Open page (helper pages spec, section 4.1), built from the User app's details
 * panel without its buttons or its Access tab: the tinted header, with the thumbnail, the name and its star, the doc #,
 * the version that opens and the size, and why it opens read-only; then Properties and Versions, where picking a row
 * picks the version that opens.
 */
export function Details({ document, versions, picked, onPick, opens, why, whyId, lacking, editable, tab, onTab, context }: DetailsProps) {
  const properties = useProperties(document.docNumber)
  const line = lineOf(document, why, lacking)
  const items = versions.items
  return (
    <>
      <div className={styles.openHeader}>
        <div className={styles.openThumb}>
          <Thumbnail key={`${document.docNumber}v${document.fileVersion}`} document={document} />
        </div>
        <div className={styles.openTitle}>
          <h2 className={styles.openName}>{document.name}</h2>
          <p className={styles.openMeta}>{t('helper.document.meta', { n: document.docNumber, version: opens, size: formatSize(document.size) })}</p>
          {line && (
            <Notice tone="caution" className={styles.openWhy} id={line.said !== null && line.said === why ? whyId : undefined}>
              {line.text}
            </Notice>
          )}
        </div>
        <Star of={{ docNumber: document.docNumber }} />
        {/* The native window's note under the thumbnail, for a file the Mac's default app opens */}
        {opensReadOnly(document.name, editable) && (
          <p className={styles.openKind} id={why === 'defaultApp' ? whyId : undefined}>
            {t(/\.pdf$/i.test(document.name) ? 'helper.open.pdfNote' : 'helper.open.officeNote')}
          </p>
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
                  <DocumentProperties document={document} fields={properties.data.items} classWhenBlank={properties.data.classWhenBlank} context={context} />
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
