// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { Button, Icon, formatDateTime, formatVersion, plural, t, type StringKey } from '@healdan/ui'
import { useCallback, useId, useMemo, useRef, useState, type ReactNode } from 'react'
import styles from './details.module.css'
import { groupVersions, isComplete, isSave, type VersionGroup } from './versionGroups'

type S = components['schemas']
type Row = S['VersionView']

export interface VersionsProps {
  versions: Row[]
  /** The version a # named (`#10388.2`) */
  selected?: string
  /** There while more are to load */
  onShowMore?: () => void
  loading?: boolean
  /** The last page asked for didn't come; Show More Versions asks again */
  moreFailed?: boolean
  /** Each row's Preview opens Quick Look on that version, and its Download saves that version's file; Download is disabled without `canOpen` (the Download permission); Preview needs the Preview permission instead, which the server checks */
  onPreview?: (version: string) => void
  onDownload?: (version: string) => void
  canOpen?: boolean
}

/** What a row that isn't a save did, by CE's event (`listVersions`: the rows whose `fileVersion` isn't their `version`) */
const KEPT_FILE: Record<string, StringKey> = {
  'event.changed': 'details.versionChanged',
  'event.moved': 'details.versionMoved',
  'event.renamed': 'details.versionRenamed',
}

/**
 * A document's timeline, newest first as the server gives it, grouped by version (#303): each version's newest row, with a
 * disclosure that opens its earlier rows under it. The Versions tab names it (DetailsPanel). A # that names an earlier row
 * opens its version. While more are to load, a version whose first row (`2.0`) hasn't come may have earlier rows still to
 * come: its count says so, and opening it loads them.
 */
export function Versions({ versions, selected, onShowMore, loading = false, moreFailed = false, onPreview, onDownload, canOpen = true }: VersionsProps) {
  const groups = useMemo(() => groupVersions(versions), [versions])
  const [open, setOpen] = useState<ReadonlySet<string>>(() => new Set())

  // The version a # named opens, once its row has come, unless it's the row the version shows anyway
  const selectedGroup = selected === undefined ? undefined : groups.find((group) => group.earlier.some((row) => row.version === selected))?.major
  // Adjusted while rendering, as React's docs have it for state that follows a prop, so the row is never drawn hidden first
  const [openedFor, setOpenedFor] = useState<string | undefined>()
  if (selectedGroup !== undefined && selectedGroup !== openedFor) {
    setOpenedFor(selectedGroup)
    setOpen((was) => (was.has(selectedGroup) ? was : new Set(was).add(selectedGroup)))
  }

  const toggle = (group: VersionGroup, partial: boolean) => {
    const opening = !open.has(group.major)
    setOpen((was) => {
      const next = new Set(was)
      if (opening) next.add(group.major)
      else next.delete(group.major)
      return next
    })
    if (opening && partial && !loading) onShowMore?.()
  }

  const row = (version: Row, name: string, beside?: ReactNode) => (
    <>
      <span className={styles.versionName}>{name}</span>
      {beside}
      {version.date && <span className={styles.versionMeta}>{formatDateTime(version.date)}</span>}
      {version.by?.name && <span className={styles.versionMeta}>{version.by.name}</span>}
      {!isSave(version) && <span className={styles.versionKind}>{keptFile(version)}</span>}
      {(onPreview || onDownload) && (
        <span className={styles.versionActions}>
          {onPreview && (
            <Button variant="quiet" aria-label={t('details.versionPreview', { version: formatVersion(version.version) })} onPress={() => onPreview(version.version)}>
              {t('details.preview')}
            </Button>
          )}
          {onDownload && (
            <Button variant="quiet" isDisabled={!canOpen} aria-label={t('details.versionDownload', { version: formatVersion(version.version) })} onPress={() => onDownload(version.version)}>
              {t('details.download')}
            </Button>
          )}
        </span>
      )}
      {version.comment && <span className={styles.versionComment}>{version.comment}</span>}
    </>
  )

  return (
    <>
      {groups.length === 0 ? (
        <p className={styles.note}>{t('details.noVersions')}</p>
      ) : (
        <ul className={styles.versions}>
          {groups.map((group) => {
            // While more are to load, a version whose first row hasn't come may have earlier rows on the pages to come
            const partial = onShowMore !== undefined && !isComplete(group)
            return (
              <Group key={group.major} group={group} partial={partial} isOpen={open.has(group.major)} onToggle={() => toggle(group, partial)} selected={selected} row={row} />
            )
          })}
        </ul>
      )}
      {onShowMore && (
        <div className={styles.more}>
          <Button isDisabled={loading} onPress={onShowMore}>
            {t('details.versionsMore')}
          </Button>
          {moreFailed && !loading && <p className={styles.note}>{t('details.versionsMoreFailed')}</p>}
        </div>
      )}
    </>
  )
}

