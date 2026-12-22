// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useEffectEvent, useLayoutEffect, useRef, useState } from 'react'
import { ApiError, type components } from '@healdan/api'
import { Link } from '@tanstack/react-router'
import { DocumentProperties, PropertiesForm, THUMBNAIL_RETRY_MS, Thumbnail, Versions, type DetailsContext } from '@healdan/shell'
import { ButtonGroup, formatSize, formatVersion, IconButton, plural, t, Tabs } from '@healdan/ui'
import { AccessTab } from '../access/AccessTab'
import { invalidateDocumentLists } from '../actions/refresh'
import { ActionIconButton } from '../actions/ActionControls'
import { FavoriteStar } from '../actions/FavoriteStar'
import { useOpenInApp } from '../actions/OpenInAppState'
import { useCheckout } from '../actions/useCheckout'
import { useDocumentActions } from '../actions/useDocumentActions'
import { ErrorPanel } from '../frame/ErrorPanel'
import { useQuickLook } from '../preview/QuickLookState'
import { useDocument, useProperties, useVersions } from '../queries'
import { ConfirmRestore } from './ConfirmRestore'
import { useDetailsTab, type DetailsTab } from './DetailsTab'
import { isEditable } from './FieldsForm'
import { clearEditRequest, useEditRequest } from './editRequest'
import { HoldInfo } from './HoldInfo'
import { Links } from './Links'
import styles from './details.module.css'

type S = components['schemas']

export interface DetailsPanelProps {
  docNumber: number
  /** The document's row where it was listed, shown at once while its details come */
  row?: S['DocumentView']
  /** The version a # named, marked in Versions */
  version?: string
  /** In search results Location says which folder the document is in */
  context?: DetailsContext
  /** Forgets the selection once the document, shown here before, is gone: asked again, it answers 404 */
  onGone?: () => void
}

/**
 * The selected document's details (spec section 6.2), as the Healdan Helper's Open window has them (changed after M6: the
 * owner's dogfooding punch list, 2026-11-14): a fixed header, with the thumbnail, the name, the doc #, version and size,
 * the document's buttons, and while it's held its Check-Out Info; then the Properties, Versions and Access tabs (Access: user
 * app gaps spec 9.6), Properties with
 * the document's Links at its foot when it has any (user app gaps spec 6.3). The header is tinted, and its buttons are
 * one group of icons (web polish spec 5.2): Preview, which opens Quick Look as a click on the thumbnail does, Open,
 * Download, Copy Link, and Check Out while the document is free. Edit Properties, in the Properties tab, changes them in
 * place. A # that named a version opens Versions with it marked.
 */
