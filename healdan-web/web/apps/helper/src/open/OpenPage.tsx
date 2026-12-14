// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, useState } from 'react'
import { ApiError, type components } from '@healdan/api'
import { PlacesNav, useDocument, useMessageFor, useVersions } from '@healdan/shell'
import { Button, CheckField, DialogButtons, Notice } from '@healdan/ui'
import { openRequest, type Bridge, type OpenRequest } from '../bridge'
import { Contents } from '../browse/Contents'
import type { Column } from '../browse/Rows'
import { Toolbar } from '../browse/Toolbar'
import { useBrowse, type Shown } from '../browse/useBrowse'
import { t } from '../strings'
import { usePage, type Answer } from '../usePage'
import { Details, type DetailsTab } from './Details'
import { readOnlyWhy, versionToSend } from './readOnly'
import styles from './open.module.css'

type S = components['schemas']

const RECENT_DOCUMENTS: Shown = { kind: 'recent', of: 'documents' }

/** The list's columns: the Save page's four, and Matter, as documents come from many matters here */
const COLUMNS: readonly Column[] = ['title', 'docNumber', 'version', 'matter', 'edited']

/**
 * Open from Healdan, which the helper opens at /helper/open (the helper pages' spec, section 4): the page waits for the
 * helper's request, then draws the window. The window's title is the helper's.
 */
export function OpenPage({ bridge }: { bridge?: Bridge<OpenRequest> }) {
  const { request, answer } = usePage(openRequest, bridge)
  if (!request) return <p className={styles.openNote}>{t('common.loading')}</p>
  return <OpenWindow request={request} answer={answer} />
}

/** The version picked in Versions, by its row's version, for the document it was picked on */
interface Pick {
  docNumber: number | undefined
  version: string | undefined
}

function OpenWindow({ request, answer }: { request: OpenRequest; answer: Answer }) {
  const browse = useBrowse(RECENT_DOCUMENTS)
  const selected = browse.selected?.kind === 'document' ? browse.selected : null
  const row = selected?.document
  const docNumber = row?.docNumber
  const messageFor = useMessageFor()
  // Its details once they've come, which are newer than the list's row, and its row until then. One the server no longer
  // gives (gone, or no longer the person's to see) opens nothing, whatever its row says.
  const details = useDocument(docNumber, row)
  const gone = details.isError && details.error instanceof ApiError && details.error.status === 404 ? details.error : null
  const document = gone ? undefined : (details.data ?? row)
  const [tab, setTab] = useState<DetailsTab>('properties')
  // A pick belongs to the document it was made on: choosing another forgets it, and a doc # that named a version picks
  // that one, in Versions, which then shows
  const [pick, setPick] = useState<Pick>({ docNumber: undefined, version: undefined })
  if (pick.docNumber !== docNumber) {
    setPick({ docNumber, version: selected?.version })
    if (selected?.version !== undefined) setTab('versions')
  }
  const versions = useVersions(docNumber, pick.version)
  // The row picked, once the timeline has it. A document chosen with no pick opens as it is, though its timeline hasn't
  // come (Review Focus 4).
  const named = pick.docNumber === docNumber && pick.version !== undefined
  const picked = named ? (versions.items?.find((one) => one.version === pick.version) ?? null) : null
  // A version a doc # named that the timeline hasn't given: still to come, never to come (it failed), or not among its
  // rows. Nothing opens until it's there or the person picks a row, as the current file isn't what was asked for.
  const pickPending = named && picked === null
  // One the whole timeline has come without, which the details say, as it keeps Open off
  const lacking = pickPending && versions.items !== undefined && !versions.hasMore && !versions.moreFailed ? pick.version : undefined
  // The person's own Open Read-Only, kept from one document to the next; a document that must open read-only shows it ticked
  const [readOnlyChosen, setReadOnlyChosen] = useState(false)
  const why = document ? readOnlyWhy(document, picked?.fileVersion ?? null, request.editable) : null
  // The details' line that says why, which describes the greyed box
  const whyId = useId()
  const canOpen = document?.canOpen === true && !pickPending

  // Open, or a double-click or Enter on a document's row: the chosen one as its details and pick say, or any other as its
  // row says, as it is
  function open(listed: S['DocumentView']) {
    if (gone && listed.docNumber === docNumber) return
    const chosen = listed.docNumber === docNumber && document !== undefined
    const doc = chosen ? document : listed
    if (!doc.canOpen || (chosen && pickPending)) return
    const version = chosen ? picked : null
    const forced = readOnlyWhy(doc, version?.fileVersion ?? null, request.editable) !== null
    answer({ type: 'open', docNumber: doc.docNumber, version: versionToSend(doc, version), readOnly: readOnlyChosen || forced })
  }

  const shown = browse.shown
  // Where the list comes from many folders, Location says which this document is in
  const context = shown.kind === 'folder' || shown.kind === 'matter' ? 'folder' : 'search'
  return (
    <div className={styles.openPage}>
      <Toolbar browse={browse} startScope="documents" jump />
      <div className={styles.openPane}>
        <PlacesNav mode="pick" documents current={shown.kind === 'search' || shown.kind === 'jump' ? undefined : shown} onOpen={browse.open} />
      </div>
      <main className={styles.openMiddle}>
        <Contents browse={browse} documents="selectable" onOpenDocument={open} columns={COLUMNS} fitted newFolder={false} />
      </main>
      <aside className={styles.openDetails} aria-label={t('helper.details.label')}>
        {document ? (
          <Details
            document={document}
            versions={versions}
            picked={picked?.version}
            onPick={(one) => setPick({ docNumber, version: one.version })}
            opens={versionToSend(document, picked) ?? document.fileVersion}
            why={why}
            whyId={whyId}
            lacking={lacking}
            editable={request.editable}
            tab={tab}
            onTab={setTab}
            context={context}
          />
        ) : gone ? (
          <Notice className={styles.openGone}>{messageFor(gone)}</Notice>
        ) : (
          <p className={styles.openEmpty}>{t(browse.selected?.kind === 'folder' ? 'helper.details.folder' : 'helper.details.none')}</p>
        )}
      </aside>
      <footer className={styles.openFoot}>
        {request.fromApp && (
          <Button variant="quiet" onPress={() => answer({ type: 'local' })}>
            {t('helper.open.local')}
          </Button>
        )}
        <span className={styles.openFootEnd}>
          <CheckField
            label={t('helper.open.readOnly')}
            checked={why !== null || readOnlyChosen}
            disabled={why !== null}
            describedBy={why !== null ? whyId : undefined}
            onChange={setReadOnlyChosen}
          />
          <DialogButtons>
            <Button onPress={() => answer({ type: 'cancel' })}>{t('helper.open.cancel')}</Button>
            <Button variant="default" isDisabled={!canOpen} onPress={() => row && open(row)}>
              {t('helper.open.open')}
            </Button>
          </DialogButtons>
        </span>
      </footer>
    </div>
  )
}
