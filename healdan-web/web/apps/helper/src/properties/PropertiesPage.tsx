// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useRef, useState, type KeyboardEvent, type RefObject } from 'react'
import { ApiError } from '@healdan/api'
import { DocumentProperties, isEditable, messageFor, PropertiesForm, useDocument, useProperties } from '@healdan/shell'
import type { components } from '@healdan/api'
import { Button, DialogButtons, fileIcon, formatSize, Icon, Notice } from '@healdan/ui'
import { propertiesRequest, type Bridge, type PropertiesRequest } from '../bridge'
import { entersSave } from '../enter'
import { problemLookup, t } from '../strings'
import { usePage, type Answer } from '../usePage'
import styles from './properties.module.css'

type S = components['schemas']

/** What a document that is no document says: the shared catalogue's not-found problem, as a gone one does */
const NOT_FOUND = new ApiError(404, 'not-found', '', null)

/**
 * Properties, which the helper opens at /helper/properties for the document the office app has open (the helper pages'
 * spec, section 5): the page waits for the helper's request, then draws the document's properties as the User app's
 * Edit Properties form does, and saves through the API itself. The window's title is the helper's.
 */
export function PropertiesPage({ bridge }: { bridge?: Bridge<PropertiesRequest> }) {
  // A save on its way, which Esc doesn't cancel: it answers saved once it's done
  const saving = useRef(false)
  const { request, answer } = usePage(propertiesRequest, bridge, saving)
  if (!request) return <p className={styles.propertiesNote}>{t('common.loading')}</p>
  return <PropertiesWindow docNumber={request.docNumber} answer={answer} savingRef={saving} />
}

interface WindowProps {
  answer: Answer
  /** Set while the form's save is on its way */
  savingRef: RefObject<boolean>
}

/** A page that can only be closed: what is wrong, and Close */
function Unreadable({ message, answer }: { message: string; answer: Answer }) {
  return (
    <div className={styles.propertiesPage}>
      <main className={styles.propertiesBody}>
        <Notice>{message}</Notice>
      </main>
      <footer className={styles.propertiesFoot}>
        <DialogButtons>
          <Button variant="default" onPress={() => answer({ type: 'cancel' })}>
            {t('helper.properties.close')}
          </Button>
        </DialogButtons>
      </footer>
    </div>
  )
}

function PropertiesWindow({ docNumber, answer, savingRef }: WindowProps & { docNumber: number }) {
  // 0 is no document (the plain-browser path's bad number): nothing is asked for it
  const document = useDocument(docNumber > 0 ? docNumber : undefined)
  if (docNumber <= 0) return <Unreadable message={messageFor(NOT_FOUND, problemLookup)} answer={answer} />
  if (document.data) return <DocumentWindow document={document.data} answer={answer} savingRef={savingRef} />
  if (document.isError) return <Unreadable message={messageFor(document.error, problemLookup)} answer={answer} />
  return <p className={styles.propertiesNote}>{t('common.loading')}</p>
}

function DocumentWindow({ document, answer, savingRef }: WindowProps & { document: S['DocumentView'] }) {
  const properties = useProperties(document.docNumber)
  const [problem, setProblem] = useState<string | null>(null)
  // PropertiesForm closes after a save that worked, which must not answer again; and a save on its way isn't cancelled
  const saved = useRef(false)
  // Once saved is sent the form goes, so a second Save can't make another version while the helper closes the window
  const [done, setDone] = useState(false)
  const cancel = () => {
    if (!saved.current && !savingRef.current) answer({ type: 'cancel' })
  }
  const fields = properties.data?.items
  const editable = fields?.some(isEditable) === true
  const classWhenBlank = properties.data?.classWhenBlank ?? ''

  // Enter in a one-line field presses Save when it is on, once, and never as the end of a composition (enter.ts). Any
  // other Enter in one of the form's inputs (a person's field whose list is closed, a yes/no box, a held key) is kept from
  // the browser's own submit, which would save through an enabled Save: only entersSave presses it. The field's own
  // handler has run by now, and an Enter that ends a composition is left alone, as no browser submits on it.
  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (entersSave(event)) {
      event.preventDefault()
      const button = event.currentTarget.querySelector<HTMLButtonElement>('button[type="submit"]')
      if (button && !button.disabled) button.click()
    } else if (
      event.key === 'Enter' &&
      !event.nativeEvent.isComposing &&
      event.keyCode !== 229 &&
      event.target instanceof HTMLInputElement &&
      event.target.form !== null
    ) {
      event.preventDefault()
    }
  }

  return (
    <div className={styles.propertiesPage}>
      <header className={styles.propertiesHeader}>
        <Icon {...fileIcon(document.name)} size={32} />
        <div className={styles.propertiesTitle}>
          <h1 className={styles.propertiesName}>{document.name}</h1>
          <p className={styles.propertiesMeta}>{t('helper.document.meta', { n: document.docNumber, version: document.fileVersion, size: formatSize(document.size) })}</p>
        </div>
      </header>
      {/* The form scrolls on its own below the header, and its buttons keep to the foot of what scrolls */}
      <main className={styles.propertiesBody} onKeyDown={onKeyDown}>
        {done ? (
          <Notice tone="info">{t('helper.properties.saved')}</Notice>
        ) : fields === undefined ? (
          <p className={styles.propertiesNote}>{properties.isError ? t('details.propertiesUnavailable') : t('common.loading')}</p>
        ) : editable ? (
          <PropertiesForm
            document={document}
            fields={fields}
            classWhenBlank={classWhenBlank}
            onClose={cancel}
            onSaved={() => {
              // Saved once the helper has it: an answer that couldn't be sent says so, and leaves Cancel and Esc to answer
              // (the form swallows what onSaved throws, as its save was made)
              try {
                answer({ type: 'saved' })
                saved.current = true
                setDone(true)
              } catch (error) {
                setProblem(messageFor(error, problemLookup))
              }
            }}
            onSaving={(now) => {
              savingRef.current = now
            }}
            inDialog
            submitWhenChanged
            onProblem={(next) => setProblem(next === null ? null : next.marksFields ? t('helper.properties.refused') : next.message)}
            foot={problem === null ? null : <Notice>{problem}</Notice>}
          />
        ) : (
          <DocumentProperties document={document} fields={fields} classWhenBlank={classWhenBlank} />
        )}
      </main>
      {!editable && !done && (
        <footer className={styles.propertiesFoot}>
          {fields !== undefined && <Notice tone="info" className={styles.propertiesLine}>{t('helper.properties.cantChange')}</Notice>}
          <DialogButtons>
            <Button variant="default" onPress={cancel}>
              {t('helper.properties.close')}
            </Button>
          </DialogButtons>
        </footer>
      )}
    </div>
  )
}