export function DetailsPanel({ docNumber, row, version, context = 'folder', onGone }: DetailsPanelProps) {
  const document = useDocument(docNumber, row)
  // A document that was here and answers 404 when asked again is gone (a deleted folder took it, or another tab or person
  // deleted it), so it can't stay selected; one that answered 404 from the start says so, with Try Again
  const gone = document.data !== undefined && document.error instanceof ApiError && document.error.status === 404
  const forget = useEffectEvent(() => onGone?.())
  useEffect(() => {
    if (gone) forget()
  }, [gone])
  const queryClient = useQueryClient()
  const properties = useProperties(docNumber)
  const versions = useVersions(docNumber, version)
  const quickLook = useQuickLook()
  const app = useOpenInApp()
  const { tab, setTab } = useDetailsTab()
  const doc = document.data
  const [editing, setEditing] = useState(false)
  // The version whose Restore was pressed, while its question is open
  const [restoring, setRestoring] = useState<S['VersionView']>()
  const edit = useRef<HTMLButtonElement>(null)
  // A # that names a version shows it, in Versions, before the panel is first painted; the tab then stays there, as one
  // the person chose would
  useLayoutEffect(() => {
    if (version !== undefined) setTab('versions')
  }, [docNumber, version, setTab])
  // Edit Properties is grey while the form is open, and the keyboard's place is there once it's enabled again, not on the page
  const giveFocusBack = useRef(false)
  // The filing tray's Edit: once the properties are here, the form opens if the person may change any of them. It opens
  // once the Properties tab shows, which the request switches to before paint, so the form mounts showing and takes the
  // focus in its first field.
  const asked = useEditRequest(docNumber)
  const loaded = properties.data?.items
  if (asked && loaded && !editing && tab === 'properties' && loaded.some(isEditable)) setEditing(true)
  useEffect(() => {
    if (editing || !giveFocusBack.current) return
    giveFocusBack.current = false
    edit.current?.focus()
  }, [editing])
  const panel = useRef<HTMLDivElement>(null)
  // Where the focus goes when the Links section's last row has gone, taking its Remove and the section with it: Edit
  // Properties, at the top of the same tab, else, while it's greyed out, the Properties tab itself; never the page
  const focusTabTop = () => {
    if (edit.current && !edit.current.disabled) edit.current.focus()
    else panel.current?.querySelector<HTMLElement>('[role="tab"][aria-selected="true"]')?.focus()
  }
  useLayoutEffect(() => {
    if (!asked || !loaded) return
    if (tab !== 'properties') setTab('properties')
    else clearEditRequest()
  }, [asked, loaded, tab, setTab])

  if (failed(document)) return <ErrorPanel error={document.error} onRetry={() => void document.refetch()} />
  if (!doc) return <p className={styles.note}>{t('common.loading')}</p>

  return (
    <div ref={panel} className={styles.panel}>
      <DetailsHeader document={doc} />
      <Tabs
        label={t('details.tabs')}
        selected={tab}
        onSelect={(id) => setTab(id as DetailsTab)}
        tabs={[
          {
            id: 'properties',
            label: t('details.properties'),
            // An open form stays mounted on the Versions tab, with what's typed in it and any refusal of its save
            keepMounted: editing,
            content: (
              <>
                <div className={styles.tabTop}>
                  <IconButton
                    ref={edit}
                    icon="adjustments"
                    label={t('details.editProperties')}
                    isDisabled={editing || !properties.data?.items.some((field) => field.editable)}
                    onPress={() => setEditing(true)}
                  />
                </div>
                {failed(properties) ? (
                  <p className={styles.note}>{t('details.propertiesUnavailable')}</p>
                ) : properties.data && editing ? (
                  <PropertiesForm
                    document={doc}
                    fields={properties.data.items}
                    classWhenBlank={properties.data.classWhenBlank}
                    // The save is a new version, and the lists show its date and number
                    onSaved={async () => void (await invalidateDocumentLists(queryClient))}
                    onClose={() => {
                      giveFocusBack.current = true
                      setEditing(false)
                    }}
                  />
                ) : properties.data ? (
                  <DocumentProperties
                    document={doc}
                    fields={properties.data.items}
                    classWhenBlank={properties.data.classWhenBlank}
                    context={context}
                    locationLink={(folder) => (
                      <Link to="/folders/$id" params={{ id: String(folder.id) }}>
                        {folder.name}
                      </Link>
                    )}
                  />
                ) : (
                  <p className={styles.note}>{t('common.loading')}</p>
                )}
                <Links document={doc} onEmpty={focusTabTop} />
              </>
            ),
          },
          {
            id: 'versions',
            label: versions.total === undefined ? t('details.versions') : plural('versionsTab', versions.total),
            content: failed({ isError: versions.isError, data: versions.items, error: versions.error }) ? (
              <p className={styles.note}>{t('details.versionsUnavailable')}</p>
            ) : versions.items ? (
              <Versions
                versions={versions.items}
                selected={version}
                onShowMore={versions.hasMore ? versions.loadMore : undefined}
                loading={versions.isLoadingMore}
                moreFailed={versions.moreFailed}
                canOpen={doc.canOpen}
                onPreview={(of) => quickLook.open(doc.docNumber, of)}
                onDownload={(of) => app.download(doc, of)}
                // Spec 5.2: the person may change it, and nobody holds it, themselves included (check in or release first)
                canRestore={doc.canEdit && doc.hold == null}
                currentFileVersion={doc.fileVersion}
                onRestore={setRestoring}
              />
            ) : (
              <p className={styles.note}>{t('common.loading')}</p>
            ),
          },
          // Who can use the document, for anyone who can read it, with Change… for someone who may change it
          { id: 'access', label: t('access.tab'), content: <AccessTab document={doc} /> },
        ]}
      />
      {restoring && <ConfirmRestore document={doc} row={restoring} onClose={() => setRestoring(undefined)} />}
    </div>
  )
}

/**
 * The tinted header (web polish spec 4.3), edge to edge: the thumbnail, the name with its star, the doc #, version and
 * size, the group of icons, and while the document is held its Check-Out (or Lock) Info, with the hold's own actions
 * inside it, labelled, as they say what they do to it (spec 5.2).
 */
function DetailsHeader({ document }: { document: S['DocumentView'] }) {
  const actions = useDocumentActions({ document, documents: [document] })
  const quickLook = useQuickLook()
  const free = useCheckout(document).state.kind === 'free'
  return (
    <div className={styles.detailsHeader}>
      <Thumbnail key={`${document.docNumber}v${document.fileVersion}`} document={document} onOpen={() => quickLook.open(document.docNumber)} />
      <div className={styles.header}>
        <h2 className={styles.name}>{document.name}</h2>
        <FavoriteStar what={{ docNumber: document.docNumber }} add={t('favorites.addDocument')} remove={t('favorites.removeDocument')} />
      </div>
      <p className={styles.meta}>{t('details.meta', { n: document.docNumber, version: formatVersion(document.fileVersion), size: formatSize(document.size) })}</p>
      <div className={styles.actions}>
        <ButtonGroup label={t('doc.actions')}>
          <ActionIconButton action={actions.preview} keys={t('keys.space')} />
          <ActionIconButton action={actions.open} keys={t('keys.enter')} />
          <ActionIconButton action={actions.download} />
          <ActionIconButton action={actions.copyLink} />
          {free && <ActionIconButton action={actions.checkOut} />}
        </ButtonGroup>
      </div>
      <HoldInfo document={document} />
    </div>
  )
}

/**
 * Whether a query has nothing to show: it never answered, or the document is gone or no longer readable (404). A refresh
 * that fails otherwise, as one on a return to the window can, keeps what's shown, and an open form with what's typed in it.
 */
function failed(query: { isError: boolean; data: unknown; error: unknown }): boolean {
  return query.isError && (query.data === undefined || (query.error instanceof ApiError && query.error.status === 404))
}

// Moved to @healdan/shell with the Thumbnail; the retry's wait is still read from here
export { THUMBNAIL_RETRY_MS }
