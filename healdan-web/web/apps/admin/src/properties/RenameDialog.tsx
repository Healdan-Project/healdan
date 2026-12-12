// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import { Button, Dialog, DialogButtons, TextField } from '@healdan/ui'
import { Refusal } from '../forms/Refusal'
import { fieldSentences } from '../settings/checks'
import { plural, t } from '../strings'
import formStyles from '../forms/Form.module.css'
import { tooLong } from './queries'
import styles from './Properties.module.css'

export interface RenameDialogProps {
  title: string
  /** The name as it is now, to rename it; none to add one */
  current?: string
  /** For a rename, how many documents hold the name now, which follow the new one */
  documents?: number
  /** What the field's line says of the name's rules */
  note: string
  /** Sends the name, trimmed; a refusal it throws stays in the dialog */
  submit: (name: string) => Promise<void>
  onClose: () => void
}

/**
 * Add Class, Add Subclass and a Class's or Subclass's Rename (spec 7.7): one name, trimmed. A rename says that the
 * documents holding the name follow it, with how many, and that everything else that holds it does too; as a rename of a
 * name many documents hold can take a few seconds, it says it's working while it's on its way, its field and Cancel held,
 * and can't be sent twice. A name another word has is said beside the field in the server's words (`fieldSentences`);
 * any other refusal, such as people filing just then, above the buttons, what was typed kept.
 */
export function RenameDialog({ title, current, documents, note, submit, onClose }: RenameDialogProps) {
  const [name, setName] = useState(current ?? '')
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()
  const renaming = current !== undefined
  const trimmed = name.trim()
  const long = tooLong(name)
  const beside = long ? t('admin.settings.properties.tooLong') : fieldSentences(failure).get('name')
  const ready = trimmed !== '' && !long && trimmed !== current

  async function go() {
    if (!ready || busy) return
    setBusy(true)
    setFailure(undefined)
    try {
      await submit(trimmed)
      onClose()
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog title={title} isOpen onOpenChange={(open) => !open && !busy && onClose()}>
      {(close) => (
        <form
          className={formStyles.form}
          onSubmit={(event) => {
            event.preventDefault()
            void go()
          }}
        >
          <fieldset disabled={busy} className={formStyles.hold}>
            <TextField
              label={renaming ? t('admin.settings.properties.newName') : t('admin.settings.properties.name')}
              required
              autoFocus
              autoComplete="off"
              value={name}
              onChange={(next) => {
                setName(next)
                setFailure(undefined)
              }}
              description={note}
              error={beside}
            />
            {renaming && (
              <p className={formStyles.note}>
                {documents === undefined || documents === 0 ? t('admin.settings.properties.followNone') : plural('admin.settings.properties.follow', documents)}{' '}
                {t('admin.settings.properties.followAlso')}
              </p>
            )}
          </fieldset>
          <p role="status" className={styles.working}>
            {busy && renaming ? t('admin.settings.properties.renaming') : ''}
          </p>
          {beside === undefined && <Refusal failure={failure} />}
          <DialogButtons>
            <Button onPress={close} isDisabled={busy}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" variant="default" isDisabled={!ready} isPending={busy}>
              {renaming ? t('admin.settings.properties.renameButton') : t('admin.settings.properties.add')}
            </Button>
          </DialogButtons>
        </form>
      )}
    </Dialog>
  )
}
