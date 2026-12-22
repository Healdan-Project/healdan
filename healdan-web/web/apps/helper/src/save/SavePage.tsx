// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, useState } from 'react'
import type { components } from '@healdan/api'
import { missingRequired, peopleOf, PlacesNav, propertyDraft, shownAtOpening, subclassOutside, useAddMatterAction, useDocument, useFolderForm, useMyMattersSettled, useProperties, useSignedOut } from '@healdan/shell'
import { Button, DialogButtons, Notice } from '@healdan/ui'
import { saveRequest, type Bridge, type SaveRequest } from '../bridge'
import { t } from '../strings'
import { Contents } from '../browse/Contents'
import type { Column } from '../browse/Rows'
import { entersSave } from '../enter'
import { NewDocumentForm, carriedEdits, editsOf, hiddenEdits, problemsOf, shownEdits, shownWith, valuesOf, type Edits } from './NewDocumentForm'
import { finalName, startingName, takesDocuments, targetOf, whySaveIsOff } from './target'
import { Toolbar } from '../browse/Toolbar'
import { useBrowse, type Shown } from '../browse/useBrowse'
import { usePage, type Answer } from '../usePage'
import styles from './save.module.css'

type S = components['schemas']

const RECENT_FOLDERS: Shown = { kind: 'recent', of: 'folders' }

/** The list's columns: no Matter, as the place shown is in one matter, or is a list of folders or matters */
const COLUMNS: readonly Column[] = ['title', 'docNumber', 'version', 'edited']

const waiting = <p className={styles.saveNote}>{t('common.loading')}</p>

/**
 * Save to Healdan, and Save as New Document, which the helper opens at /helper/save (the helper's Save page spec, section
 * 6.2): the page waits for the helper's request, then draws the window. The window's title is the helper's.
 */
export function SavePage({ bridge }: { bridge?: Bridge<SaveRequest> }) {
  // The request, and the one answer, which ends the session (the helper files with its own token); Esc is Cancel from the
  // first draw, while the page waits for the request or the original too. An answer waits for a My Matters "+" still on
  // its way, as it ends the session and the helper closes the window (#418)
  const settled = useMyMattersSettled()
  const { request, answer } = usePage(saveRequest, bridge, undefined, settled)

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

interface SaveWindowProps {
  request: SaveRequest
  answer: Answer
  start: Shown
  /** Save as New Document's original's properties */
  original?: S['ProfileField'][]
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
  // The edits the target folder's Class hides, kept for the next folder whose form shows them
  const [aside, setAside] = useState<Edits>(new Map())
  const [people, setPeople] = useState(() => peopleOf(original))
  const [problems, setProblems] = useState<ReadonlyMap<string, string>>(new Map())

  const target = targetOf(browse.shown, browse.selected, browse.folder)
  const form = useFolderForm(takesDocuments(target) ? target.id : undefined)
  const fields = takesDocuments(target) ? form.data?.items : undefined
  const classWhenBlank = form.data?.classWhenBlank ?? ''
  // The form the edits were made on. Another folder's form takes only those that differ from it, as the native window's
  // Carry does, so a value left as that folder gave it (or as Save as New Document's original had it from its folder)
  // gives way to the new folder's own. The first form takes them all, as the native window's Prefill.
  const [basis, setBasis] = useState<{ id: number; fields: S['ProfileField'][] }>()
  if (fields && target && basis?.id !== target.id) {
    // Only what the new form shows for its Class goes into it; the rest waits, as the person may only be passing through
    const carried = new Map([...aside, ...(basis ? carriedEdits(basis.fields, edits) : edits)])
    setEdits(shownEdits(fields, carried, classWhenBlank))
    setAside(hiddenEdits(fields, carried, classWhenBlank))
    setBasis({ id: target.id, fields })
  }
  const filed = finalName(name, request.formats)
  // What the form shows, which alone is checked and sent
  const formFields = fields && shownWith(fields, edits, classWhenBlank)
  // One a Class chosen in the form brought in may have the folder's value, which the form isn't told, so it isn't asked for
  const opened = fields ? shownAtOpening(fields, classWhenBlank) : []
  const why = whySaveIsOff({
    target,
    form: fields ? 'ready' : form.isError ? 'failed' : 'loading',
    app: request.app,
    name: filed,
    formats: request.formats,
    format,
    missing: formFields ? missingRequired(formFields.filter((field) => opened.includes(field)), valuesOf(formFields, edits)) : [],
    signedOut,
  })
  const canSave = why === null && format !== null
  // My Matters' +, for the matter of the folder it saves into, else of the folder or matter shown, when it isn't in My
  // Matters yet: more documents for it may follow (#418)
  const addMatter = useAddMatterAction(target ?? browse.folder)

  function edit(field: string, draft: string) {
    // What is put in the field now takes the place of what waited for it
    setAside((now) => new Map([...now].filter(([name]) => name !== field)))
    setEdits((now) => {
      const next = new Map(now).set(field, draft)
      // A Subclass that doesn't belong to the new Class is cleared, as the server would refuse it
      const subclass = fields?.find((one) => one.name === 'docsubclass')
      if (field === 'docclass' && fields && subclass && subclassOutside(fields, next.get('docsubclass') ?? propertyDraft(subclass), draft)) next.set('docsubclass', '')
      // What a new Class takes off the form is dropped, so it comes back as the folder gives it
      return field === 'docclass' && fields ? shownEdits(fields, next, classWhenBlank) : next
    })
    setProblems((now) => {
      if (!now.has(field)) return now
      const next = new Map(now)
      next.delete(field)
      return next
    })
  }

  function save() {
    if (!canSave || !target || !formFields || format === null) return
    const marked = problemsOf(formFields, edits)
    if (marked.size > 0) return setProblems(marked)
    // The name as typed, trimmed: the helper makes the final name itself (SaveNewRequest.FinalName, which finalName
    // mirrors), and sending finalName's would lose a second extension ("Lease.odt.docx" would be filed as "Lease")
    answer({ type: 'save', folderId: target.id, name: name.trim(), format, properties: valuesOf(formFields, edits) })
  }

  const shown = browse.shown
  return (
    <div className={styles.savePage}>
      <Toolbar browse={browse} startScope="matters" jump={false} />
      <div className={styles.savePane}>
        <PlacesNav mode="pick" current={shown.kind === 'search' || shown.kind === 'jump' ? undefined : shown} onOpen={browse.open} myMattersAction={addMatter} />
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
          classWhenBlank={classWhenBlank}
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
