// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query'
import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { ApiError, apiPath, type components } from '@healdan/api'
import {
  AccessRows,
  AddPersonOrGroup,
  grantOf,
  NAMED_LEVELS,
  permissionsOf,
  sameGrants,
  sortGrants,
  takenBy,
  type AccessLimit,
  type Found,
  type Grant,
} from '@healdan/shell'
import { Button, Dialog, Icon, t, toast } from '@healdan/ui'
import { invalidateDocumentLists } from '../actions/refresh'
import { ErrorPanel } from '../frame/ErrorPanel'
import { messageFor } from '../frame/errors'
import { useFolder } from '../queries'
import { useApi } from '../services'
import { AccessLists } from './AccessLists'
import { accessKeys, accessSearches, grantBody, useDocumentAccess, useFolderAccess } from './queries'
import styles from './access.module.css'

type S = components['schemas']

/** What the dialog is for: a document, by its doc #, or a folder, each with the name its title says */
export type AccessTarget = { kind: 'document'; docNumber: number; name: string } | { kind: 'folder'; id: number; name: string }

/**
 * Who Can Use {name} (user app gaps spec 9.6, scene 2): a document's exceptions to its folder's list, or a folder's list,
 * read again from the server as it opens. Someone with the Security permission changes them and saves; anyone else
 * gets the same dialog with no controls, only Close. Save is pressed once: while it's on its way it takes no press, and
 * the dialog holds, so its answer is seen. Saved, the dialog closes and a toast says so; refused, the rule's own words
 * (a `409`'s `detail`) or the catalogue's are said in an alert above the buttons, and the dialog keeps the changes.
 */
export function AccessDialog({ target, onClose }: { target: AccessTarget; onClose: () => void }) {
  // Esc and a click outside do nothing while a save is on its way
  const sendingRef = useRef(false)
  return (
    <Dialog title={t('access.title', { name: target.name })} size="wide" isOpen onOpenChange={(open) => !open && !sendingRef.current && onClose()}>
      {(close) =>
        target.kind === 'document' ? (
          <DocumentAccess docNumber={target.docNumber} name={target.name} close={close} sendingRef={sendingRef} />
        ) : (
          <FolderAccess id={target.id} name={target.name} close={close} sendingRef={sendingRef} />
        )
      }
    </Dialog>
  )
}

interface PartProps {
  name: string
  close: () => void
  sendingRef: { current: boolean }
}

/** Until the dialog's own read has answered: Loading…, or why it failed, with Try Again and Close */
function Waiting({ error, onRetry, close }: { error: unknown; onRetry: () => void; close: () => void }) {
  return (
    <>
      {error ? <ErrorPanel error={error} onRetry={onRetry} /> : <p className={styles.note}>{t('common.loading')}</p>}
      <div className={styles.buttons}>
        <Button onPress={close}>{t('access.close')}</Button>
      </div>
    </>
  )
}

/**
 * What a refusal says: a `409`'s own sentence, which is the rule's, and a `403 forbidden`'s, written for the person (no
 * Security on the item now, or a template's or a search folder); a `422`'s field errors in their own words, each once,
 * or its own sentence when it names no field with words (a row named twice, a Custom row the item hasn't); anything
 * else, and a refusal without words, as the catalogue says it
 */
function refusalOf(error: unknown): string {
  if (error instanceof ApiError && error.status === 409 && error.detail) return error.detail
  if (error instanceof ApiError && error.status === 403 && error.code === 'forbidden' && error.detail) return error.detail
  if (error instanceof ApiError && error.status === 422) {
    const fields = (error.body as { fields?: unknown } | null)?.fields
    const words = Array.isArray(fields) ? fields.map((one: { detail?: unknown }) => one?.detail).filter((one): one is string => typeof one === 'string' && one.trim() !== '') : []
    if (words.length > 0) return [...new Set(words)].join(' ')
    if (error.detail) return error.detail
  }
  return messageFor(error)
}

/**
 * A save: sent once at a time; its answer becomes the item's access at once, and everything that shows what the person
 * may do with the item and what's in it is asked again (a folder's `canExport`, a document's `canEdit`), all but the
 * item's access, whose read the asking starts is called off, as the answer is what it would read; then a toast, and the
 * dialog closes. The callbacks are the mutation's own, not the call's, so they run whatever has been drawn since: the
 * guard that holds the dialog open always comes off once the save has settled.
 */
