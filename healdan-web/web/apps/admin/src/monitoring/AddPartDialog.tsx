// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { fieldErrors } from '@healdan/shell'
import { Button, Dialog, DialogButtons, formatCount, SelectField, TextField } from '@healdan/ui'
import { Refusal } from '../forms/Refusal'
import { t } from '../strings'
import formStyles from '../forms/Form.module.css'
import { MAX_PART, partProblem } from './levelQueries'
import styles from './DetailLevels.module.css'

type A = adminComponents['schemas']

export interface AddPartDialogProps {
  /** The levels offered, quietest first, as the server lists them */
  levels: readonly A['LogLevelName'][]
  /** The packages to suggest, Healdan's own, as the server lists them */
  suggestions: readonly string[]
  /** Sets the part's level; a refusal it throws stays in the dialog */
  submit: (logger: string, level: A['LogLevelName']) => Promise<void>
  onClose: () => void
}

/**
 * Add a Part… (Stage 2 spec 7.13): a logger's name, a package's or a class's, with Healdan's own packages offered under
 * the field, each filling it at a press, and its level, Debug to begin with. What the server wouldn't take as a name (the
 * root, more than 245 characters, not names joined by dots, or a name with no dot at Debug or Trace) is said beside the
 * field before Add; a `422` beside it in
 * the catalogue's words, and a `409` (a part that would write secrets at that level) in the server's sentence above the
 * buttons, what was typed kept. It holds while the change is on its way.
 */
export function AddPartDialog({ levels, suggestions, submit, onClose }: AddPartDialogProps) {
  const [name, setName] = useState('')
  const [level, setLevelChosen] = useState<A['LogLevelName']>(levels.includes('DEBUG') ? 'DEBUG' : (levels[0] ?? 'DEBUG'))
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<unknown>()
  const trimmed = name.trim()
  const problem = partProblem(name, level)
  const served = fieldErrors(failure)
  const beside = problem !== undefined ? t(problem, { max: formatCount(MAX_PART) }) : served.get('logger')
  const levelBeside = served.get('level')
  const ready = trimmed !== '' && problem === undefined

  async function go() {
    if (!ready || busy) return
    setBusy(true)
    setFailure(undefined)
    try {
      await submit(trimmed, level)
      onClose()
    } catch (error) {
      setFailure(error)
    } finally {
      setBusy(false)
    }
  }

  function changeName(next: string) {
    setName(next)
    setFailure(undefined)
  }

  return (
    <Dialog title={t('admin.addPart.title')} isOpen onOpenChange={(open) => !open && !busy && onClose()}>
      {(close) => (
        <form
          className={formStyles.form}
          onSubmit={(event) => {
            event.preventDefault()
            void go()
          }}
        >
          <fieldset disabled={busy} className={formStyles.hold}>
            <TextField label={t('admin.addPart.name')} required autoFocus autoComplete="off" value={name} onChange={changeName} description={t('admin.addPart.nameNote')} error={beside} />
            {suggestions.length > 0 && (
              <div role="group" aria-label={t('admin.addPart.suggestions')} className={styles.suggestions}>
                <span className={styles.suggestionsLabel} aria-hidden="true">
                  {t('admin.addPart.suggestions')}
                </span>
                <div className={styles.suggestionList}>
                  {suggestions.map((suggestion) => (
                    <button key={suggestion} type="button" className={styles.suggestion} onClick={() => changeName(suggestion)}>
                      {suggestion}
                    </button>
                  ))}
                </div>
              </div>
            )}
            <SelectField
              label={t('admin.addPart.level')}
              value={level}
              onChange={(next) => {
                const chosen = levels.find((one) => one === next)
                if (chosen !== undefined) setLevelChosen(chosen)
                setFailure(undefined)
              }}
              options={levels.map((one) => ({ value: one, label: t(`admin.levels.level.${one}`) }))}
              error={levelBeside}
            />
          </fieldset>
          {beside === undefined && levelBeside === undefined && <Refusal failure={failure} />}
          <DialogButtons>
            <Button onPress={close} isDisabled={busy}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" variant="default" isDisabled={!ready} isPending={busy}>
              {t('admin.addPart.add')}
            </Button>
          </DialogButtons>
        </form>
      )}
    </Dialog>
  )
}
