// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef } from 'react'
import { apiPath, type components } from '@healdan/api'
import { t, toast } from '@healdan/ui'
import { fieldErrors } from '../frame/errors'
import { useMessageFor } from '../frame/messages'
import { shellKeys } from '../queries'
import { useApi } from '../services'
import { FieldsForm } from './FieldsForm'
import { isEditable } from './propertyValues'

type S = components['schemas']
type Field = S['ProfileField']

export interface PropertiesFormProps {
  document: S['DocumentView']
  fields: Field[]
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
}

/**
 * A document's properties as a form (spec 6.2): `FieldsForm` over what the server lists. Save sends only what changed,
 * and a 422 marks each field. By keyboard (spec 10.5), the form takes the focus in its first field when it opens, since the
 * Edit Properties that opened it goes grey, and Esc cancels it. The Properties tab names it (DetailsPanel).
 */
export function PropertiesForm({ document, fields, onClose, onSaved, inDialog, submitWhenChanged }: PropertiesFormProps) {
  const api = useApi()
  const queryClient = useQueryClient()
  const messageFor = useMessageFor()
  const form = useRef<HTMLDivElement>(null)

  useEffect(() => {
    form.current?.querySelector<HTMLElement>('input:not([type="hidden"]), select, textarea, [role="spinbutton"]')?.focus()
  }, [])

  async function save(values: Record<string, S['PropertyValue']>): Promise<Map<string, string> | void> {
    if (Object.keys(values).length === 0) return onClose()
    try {
      const saved = await api.send<{ items: Field[] }>('PATCH', apiPath`/v1/documents/${document.docNumber}/properties`, { values })
      queryClient.setQueryData(shellKeys.properties(document.docNumber), saved)
    } catch (error) {
      const marked = fieldErrors(error)
      // A refusal that marks no field of the form (a hold, a permission) is a message of its own, in the app's words
      const names = new Set(fields.filter(isEditable).map((field) => field.name))
      if (![...marked.keys()].some((name) => names.has(name))) toast([...marked.values()][0] ?? messageFor(error))
      return marked
    }
    // The save went through, whatever onSaved does: the form closes, so a second Save can't make another version
    try {
      await onSaved?.()
    } catch {
      // What the app does after a save (a refresh) failing leaves the save made
    }
    onClose()
  }

  return (
    // Esc from a field the form's own keys left alone (an open list takes it first and stops it)
    <div
      ref={form}
      onKeyDown={(event) => {
        if (event.key === 'Escape' && !event.defaultPrevented) {
          // One Esc closes one layer: this form, not the folded region it is in
          event.preventDefault()
          onClose()
        }
      }}
    >
      <FieldsForm fields={fields} matter={document.matter} submitLabel={t('details.save')} onSubmit={save} onCancel={onClose} inDialog={inDialog} submitWhenChanged={submitWhenChanged} />
    </div>
  )
}