function useSave<T>({ key, name, close, sendingRef, put }: { key: QueryKey; put: (body: unknown) => Promise<T> } & PartProps) {
  const queryClient = useQueryClient()
  const [refusal, setRefusal] = useState<string>()
  const mutation = useMutation({
    mutationFn: put,
    onSuccess: async (answer) => {
      void invalidateDocumentLists(queryClient)
      await queryClient.cancelQueries({ queryKey: key, exact: true })
      queryClient.setQueryData(key, answer)
      toast(t('access.saved', { name }))
      sendingRef.current = false
      close()
    },
    onError: (error) => setRefusal(refusalOf(error)),
    onSettled: () => {
      sendingRef.current = false
    },
  })
  function save(body: unknown) {
    if (sendingRef.current) return
    sendingRef.current = true
    setRefusal(undefined)
    mutation.mutate(body)
  }
  return { save, pending: mutation.isPending, refusal, clearRefusal: () => setRefusal(undefined) }
}

/**
 * Whether the dialog's own read has answered since it opened, and so whether its editor is drawn: once it has, the editor
 * stays, whatever a later read does (one on a return to the window can fail), so what the person has changed is never
 * thrown away, nor a save on its way left without its dialog
 */
function useAnswered(query: { isFetchedAfterMount: boolean; isError: boolean; data: unknown }): boolean {
  const [answered, setAnswered] = useState(false)
  if (!answered && query.isFetchedAfterMount && !query.isError && query.data !== undefined) setAnswered(true)
  return answered
}

interface EditorFrameProps {
  canChange: boolean
  /** Add Person or Group's button, while the rows can be changed */
  onAdd?: () => void
  addRef: { current: HTMLButtonElement | null }
  pending: boolean
  dirty: boolean
  refusal: string | undefined
  onSave: () => void
  close: () => void
  /** Above the buttons: the dialog's lines */
  notes: ReactNode
  children: ReactNode
}

/** What both dialogs have: their rows, Add Person or Group, their lines, a refusal, and Cancel and Save or Close */
function EditorFrame({ canChange, onAdd, addRef, pending, dirty, refusal, onSave, close, notes, children }: EditorFrameProps) {
  return (
    <div className={styles.body}>
      {/* Held while a save is on its way, so nothing changed meanwhile is dropped under its Saved */}
      <fieldset disabled={pending} className={styles.hold}>
        {children}
      </fieldset>
      {onAdd && (
        <div>
          <Button ref={addRef} isDisabled={pending} onPress={onAdd}>
            <span className={styles.withIcon}>
              <Icon name="plus" size={14} />
              {t('access.add')}
            </span>
          </Button>
        </div>
      )}
      {notes}
      {refusal && (
        <p role="alert" className={styles.refusal}>
          <Icon name="alertTriangle" size={16} />
          <span>{refusal}</span>
        </p>
      )}
      <div className={styles.buttons}>
        {canChange ? (
          <>
            <Button isDisabled={pending} onPress={close}>
              {t('common.cancel')}
            </Button>
            <Button variant="default" isDisabled={!dirty} isPending={pending} onPress={onSave}>
              {t('access.save')}
            </Button>
          </>
        ) : (
          <Button onPress={close}>{t('access.close')}</Button>
        )}
      </div>
    </div>
  )
}

/** The finder's two searches, through the User app's public routes */
function useSearches() {
  const api = useApi()
  return useMemo(() => accessSearches(api), [api])
}

function DocumentAccess({ docNumber, ...part }: { docNumber: number } & PartProps) {
  const asked = useDocumentAccess(docNumber, { fresh: true })
  // Drawn once the dialog's own read has answered, so a change is made to what the server has now
  const answered = useAnswered(asked)
  if (!answered || !asked.data) return <Waiting error={asked.isFetching ? undefined : asked.error} onRetry={() => void asked.refetch()} close={part.close} />
  return <DocumentEditor docNumber={docNumber} access={asked.data} {...part} />
}

/**
 * A document's two lists: From the Folder {name}, as it is, and Exceptions for This Document, its rows to change at a
 * document's levels, with Add Person or Group, and the line that says what an exception can't do (spec 9.1)
 */
