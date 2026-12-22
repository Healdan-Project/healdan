// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, type ReactNode } from 'react'
import { apiPath, type components } from '@healdan/api'
import { t, toast } from '@healdan/ui'
import { fieldErrors } from '../frame/errors'
import { useMessageFor } from '../frame/messages'
import { shellKeys } from '../queries'
import { useApi } from '../services'
import { FieldsForm } from './FieldsForm'
import { isEditable, type FieldsPage } from './propertyValues'

type S = components['schemas']
type Field = S['ProfileField']

export interface PropertiesFormProps {
  document: S['DocumentView']
  fields: Field[]
  /** The Class the document has while its Class field is blank (`FieldsForm`) */
  classWhenBlank: string
  onClose: () => void
  /**
   * Runs after a save that worked, before the form closes: the User app refreshes its lists, which show the new version.
   * The form closes even if it fails, as the save was made.
   */
  onSaved?: () => void | Promise<void>
  /** Drawn in a dialog: its buttons are the dialog's (`FieldsForm`) */
  inDialog?: boolean
  /** Save is off until a value differs from what the form opened with (`FieldsForm`) */
  submitWhenChanged?: boolean
  /** Drawn beside the buttons of a dialog (`FieldsForm`) */
  foot?: ReactNode
  /**
   * Where a refusal goes in place of a toast: null as a save begins, then what the person is told and whether the form
   * marked a field of its own (a 422), so the page can say to look at the fields
   */
  onProblem?: (problem: { message: string; marksFields: boolean } | null) => void
  /**
   * Told true as a save goes out, and false once it's refused, or once `onSaved` has run and the form has closed: while
   * it's out, Esc closes nothing, as the save's answer, a refusal included, has to find the form (the helper's Properties
   * page holds its own Esc then too), and a close the form makes itself after a save comes while it's still out, so a page
   * whose close answers (the helper's) can tell it from a Cancel
   */
  onSaving?: (saving: boolean) => void
}

/**
 * A document's properties as a form (spec 6.2): `FieldsForm` over what the server lists. Save sends only what changed,
 * and a 422 marks each field. By keyboard (spec 10.5), the form takes the focus in its first field when it opens, since the
 * Edit Properties that opened it goes grey, and Esc cancels it, unless a save is on its way. The Properties tab names it
 * (DetailsPanel).
 */
export function PropertiesForm({ document, fields, classWhenBlank, onClose, onSaved, inDialog, submitWhenChanged, foot, onProblem, onSaving }: PropertiesFormProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  // A refusal in the app's own words, as its MessagesProvider gives them
  const messageFor = useMessageFor()
  const form = useRef<HTMLDivElement>(null)
  // A save on its way, which Esc doesn't abandon
  const saving = useRef(false)

  useEffect(() => {
    form.current?.querySelector<HTMLElement>('input:not([type="hidden"]), select, textarea, [role="spinbutton"]')?.focus()
  }, [])

  async function save(values: Record<string, S['PropertyValue']>): Promise<Map<string, string> | void> {
    if (Object.keys(values).length === 0) return onClose()
    onProblem?.(null)
    saving.current = true
    onSaving?.(true)
    try {
      try {
        const saved = await api.send<FieldsPage>('PATCH', apiPath`/v1/documents/${document.docNumber}/properties`, { values })
        queryClient.setQueryData(shellKeys.properties(document.docNumber), saved)
      } catch (error) {
        const marked = fieldErrors(error)
        // A refusal that marks no field of the form (a hold, a permission) is a message of its own, in the app's words
        const names = new Set(fields.filter(isEditable).map((field) => field.name))
        const marksFields = [...marked.keys()].some((name) => names.has(name))
        const message = [...marked.values()][0] ?? messageFor(error)
        if (onProblem) onProblem({ message, marksFields })
        else if (!marksFields) toast(message)
        return marked
      }
      // The save went through, whatever onSaved does: the form closes, so a second Save can't make another version
      try {
        await onSaved?.()
      } catch {
        // What the app does after a save (a refresh) failing leaves the save made
      }
      // Still on its way as the form closes: a page whose close answers Cancel (the helper's) mustn't for a save made
      onClose()
    } finally {
      saving.current = false
      onSaving?.(false)
    }
  }

  return (
    // Esc from a field the form's own keys left alone (an open list takes it first and stops it)
    <div
      ref={form}
      onKeyDown={(event) => {
        if (event.key === 'Escape' && !event.defaultPrevented) {
          // One Esc closes one layer: this form, not the folded region it is in; and none while a save is on its way
          event.preventDefault()
          if (!saving.current) onClose()
        }
      }}
    >
      <FieldsForm fields={fields} classWhenBlank={classWhenBlank} matter={document.matter} submitLabel={t('details.save')} onSubmit={save} onCancel={onClose} inDialog={inDialog} submitWhenChanged={submitWhenChanged} foot={foot} />
    </div>
  )
}
