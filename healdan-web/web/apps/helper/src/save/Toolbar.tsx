// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useState } from 'react'
import { TopBar } from '@healdan/shell'
import { IconButton } from '@healdan/ui'
import { t } from '../strings'
import { SCOPE_NAMES, SCOPES, takesWithin, type Browse, type SearchScope } from './useBrowse'
import styles from './save.module.css'

/**
 * The Save page's top bar: Healdan's mark and name (not a link: the page has nowhere else to go), Back, Forward and Up,
 * and the native window's search, its scope picked first (Matters, as the native window starts in Save: the matter is
 * what a person looks for first). Folders and
 * documents are searched within the matter shown, or the folder shown outside a matter, as the native window's are. No
 * Help or person menu.
 */
export function Toolbar({ browse }: { browse: Browse }) {
  const [scope, setScope] = useState<SearchScope>('matters')
  const [words, setWords] = useState('')
  const folder = browse.folder
  const matterStep = folder?.path.find((step) => step.kind === 'matter')
  const within = folder && takesWithin(scope) ? (matterStep ? { id: matterStep.id, name: folder.matter?.display ?? matterStep.name } : { id: folder.id, name: folder.name }) : undefined
  const scopeWords = t(SCOPE_NAMES[scope]).toLowerCase()

  const search = (
    <div className={styles.saveTools}>
      <span className={styles.saveNav}>
        {/* Off with aria-disabled, not disabled, so a button that a press leaves with nowhere to go keeps the focus */}
        <IconButton variant="quiet" icon="chevronLeft" label={t('helper.nav.back')} aria-disabled={!browse.canBack} onPress={browse.back} />
        <IconButton variant="quiet" icon="chevronRight" label={t('helper.nav.forward')} aria-disabled={!browse.canForward} onPress={browse.forward} />
        <IconButton variant="quiet" icon="chevronUp" label={t('helper.nav.up')} aria-disabled={!browse.canUp} onPress={browse.up} />
      </span>
      <form
        role="search"
        className={styles.saveSearch}
        onSubmit={(event) => {
          event.preventDefault()
          const q = words.trim()
          if (q !== '') browse.open({ kind: 'search', scope, words: q, ...(within ? { within: within.id } : {}) })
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
          placeholder={within ? t('helper.search.within', { scope: scopeWords, name: within.name }) : t('helper.search.placeholder', { scope: scopeWords })}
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