function DocumentEditor({ docNumber, access, ...part }: { docNumber: number; access: S['DocumentAccessView'] } & PartProps) {
  const api = useApi()
  const searches = useSearches()
  const [draft, setDraft] = useState<Grant[] | null>(null)
  const [adding, setAdding] = useState(false)
  const addButton = useRef<HTMLButtonElement>(null)
  const original = useMemo(() => sortGrants(access.exceptions.map(grantOf)), [access])
  const rows = draft ?? original
  // With the last exception removed the table gives way to "None", and its Remove with it, so the focus goes to Add
  // Person or Group once that's drawn, not to the page
  const lastRemovedRef = useRef(false)
  useEffect(() => {
    if (!lastRemovedRef.current || rows.length > 0) return
    lastRemovedRef.current = false
    addButton.current?.focus()
  }, [rows.length])
  const dirty = draft !== null && !sameGrants(draft, original)
  const { save, pending, refusal, clearRefusal } = useSave({
    key: accessKeys.document(docNumber),
    put: (body) => api.send<S['DocumentAccessView']>('PUT', apiPath`/v1/documents/${docNumber}/access`, body),
    ...part,
  })
  const change = (next: Grant[]) => {
    setDraft(sortGrants(next))
    clearRefusal()
  }
  const body: S['ExceptionsChange'] = { exceptions: rows.map((row) => grantBody(row, 'document')) }

  return (
    <>
      <EditorFrame
        canChange={access.canChange}
        onAdd={access.canChange ? () => setAdding(true) : undefined}
        addRef={addButton}
        pending={pending}
        dirty={dirty}
        refusal={refusal}
        onSave={() => save(body)}
        close={part.close}
        notes={<Note>{t('access.exceptionsLine')}</Note>}
      >
        <AccessLists
          access={access}
          exceptions={rows}
          editable={access.canChange}
          onLevel={(row, level) => change(rows.map((one) => (one.key === row.key ? { ...one, permissions: permissionsOf(level, 'document') } : one)))}
          onRemove={(row) => {
            lastRemovedRef.current = rows.length === 1
            change(rows.filter((one) => one.key !== row.key))
          }}
          // The bottom row removed with others above it: the table stays, and says where the focus goes
          afterLastRemoved={() => addButton.current?.focus()}
          disabled={pending}
        />
      </EditorFrame>
      {adding && (
        <AddPersonOrGroup
          {...searches}
          exclude={takenBy(rows)}
          onAdd={(grant) => change([...rows, grant])}
          onClose={() => setAdding(false)}
          queryKey={['access-find']}
        />
      )}
    </>
  )
}

function FolderAccess({ id, ...part }: { id: number } & PartProps) {
  const asked = useFolderAccess(id, { fresh: true })
  const folder = useFolder(id)
  const answered = useAnswered(asked)
  const ready = answered && asked.data && folder.data
  if (!ready) {
    const error = asked.isFetching ? undefined : (asked.error ?? folder.error)
    return <Waiting error={error} onRetry={() => void (asked.isError ? asked.refetch() : folder.refetch())} close={part.close} />
  }
  return <FolderEditor access={asked.data!} folder={folder.data!} {...part} />
}

/**
 * A folder's list: its own, to change, with Add Person or Group, Follow {parent} and the line that a folder inside can
 * only narrow it; or the rows of the folder it follows, with Set Own Permissions, which starts its own from a copy of
 * them (spec 9.6). Follow {parent} waits for Save: until then Set Own Permissions takes it back, to the rows as they were
 * before it, changes included, never a copy of the parent's, whose Custom rows the server would read as the folder's own
 * (it keeps a `custom` row as the folder grants it now: the folder's own rows, or the rows of the folder it follows).
 * Inside a matter a level the parent doesn't grant is greyed out, and a group or person the parent
 * doesn't have at all is refused in the finder; a matter's own folder keeps its owner's row and follows nothing.
 */
