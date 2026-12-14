// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useCallback, useEffect, useId, useRef, useState, type KeyboardEvent as ReactKeyboardEvent } from 'react'
import type { components } from '@healdan/api'
import { missingRequired, peopleOf, PlacesNav, propertyDraft, subclassOutside, useDocument, useFolderForm, useProperties, useSignedOut } from '@healdan/shell'
import { Button, DialogButtons, Notice } from '@healdan/ui'
import { connectBridge, saveRequest, type Bridge, type PageMessage, type SaveRequest } from '../bridge'
import { t } from '../strings'
import { Contents } from '../browse/Contents'
import type { Column } from '../browse/Rows'
import { NewDocumentForm, carriedEdits, editsOf, problemsOf, valuesOf } from './NewDocumentForm'
import { sessionEnder } from '../session'
import { finalName, startingName, takesDocuments, targetOf, whySaveIsOff } from './target'
import { Toolbar } from '../browse/Toolbar'
import { useBrowse, type Shown } from '../browse/useBrowse'
import styles from './save.module.css'

type S = components['schemas']

const RECENT_FOLDERS: Shown = { kind: 'recent', of: 'folders' }

/** The list's columns: no Matter, as the place shown is in one matter, or is a list of folders or matters */
const COLUMNS: readonly Column[] = ['title', 'docNumber', 'version', 'edited']

let pageBridge: Bridge<SaveRequest> | undefined

/** The page's bridge to the helper, connected once per page load, at the first draw */
function connected(): Bridge<SaveRequest> {
  pageBridge ??= connectBridge(saveRequest)
  return pageBridge
}

const waiting = <p className={styles.saveNote}>{t('common.loading')}</p>

/**
 * Save to Healdan, and Save as New Document, which the helper opens at /helper/save (the helper's Save page spec, section
 * 6.2): the page waits for the helper's request, then draws the window. The window's title is the helper's.
 */
export function SavePage({ bridge }: { bridge?: Bridge<SaveRequest> }) {
  const [helper] = useState(() => bridge ?? connected())
  const [request, setRequest] = useState<SaveRequest>()
  const [endSession] = useState(sessionEnder)
  useEffect(() => {
    let live = true
    void helper.request.then((answer) => {
      if (live) setRequest(answer)
    })
    return () => {
      live = false
    }
  }, [helper])

  // The page's answer, then the end of its session: the helper files with its own token
  const answer = useCallback(
    (message: PageMessage) => {
      helper.send(message)
      endSession()
    },
    [helper, endSession],
  )

  // Esc is Cancel from the first draw, while the page waits for the request or the original too, unless something inside
  // took it first: New Folder's bar, the search box, or a list or menu that Esc closes (React Aria's stop it)
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !event.defaultPrevented && !event.isComposing) answer({ type: 'cancel' })
    }
    document.addEventListener('keydown', onKeyDown)
    return () => document.removeEventListener('keydown', onKeyDown)
  }, [answer])

  // The window closing ends the session. React's development mode draws the page twice at first, taking the first away
  // and drawing it again in the same step, so only a removal that no draw follows before the next microtask ends it.
  const drawn = useRef(0)
  useEffect(() => {
    drawn.current += 1
    window.addEventListener('pagehide', endSession)
    return () => {
      window.removeEventListener('pagehide', endSession)
      drawn.current -= 1
      queueMicrotask(() => {
        if (drawn.current === 0) endSession()
      })
    }
  }, [endSession])

  if (!request) return waiting
  if (request.docNumber === null) return <SaveWindow request={request} answer={answer} start={RECENT_FOLDERS} />
  return <AsNewDocument request={request} docNumber={request.docNumber} answer={answer} />
}

/**
 * Save as New Document: the window opens on the original's folder, named as the original without its extension, with its
 * properties as the form's starting values. If the original can't be read, it opens on Recent Folders with an empty form,
 * as the native window does.
 */
function AsNewDocument({ request, docNumber, answer }: { request: SaveRequest; docNumber: number; answer: Answer }) {
  const original = useDocument(docNumber)
  const properties = useProperties(docNumber)
  if (original.isPending || properties.isPending) return waiting
  const doc = original.data
  const folder = doc?.folder
  const start: Shown = !folder ? RECENT_FOLDERS : folder.kind === 'matter' ? { kind: 'matter', id: folder.id, name: doc.matter?.display ?? folder.name } : { kind: 'folder', id: folder.id, name: folder.name }
  return <SaveWindow request={doc ? { ...request, name: startingName(doc.name) } : request} answer={answer} start={start} original={properties.data?.items ?? []} />
}

/** The page's one answer to the helper, which ends its session too */
type Answer = (message: PageMessage) => void

interface SaveWindowProps {
  request: SaveRequest
  answer: Answer
  start: Shown
  /** Save as New Document's original's properties */
  original?: S['ProfileField'][]
}

/**
 * Whether a key is Enter in a one-line text field of the form, Name's or a property's, which presses Save when it's on, as
 * the native window's default button (the helper pages' spec, section 4.2). A list, a person's field and a date keep Enter
 * for themselves, and so does anything that took it first or is still composing.
 */
