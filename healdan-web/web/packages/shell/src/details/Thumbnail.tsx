// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useState } from 'react'
import { apiPath, type components } from '@healdan/api'
import { fileIcon, Icon } from '@healdan/ui'
import { useApi } from '../services'
import styles from './details.module.css'

type S = components['schemas']

/** How long a missing thumbnail waits before it's asked for again, and how many times */
export const THUMBNAIL_RETRY_MS = 5000
const THUMBNAIL_TRIES = 4

/**
 * The server's thumbnail, a PNG of the first page, addressed by the file version so a new version's is never the old one
 * from the browser's cache (key the component by it too). A document with none yet (404), or one the person can't open,
 * shows the icon of its kind instead of a broken image; one that's missing is asked for again a little later, as the
 * server makes it in the background after a filing or a save. Nothing sits on it (web polish spec 6): `onOpen`, the User
 * app's Quick Look, is a click on it, and it isn't a Tab stop, as the group's Preview is the keyboard's way.
 */
export function Thumbnail({ document, onOpen }: { document: S['DocumentView']; onOpen?: () => void }) {
  const api = useApi()
  const [failed, setFailed] = useState(false)
  const [tries, setTries] = useState(1)
  useEffect(() => {
    if (!failed || tries >= THUMBNAIL_TRIES) return
    const timer = setTimeout(() => {
      setTries((now) => now + 1)
      setFailed(false)
    }, THUMBNAIL_RETRY_MS)
    return () => clearTimeout(timer)
  }, [failed, tries])
  return (
    <div className={onOpen ? `${styles.thumb} ${styles.thumbOpens}` : styles.thumb} onClick={onOpen}>
      {document.canOpen && !failed ? (
        <img key={tries} src={api.url(apiPath`/v1/documents/${document.docNumber}/thumbnail`, { v: document.fileVersion })} alt="" className={styles.thumbImage} onError={() => setFailed(true)} />
      ) : (
        <Icon {...fileIcon(document.name)} size={48} />
      )}
    </div>
  )
}