function FolderEditor({ access, folder, ...part }: { access: S['FolderAccessView']; folder: S['FolderView'] } & PartProps) {
  const api = useApi()
  const searches = useSearches()
  // Set Own Permissions was pressed on a folder that follows another, as stored
  const [ownPressed, setOwnPressed] = useState(false)
  // Follow {parent} was pressed, and waits for Save
  const [following, setFollowing] = useState(false)
  const [draft, setDraft] = useState<Grant[] | null>(null)
  const [adding, setAdding] = useState(false)
  const addButton = useRef<HTMLButtonElement>(null)
  const { save, pending, refusal, clearRefusal } = useSave({
    key: accessKeys.folder(access.folderId),
    put: (body) => api.send<S['FolderAccessView']>('PUT', apiPath`/v1/folders/${access.folderId}/access`, body),
    ...part,
  })

  const top = folder.kind === 'matter'
  // The folder it's in, which Follow follows and whose list it may not go beyond: none for a matter's own folder
  const parent = top ? undefined : folder.path.at(-2)
  // A matter's own folder keeps its owner's row at Full Access, as the server does whoever the owner is (P2-R20), so it's
  // sent as that: a read-only owner's row is stored with what a read-only person can hold, which `custom` would send back
  // and the server would refuse, as the Admin app's AccessPanel does
  const stored = useMemo(
    () => sortGrants(access.rows.map(grantOf).map((row) => (top && row.owner ? { ...row, permissions: permissionsOf('full-access', 'folder') } : row))),
    [access, top],
  )
  const parentRows = useMemo(() => sortGrants(access.parentRows.map(grantOf)), [access])
  const storedOwn = access.follows === null
  const own = !following && (storedOwn || ownPressed)
  const rows = following ? parentRows : (draft ?? stored)
  const editable = access.canChange && own
  const dirty = following || (ownPressed && !storedOwn) || (draft !== null && !sameGrants(draft, stored))
  // Below a matter's own folder, its parent's list bounds it (P1)
  const bounded = parent !== undefined && access.parentRows.length > 0
  const onParent = (row: { person: boolean; groupId: number | null; userId: number | null }) =>
    access.parentRows.find((one) => (row.person ? one.person && one.userId === row.userId : !one.person && one.groupId === row.groupId))
  // The named levels the parent's row allows a row: none for a group or person the parent hasn't
  const allowedBy = (row: { person: boolean; groupId: number | null; userId: number | null }) => {
    const granted = new Set(onParent(row)?.permissions ?? [])
    return NAMED_LEVELS.filter((level) => permissionsOf(level, 'folder').every((one) => granted.has(one)))
  }
  const limit: AccessLimit | undefined = bounded ? { parent: parent.name, allowed: allowedBy } : undefined
  // A group or person the parent hasn't, or whose row there holds less than Read Only's five (Read alone, or a Custom set
  // without Print or Email), can't be added below a matter's own folder: a new row starts at Read Only, which P1 refuses
  const disabledReason = bounded
    ? (found: Found & { kind: 'group' | 'person' }) => {
        const row = found.kind === 'group' ? { person: false, groupId: found.id, userId: null } : { person: true, groupId: null, userId: found.id }
        if (!onParent(row)) return t('access.notOnParent', { parent: parent.name })
        if (allowedBy(row).length === 0) return t('access.moreThan', { parent: parent.name })
        return undefined
      }
    : undefined

  const change = (next: Grant[]) => {
    setDraft(sortGrants(next))
    clearRefusal()
  }
  function setOwn() {
    clearRefusal()
    // A follow not yet saved is taken back: the rows are as they were before it
    if (following) return setFollowing(false)
    // The rows of the folder it follows, as stored, which a `custom` row is kept as
    setDraft(stored.map((row) => ({ ...row })))
    setOwnPressed(true)
  }
  function follow() {
    clearRefusal()
    // Following, as stored, what its parent grants: back to that, with nothing to save. The rows are compared, as the
    // folder it follows (`follows`) may be above its parent, where the parent follows that folder too
    if (!storedOwn && sameGrants(stored, parentRows)) {
      setOwnPressed(false)
      setDraft(null)
    } else setFollowing(true)
  }
  const body: S['AccessChange'] = following ? { followParent: true } : { rows: rows.map((row) => grantBody(row, 'folder')) }

  let status: ReactNode
  if (following) status = t('access.willFollow', { parent: parent?.name ?? '' })
  else if (own) status = t('access.own')
  else status = t('access.follows', { name: access.follows?.name ?? '' })

  return (
    <>
      <EditorFrame
        canChange={access.canChange}
        onAdd={editable ? () => setAdding(true) : undefined}
        addRef={addButton}
        pending={pending}
        dirty={dirty}
        refusal={refusal}
        onSave={() => save(body)}
        close={part.close}
        notes={own && <Note>{t('access.narrows')}</Note>}
      >
        <div className={styles.follows}>
          <Icon name="shieldLock" size={16} />
          <span className={styles.followsText}>{status}</span>
          {access.canChange && !own && <Button onPress={setOwn}>{t('access.setOwn')}</Button>}
          {access.canChange && own && parent && <Button onPress={follow}>{t('access.follow', { parent: parent.name })}</Button>}
        </div>
        <AccessRows
          name={part.name}
          kind="folder"
          rows={rows}
          editable={editable}
          locked={(row) => top && row.owner}
          limit={limit}
          countCustom
          onLevel={(row, level) => change(rows.map((one) => (one.key === row.key ? { ...one, permissions: permissionsOf(level, 'folder') } : one)))}
          onRemove={(row) => change(rows.filter((one) => one.key !== row.key))}
          afterLastRemoved={() => addButton.current?.focus()}
          disabled={pending}
        />
        {rows.length === 0 && <p className={styles.none}>{t('access.none')}</p>}
      </EditorFrame>
      {adding && (
        <AddPersonOrGroup
          {...searches}
          exclude={takenBy(rows)}
          disabledReason={disabledReason}
          onAdd={(grant) => change([...rows, grant])}
          onClose={() => setAdding(false)}
          queryKey={['access-find']}
        />
      )}
    </>
  )
}

/** A line under the rows, with the information sign, as the mockup has it */
function Note({ children }: { children: ReactNode }) {
  return (
    <p className={styles.line}>
      <Icon name="infoCircle" size={16} />
      <span>{children}</span>
    </p>
  )
}