interface GroupProps {
  group: VersionGroup
  partial: boolean
  isOpen: boolean
  onToggle: () => void
  selected?: string
  row: (version: Row, name: string, beside?: ReactNode) => ReactNode
}

function Group({ group, partial, isOpen, onToggle, selected, row }: GroupProps) {
  const earlierId = useId()
  const { latest, earlier } = group
  const versionName = formatVersion(`${group.major}.0`)
  const current = (version: Row) => (version.version === selected ? 'true' : undefined)
  const hasDisclosure = earlier.length > 0 || partial
  const count = partial ? (earlier.length > 0 ? plural('versionsEarlierMore', earlier.length) : t('details.versionsEarlierUnknown')) : plural('versionsEarlier', earlier.length)
  const showsEarlier = isOpen && earlier.length > 0
  // The row a # named stays marked while its version is closed: on the version's own row
  const holdsSelected = !isOpen && earlier.some((version) => version.version === selected)
  // A disclosure that goes while it has the focus (its version opened to load more, and nothing more of it came) leaves
  // the focus on the version's row, not the page. React detaches the ref before it removes the element.
  const versionRow = useRef<HTMLDivElement>(null)
  const disclosure = useCallback((node: HTMLSpanElement | null) => {
    if (!node) return
    return () => {
      if (node.contains(node.ownerDocument.activeElement)) versionRow.current?.focus()
    }
  }, [])

  return (
    <li className={styles.versionGroup}>
      <div ref={versionRow} tabIndex={-1} className={styles.version} aria-current={holdsSelected ? 'true' : current(latest)}>
        {row(
          latest,
          t('details.version', { version: versionName }),
          latest.version !== `${group.major}.0` && <span className={styles.versionLatest}>{t('details.versionLatest', { version: formatVersion(latest.version) })}</span>,
        )}
        {hasDisclosure && (
          <span ref={disclosure} className={styles.versionDisclosure}>
            <Button variant="quiet" aria-expanded={isOpen} aria-controls={showsEarlier ? earlierId : undefined} aria-label={t('details.versionsEarlierOf', { earlier: count, version: versionName })} onPress={onToggle}>
              <Icon name={isOpen ? 'chevronDown' : 'chevronRight'} size={14} />
              {count}
            </Button>
          </span>
        )}
      </div>
      {showsEarlier && (
        <ul id={earlierId} className={styles.versionsEarlier}>
          {earlier.map((version) => (
            <li key={version.version} className={styles.version} aria-current={current(version)}>
              {row(version, t('details.version', { version: formatVersion(version.version) }))}
            </li>
          ))}
        </ul>
      )}
    </li>
  )
}

function keptFile(row: Row): string {
  // Only the map's own keys: an event named like a property every object has (toString) isn't one
  const key = row.event && Object.hasOwn(KEPT_FILE, row.event) ? KEPT_FILE[row.event] : undefined
  return key ? t(key) : t('details.versionKeptFile', { version: formatVersion(row.fileVersion) })
}
