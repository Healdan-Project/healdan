// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { Button, ContextMenu, Icon, IconButton, MenuItem, MenuSeparator, formatDateTime, formatVersion, initials, plural, t, type StringKey } from '@healdan/ui'
import { useCallback, useId, useLayoutEffect, useMemo, useRef, useState, type KeyboardEvent, type MouseEvent, type ReactNode } from 'react'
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
  /**
   * Restore This Version (user app gaps spec 5.3): with `canRestore` (the document's `canEdit`, and nobody holds it), each
   * row whose file isn't the current one offers it, after Preview and Download and in its menu
   */
  onRestore?: (row: Row) => void
  canRestore?: boolean
  /**
   * The document's own `fileVersion`, the current file (spec 5.2), which no row offers to restore. It stays right while the
   * newest version has no row yet; without it, the newest row's is taken.
   */
  currentFileVersion?: string
  /**
   * A pick use, with no menu or buttons (the helper's Open page): a click on a row, or Enter on it, chooses it, and `selected`
   * marks the one chosen. Rows then take the Tab key. The disclosure's own button, and the row's icons, don't choose it.
   */
  onPick?: (row: Row) => void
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
 * come: its count says so, and opening it loads them. Drawn as a timeline (web polish spec 7): a line with a dot per
 * version, the newest filled and tagged Current; who as initials and a name, with when under it; a row that kept the
 * file tagged; a comment as a note; and each row's Preview, Download and Restore as small icons named by the row, which
 * its right-click menu offers too.
 */
export function Versions({ versions, selected, onShowMore, loading = false, moreFailed = false, onPreview, onDownload, canOpen = true, onRestore, canRestore = false, currentFileVersion, onPick }: VersionsProps) {
  const groups = useMemo(() => groupVersions(versions), [versions])
  // A row that holds the document's current file (the newest, and one with a rename since) has nothing to restore
  const currentFile = currentFileVersion ?? versions[0]?.fileVersion
  // A timeline read after the document (someone saved since) has a newer current file at the top: that one too
  const newestFile = versions[0]?.fileVersion
  const aheadFile = newestFile !== undefined && currentFile !== undefined && isNewer(newestFile, currentFile) ? newestFile : undefined
  const restorable = (version: Row) => canRestore && onRestore !== undefined && version.fileVersion !== currentFile && version.fileVersion !== aheadFile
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

  // Show More Versions goes once the last page has come. If it had the focus, the focus goes to the first version that
  // page brought, or else to the last one there was, whose rows it added to, not to the page. Its ref is detached before
  // the new rows are put in, so the move waits for the layout effect. The versions there were are those of the last
  // render, whatever asked for the page: the button, a version's disclosure or a # loading on to its row (useVersions).
  const list = useRef<HTMLUListElement>(null)
  const before = useRef<ReadonlySet<string>>(new Set())
  const focusAfterMore = useRef(false)
  const more = useCallback((node: HTMLDivElement | null) => {
    if (!node) return
    return () => {
      if (node.contains(node.ownerDocument.activeElement)) focusAfterMore.current = true
    }
  }, [])
  useLayoutEffect(() => {
    if (focusAfterMore.current) {
      focusAfterMore.current = false
      const target = groups.find((group) => !before.current.has(group.major)) ?? groups.findLast((group) => before.current.has(group.major))
      if (target) list.current?.querySelector<HTMLElement>(`[data-major="${target.major}"]`)?.focus()
    }
    before.current = new Set(groups.map((group) => group.major))
  })

  const row = (version: Row, name: string, beside?: ReactNode) => (
    <>
      <span className={styles.versionLine}>
        <span className={styles.versionName}>{name}</span>
        {beside}
        {(onPreview || onDownload || restorable(version)) && (
          <span className={styles.versionActions}>
            {onPreview && (
              <IconButton size="small" variant="quiet" icon="eye" label={t('details.versionPreview', { version: formatVersion(version.version) })} onPress={() => onPreview(version.version)} />
            )}
            {onDownload && (
              <IconButton
                size="small"
                variant="quiet"
                icon="download"
                label={t('details.versionDownload', { version: formatVersion(version.version) })}
                isDisabled={!canOpen}
                onPress={() => onDownload(version.version)}
              />
            )}
            {restorable(version) && (
              <IconButton size="small" variant="quiet" icon="restore" label={t('details.versionRestore', { version: formatVersion(version.version) })} onPress={() => onRestore?.(version)} />
            )}
          </span>
        )}
      </span>
      {(version.by?.name || version.date) && (
        <span className={styles.versionWho}>
          {/* No name, no circle */}
          {version.by?.name && (
            <span className={styles.versionAvatar} aria-hidden="true">
              {initials(version.by.name)}
            </span>
          )}
          <span className={styles.versionWhoText}>
            {version.by?.name && <span>{version.by.name}</span>}
            {version.date && <span className={styles.versionMeta}>{formatDateTime(version.date)}</span>}
          </span>
        </span>
      )}
      {!isSave(version) && <span className={styles.versionKind}>{keptFile(version)}</span>}
      {version.comment && <span className={styles.versionComment}>{version.comment}</span>}
    </>
  )

  // A row's menu (spec 5.3, R2): what its icons offer, by the row's `data-version`; none where it offers nothing
  const menuItems = (version: Row) => {
    if (!onPreview && !onDownload && !restorable(version)) return undefined
    const name = formatVersion(version.version)
    return (
      <>
        {onPreview && (
          <MenuItem id="preview" icon="eye" onAction={() => onPreview(version.version)}>
            {t('details.versionPreview', { version: name })}
          </MenuItem>
        )}
        {onDownload && (
          <MenuItem id="download" icon="download" isDisabled={!canOpen} onAction={() => onDownload(version.version)}>
            {t('details.versionDownload', { version: name })}
          </MenuItem>
        )}
        {restorable(version) && (
          <>
            {(onPreview || onDownload) && <MenuSeparator />}
            <MenuItem id="restore" icon="restore" onAction={() => onRestore?.(version)}>
              {t('details.versionRestoreMenu')}
            </MenuItem>
          </>
        )}
      </>
    )
  }
  const rowOf = (version: string | undefined) => versions.find((one) => one.version === version)

  return (
    <>
      {groups.length === 0 ? (
        <p className={styles.versionsNote}>{t('details.noVersions')}</p>
      ) : (
        <ContextMenu<Row>
          target="[data-version]"
          subjectOf={(element) => {
            const version = rowOf(element.dataset.version)
            return version && menuItems(version) ? version : undefined
          }}
          label={(version) => t('menu.for', { name: t('details.version', { version: formatVersion(version.version) }) })}
          // The row as it is now, or none once it has gone, which closes the menu
          items={(version) => {
            const now = rowOf(version.version)
            return now && menuItems(now)
          }}
        >
          <ul ref={list} className={styles.versions}>
            {groups.map((group, index) => {
              // While more are to load, a version whose first row hasn't come may have earlier rows on the pages to come
              const partial = onShowMore !== undefined && !isComplete(group)
              return (
                <Group
                  key={group.major}
                  group={group}
                  newest={index === 0}
                  partial={partial}
                  isOpen={open.has(group.major)}
                  onToggle={() => toggle(group, partial)}
                  selected={selected}
                  row={row}
                  onPick={onPick}
                />
              )
            })}
          </ul>
        </ContextMenu>
      )}
      {onShowMore && (
        <div ref={more} className={styles.versionsMore}>
          {/* Pending, not disabled, while the page comes: a disabled button loses the focus */}
          <Button isPending={loading} onPress={onShowMore}>
            {t('details.versionsMore')}
          </Button>
          {moreFailed && !loading && <p className={styles.versionsNote}>{t('details.versionsMoreFailed')}</p>}
        </div>
      )}
    </>
  )
}