function entersSave(event: ReactKeyboardEvent<HTMLElement>): boolean {
  const field = event.target
  if (event.key !== 'Enter' || event.defaultPrevented || event.nativeEvent.isComposing) return false
  return field instanceof HTMLInputElement && field.type === 'text' && field.getAttribute('role') !== 'combobox'
}

/** The format chosen at first: the one the helper names, if it offered it, else the first it offered */
const firstFormat = ({ formats, defaultFormat }: SaveRequest) => (defaultFormat !== null && formats.includes(defaultFormat) ? defaultFormat : (formats[0] ?? null))

function SaveWindow({ request, answer, start, original = [] }: SaveWindowProps) {
  const browse = useBrowse(start)
  const signedOut = useSignedOut()
  const headingId = useId()
  const [name, setName] = useState(request.name)
  const [format, setFormat] = useState(() => firstFormat(request))
  const [edits, setEdits] = useState(() => editsOf(original))
  const [people, setPeople] = useState(() => peopleOf(original))
  const [problems, setProblems] = useState<ReadonlyMap<string, string>>(new Map())

  const target = targetOf(browse.shown, browse.selected, browse.folder)
  const form = useFolderForm(takesDocuments(target) ? target.id : undefined)
  const fields = takesDocuments(target) ? form.data?.items : undefined
  // The form the edits were made on. Another folder's form takes only those that differ from it, as the native window's
  // Carry does, so a value left as that folder gave it (or as Save as New Document's original had it from its folder)
  // gives way to the new folder's own. The first form takes them all, as the native window's Prefill.
  const [basis, setBasis] = useState<{ id: number; fields: S['ProfileField'][] }>()
  if (fields && target && basis?.id !== target.id) {
    if (basis) setEdits(carriedEdits(basis.fields, edits))
    setBasis({ id: target.id, fields })
  }
  const filed = finalName(name, request.formats)
  const why = whySaveIsOff({
    target,
    form: fields ? 'ready' : form.isError ? 'failed' : 'loading',
    app: request.app,
    name: filed,
    formats: request.formats,
    format,
    missing: fields ? missingRequired(fields, valuesOf(fields, edits)) : [],
    signedOut,
  })
  const canSave = why === null && format !== null

  function edit(field: string, draft: string) {
    setEdits((now) => {
      const next = new Map(now).set(field, draft)
      // A Subclass that doesn't belong to the new Class is cleared, as the server would refuse it
      const subclass = fields?.find((one) => one.name === 'docsubclass')
      if (field === 'docclass' && fields && subclass && subclassOutside(fields, next.get('docsubclass') ?? propertyDraft(subclass), draft)) next.set('docsubclass', '')
      return next
    })
    setProblems((now) => {
      if (!now.has(field)) return now
      const next = new Map(now)
      next.delete(field)
      return next
    })
  }

  function save() {
    if (!canSave || !target || !fields || format === null) return
    const marked = problemsOf(fields, edits)
    if (marked.size > 0) return setProblems(marked)
    // The name as typed, trimmed: the helper makes the final name itself (SaveNewRequest.FinalName, which finalName
    // mirrors), and sending finalName's would lose a second extension ("Lease.odt.docx" would be filed as "Lease")
    answer({ type: 'save', folderId: target.id, name: name.trim(), format, properties: valuesOf(fields, edits) })
  }

  const shown = browse.shown
  return (
    <div className={styles.savePage}>
      <Toolbar browse={browse} startScope="matters" jump={false} />
      <div className={styles.savePane}>
        <PlacesNav mode="pick" current={shown.kind === 'search' || shown.kind === 'jump' ? undefined : shown} onOpen={browse.open} />
      </div>
      <main className={styles.saveMiddle}>
        <Contents browse={browse} documents="greyed" columns={COLUMNS} newFolder />
      </main>
      <section
        className={styles.saveForm}
        aria-labelledby={headingId}
        onKeyDown={(event) => {
          if (!entersSave(event)) return
          event.preventDefault()
          save()
        }}
      >
        <NewDocumentForm
          headingId={headingId}
          name={name}
          onName={setName}
          app={request.app}
          formats={request.formats}
          format={format}
          onFormat={setFormat}
          target={takesDocuments(target) ? target : null}
          form={form}
          edits={edits}
          onEdit={edit}
          problems={problems}
          people={people}
          onPerson={(person) => setPeople((now) => new Map(now).set(String(person.id), person.name ?? ''))}
        />
      </section>
      <footer className={styles.saveFoot}>
        <Button variant="quiet" onPress={() => answer({ type: 'local' })}>
          {t('helper.save.local')}
        </Button>
        <Notice tone={signedOut ? 'refusal' : 'info'} role={signedOut ? 'alert' : 'status'} className={styles.saveLine}>
          {why ?? t('helper.save.into', { name: target?.name ?? '' })}
        </Notice>
        <DialogButtons>
          <Button onPress={() => answer({ type: 'cancel' })}>{t('helper.save.cancel')}</Button>
          <Button variant="default" isDisabled={!canSave} onPress={save}>
            {t('helper.save.save')}
          </Button>
        </DialogButtons>
      </footer>
    </div>
  )
}
