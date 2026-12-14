// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import { docReferenceOf, TopBar } from '@healdan/shell'
import { IconButton } from '@healdan/ui'
import { t } from '../strings'
import { SCOPE_NAMES, SCOPES, takesWithin, type Browse, type SearchScope } from './useBrowse'
import styles from './browse.module.css'

export interface ToolbarProps {
  browse: Browse
  /**
   * The scope the search starts on, as the native window's: Matters on the Save page, where the matter is what a person
   * looks for first, and Documents on the Open page
   */
  startScope: SearchScope
  /** Whether Enter on a doc # (`#1234`, `#1234 v2`, `#1234.2`) goes to that document: the Open page's search does, in any scope */
  jump: boolean
}

/**
 * The Save and Open pages' top bar: Healdan's mark and name (not a link: the page has nowhere else to go), Back, Forward
 * and Up, and the native window's search, its scope picked first. Folders and documents are searched within the matter
 * shown, or the folder shown outside a matter, as the native window's are. Showing Recent Clients switches the scope to
 * Clients, as the native window's Clients place does (which lists nothing), for the person who reaches for the search
 * next. No Help or person menu.
 */
export function Toolbar({ browse, startScope, jump }: ToolbarProps) {
  const [scope, setScope] = useState<SearchScope>(startScope)
  const [words, setWords] = useState('')
  // The place last shown, so a move to Recent Clients, from the pane or by Back and Forward, switches the scope once
  const [seen, setSeen] = useState(browse.shown)
  if (seen !== browse.shown) {
    setSeen(browse.shown)
    if (browse.shown.kind === 'recent' && browse.shown.of === 'clients') setScope('clients')
  }
  const folder = browse.folder
  const matterStep = folder?.path.find((step) => step.kind === 'matter')
  const within = folder && takesWithin(scope) ? (matterStep ? { id: matterStep.id, name: folder.matter?.display ?? matterStep.name } : { id: folder.id, name: folder.name }) : undefined
  const scopeWords = t(SCOPE_NAMES[scope]).toLowerCase()

  const search = (
    <div className={styles.browseTools}>
      <span className={styles.browseNav}>
        {/* Off with aria-disabled, not disabled, so a button that a press leaves with nowhere to go keeps the focus */}
        <IconButton variant="quiet" icon="chevronLeft" label={t('helper.nav.back')} aria-disabled={!browse.canBack} onPress={browse.back} />
        <IconButton variant="quiet" icon="chevronRight" label={t('helper.nav.forward')} aria-disabled={!browse.canForward} onPress={browse.forward} />
        <IconButton variant="quiet" icon="chevronUp" label={t('helper.nav.up')} aria-disabled={!browse.canUp} onPress={browse.up} />
      </span>
      <form
        role="search"
        className={styles.browseSearch}
        onSubmit={(event) => {
          event.preventDefault()
          const q = words.trim()
          const ref = jump ? docReferenceOf(q) : undefined
          if (ref !== undefined) browse.open({ kind: 'jump', ref })
          else if (q !== '') browse.open({ kind: 'search', scope, words: q, ...(within ? { within: within.id } : {}) })
        }}
      >
        <select aria-label={t('helper.search.scope')} value={scope} onChange={(event) => setScope(event.target.value as SearchScope)}>
          {SCOPES.map((one) => (
            <option key={one} value={one}>
              {t(SCOPE_NAMES[one])}
            </option>
          ))}
        </select>
        <input
          type="search"
          aria-label={t('helper.search.label')}
          placeholder={
            within
              ? t('helper.search.within', { scope: scopeWords, name: within.name })
              : jump
                ? t('helper.search.placeholderJump', { scope: scopeWords })
                : t('helper.search.placeholder', { scope: scopeWords })
          }
          value={words}
          onChange={(event) => setWords(event.target.value)}
          // Esc here empties the box, as a search box's Esc does, and never cancels the window
          onKeyDown={(event) => {
            if (event.key !== 'Escape') return
            event.preventDefault()
            setWords('')
          }}
        />
      </form>
    </div>
  )
  return <TopBar brand={(props) => <span {...props} />} search={search} controls={null} />
}