interface GroupProps {
  group: VersionGroup
  /** The document's newest version, the current one: its dot is filled and it's tagged Current */
  newest: boolean
  partial: boolean
  isOpen: boolean
  onToggle: () => void
  selected?: string
  row: (version: Row, name: string, beside?: ReactNode) => ReactNode
  onPick?: (row: Row) => void
}

function Group({ group, newest, partial, isOpen, onToggle, selected, row, onPick }: GroupProps) {
  const earlierId = useId()
  const { latest, earlier } = group
  const versionName = formatVersion(`${group.major}.0`)
  const current = (version: Row) => (version.version === selected ? 'true' : undefined)
  // A pick use: the row is chosen by a click or Enter, and it's a Tab stop; its disclosure and icons are buttons of their own
  const picks = (version: Row) =>
    onPick
      ? {
          tabIndex: 0,
          onClick: (event: MouseEvent<HTMLElement>) => {
            if (!(event.target as Element).closest('button')) onPick(version)
          },
          onKeyDown: (event: KeyboardEvent<HTMLElement>) => {
            if (event.key === 'Enter' && event.target === event.currentTarget) onPick(version)
          },
        }
      : { tabIndex: -1 }
  const hasDisclosure = earlier.length > 0 || partial
  const count = partial ? (earlier.length > 0 ? plural('versionsEarlierMore', earlier.length) : t('details.versionsEarlierUnknown')) : plural('versionsEarlier', earlier.length)
  const showsEarlier = isOpen && earlier.length > 0
  // The row a # named stays marked while its version is closed: on the version's own row
  const holdsSelected = !isOpen && earlier.some((version) => version.version === selected)
  // A disclosure that goes while it has the focus (its version opened to load more, and nothing more of it came) leaves
  // the focus on the version's row, not the page, as Show More Versions does when it goes (Versions). React detaches the ref before it removes the element.
  const versionRow = useRef<HTMLDivElement>(null)
  const disclosure = useCallback((node: HTMLSpanElement | null) => {
    if (!node) return
    return () => {
      if (node.contains(node.ownerDocument.activeElement)) versionRow.current?.focus()
    }
  }, [])

  return (
    <li className={newest ? `${styles.versionGroup} ${styles.versionNewest}` : styles.versionGroup}>
      <div ref={versionRow} {...picks(latest)} data-major={group.major} data-version={latest.version} className={styles.version} aria-current={holdsSelected ? 'true' : current(latest)}>
        {row(
          latest,
          t('details.version', { version: versionName }),
          <>
            {latest.version !== `${group.major}.0` && <span className={styles.versionLatest}>{t('details.versionLatest', { version: formatVersion(latest.version) })}</span>}
            {newest && <span className={styles.versionCurrent}>{t('details.versionCurrent')}</span>}
          </>,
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
            // Focusable by script only, as the version's row is, so its menu's focus goes to it and back
            <li key={version.version} {...picks(version)} data-version={version.version} className={styles.version} aria-current={current(version)}>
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

/** Whether version `a` (such as `5.0`) comes after `b`, by major then minor number; false when either can't be read */
function isNewer(a: string, b: string): boolean {
  const [aMajor = Number.NaN, aMinor = 0] = a.split('.').map(Number)
  const [bMajor = Number.NaN, bMinor = 0] = b.split('.').map(Number)
  return aMajor !== bMajor ? aMajor > bMajor : aMinor > bMinor
}
