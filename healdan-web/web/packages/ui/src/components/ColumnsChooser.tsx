// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useId, useLayoutEffect, useRef, useState, type DragEvent, type FocusEvent, type KeyboardEvent, type MouseEvent } from 'react'
import { Checkbox, CheckboxGroup, Label } from 'react-aria-components'
import { announcePolitely } from '../announcer'
import { Icon } from '../icons'
import { t } from '../strings'
import { IconButton } from './IconButton'
// The panel's stylesheet, which holds the chooser's rows too: ColumnsPanel.test.tsx reads their rules from it
import styles from './ColumnsPanel.module.css'

/** What a drag of a shown column carries: a type of its own, which no list, row or folder takes */
const PANEL_COLUMN_TYPE = 'application/x-healdan-panel-column'

export interface ColumnsChooserProps {
  /**
   * Every column the list offers, in spec §4.7's order. Those of a `group` stand together under its name in More Columns,
   * where the first of them is, even when they don't follow each other here. A `note` is what the name needs beside it to be
   * understood, drawn quietly and cut short with the name; it describes the tick box, whose name stays the column's.
   */
  offered: { id: string; name: string; group?: string; note?: string }[]
  /** The shown columns' ids, in their order: Title's first, then only ids `offered` has (any other isn't drawn) */
  shown: string[]
  onShow: (id: string) => void
  onHide: (id: string) => void
  /** Moves a shown column to the index it ends at among the shown ones, never 0 (Title's) */
  onMove: (id: string, to: number) => void
  /**
   * `panel` (the default): one list above the other in a box that scrolls, as a list's Columns pop-up has room for.
   * `page`: side by side at their full height, for a page, which scrolls as a whole; Shown says it's in order, and a
   * column's tick box is drawn as what pressing it does, a × at a shown one's end and a + before one that isn't.
   */
  layout?: 'panel' | 'page'
}

// The keys that move through the columns, and where each goes from the column at `from` of `count`
const STEPS: Record<string, (from: number, count: number) => number> = {
  ArrowDown: (from) => from + 1,
  ArrowRight: (from) => from + 1,
  ArrowUp: (from) => from - 1,
  ArrowLeft: (from) => from - 1,
  Home: () => 0,
  End: (_, count) => count - 1,
}

/** How far, in pixels, a hand clicking again and again on one spot may stray from it */
const STILL = 4

/** The columns in runs, one for each group and one for those of none, each where its first column is */
function runsOf(columns: ColumnsChooserProps['offered']) {
  const runs = new Map<string | undefined, ColumnsChooserProps['offered']>()
  for (const column of columns) {
    const run = runs.get(column.group)
    if (run) run.push(column)
    else runs.set(column.group, [column])
  }
  return [...runs].map(([group, columns]) => ({ group, columns }))
}

/** A column's name in its row, with its note beside it; the tooltip is the note, as the row may cut it short */
function ColumnName({ name, note, noteId }: { name: string; note: string | undefined; noteId: string }) {
  return (
    <span className={styles.name} title={note}>
      {name}
      {note !== undefined && (
        <>
          {' '}
          <span id={noteId} className={styles.note}>
            {note}
          </span>
        </>
      )}
    </span>
  )
}

/** A column's tick box in the panel */
function checkboxOf(panel: HTMLElement | null, id: string | undefined): HTMLInputElement | undefined {
  const row = [...(panel?.querySelectorAll<HTMLElement>('[data-column]') ?? [])].find((element) => element.dataset.column === id)
  return row?.querySelector('input') ?? undefined
}

function focusOn(element: HTMLElement | undefined | null) {
  if (element && element.ownerDocument.activeElement !== element) element.focus()
}

/**
 * The two lists of a Columns panel (spec §4.5), without its dialog's title, its "For …" line or Reset: the admin's list
 * columns by Class draw them too. Shown, the shown columns in their order, Title first and always shown, then More
 * Columns, the rest the list offers, in its order, those of a group under the group's name. A tick shows a column at the end
 * of Shown and an untick hides it, at once: the caller keeps the columns, and the chooser draws what it is given.
 *
 * Only a shown column's tick box hides it (#434): a click on the rest of its row chooses the column, by giving its tick
 * box the focus. The column the keys are on (or were last on) is the chosen one, the chooser's own to keep: its row is
 * drawn as chosen and holds Move Up and Move Down, which move it, as Alt with the up or down arrow does from its tick box.
 * A shown column but Title also drags within Shown, by the browser's own drag and drop, so React Aria's isn't loaded for
 * it; a grip says so on the row under the pointer and on the chosen one. Under More Columns there is no order to change,
 * so a click anywhere on a row shows its column.
 *
 * The columns are two groups of tick boxes, one stop for Tab across both: the column last focused, Title at first.
 * The arrow keys, Home and End move through both groups, and Space ticks. A tick box rather than a list box's options, as
 * ticking is what a person is asked to do, and Title's stays focusable, read-only, saying it is Always Shown. In the
 * page's layout they are the same tick boxes with other faces, so the keys and a screen reader find the two layouts alike.
 */
export function ColumnsChooser({ offered, shown, onShow, onHide, onMove, layout = 'panel' }: ColumnsChooserProps) {
  const ids = useId()
  const page = layout === 'page'
  const names = new Map(offered.map((column) => [column.id, column.name]))
  const nameOf = (id: string) => names.get(id) ?? id
  const notes = new Map(offered.map((column) => [column.id, column.note]))
  const noteId = (id: string) => `${ids}-note-${id}`
  const title = shown[0]
  // The shown columns drawn: Title, always, and the others the list offers. Every index the panel reports is in these.
  const listed = shown.filter((id, index) => index === 0 || names.has(id))
  const more = offered.filter((column) => !listed.includes(column.id))
  /** A shown column and its place among them: "Version, 3 of 4" */
  const place = (id: string, index: number) => t('columns.place', { column: nameOf(id), n: index + 1, total: listed.length })

  // The column the keys are on, or were last on: the chosen one, whose row holds Move Up and Move Down, and the list's
  // stop for Tab
  const [current, setCurrent] = useState<string>()
  const stop = current !== undefined && names.has(current) ? current : title

  const panel = useRef<HTMLDivElement>(null)
  const up = useRef<HTMLButtonElement>(null)
  const down = useRef<HTMLButtonElement>(null)
  // Where the focus goes once the caller's new columns are drawn: a column ticked or unticked is drawn afresh in the other
  // section, and the focus goes with it. A moved column's row may be put in its new place by taking it out of the page,
  // which loses the focus, so the focus is put back on what moved it, its tick box or its Move button; a Move button that
  // can move its column no further gives the focus to the column, which says its new place, so it isn't left on a button
  // that can't be pressed.
  const following = useRef<{ id: string; shown: boolean }>(undefined)
  const moved = useRef<{ id: string; to: number; by: 'box' | 'up' | 'down' }>(undefined)
  // The column whose row holds the focus. When the caller draws other columns, as after a refused change, a row drawn
  // afresh in the other section loses it, and the column's tick box takes it back.
  const holding = useRef<string>(undefined)
  useLayoutEffect(() => {
    const column = following.current
    if (column && listed.includes(column.id) === column.shown) {
      following.current = undefined
      focusOn(checkboxOf(panel.current, column.id))
    }
    const last = moved.current
    if (last && listed.indexOf(last.id) === last.to) {
      moved.current = undefined
      const button = last.by === 'up' ? up.current : last.by === 'down' ? down.current : null
      const box = checkboxOf(panel.current, last.id)
      focusOn(button && !button.disabled ? button : box)
      // The list scrolls with it: what still has the focus isn't scrolled to, and React puts the scroll back as it was
      box?.closest('[data-column]')?.scrollIntoView?.({ block: 'nearest' })
    }
    const doc = panel.current?.ownerDocument
    if (holding.current !== undefined && doc?.activeElement === doc?.body) focusOn(checkboxOf(panel.current, holding.current))
  })

  // Once the focus has moved on to another column or out of the list, nothing waits to take it
  function onFocus(event: FocusEvent<HTMLDivElement>) {
    const focused: EventTarget = event.target
    holding.current = event.target.closest<HTMLElement>('[data-column]')?.dataset.column
    if (following.current && focused !== checkboxOf(panel.current, following.current.id)) following.current = undefined
    if (moved.current && !(focused instanceof Element && focused.closest<HTMLElement>('[data-column]')?.dataset.column === moved.current.id)) moved.current = undefined
  }

  // The focus left the row. A row taken out of the page says nothing, and a window left behind keeps its focused element.
  function onBlur(event: FocusEvent<HTMLDivElement>) {
    if (event.target.ownerDocument.activeElement !== event.target) holding.current = undefined
  }

  function show(id: string) {
    following.current = { id, shown: true }
    onShow(id)
  }

  function hide(id: string) {
    if (id === title) return
    following.current = { id, shown: false }
    onHide(id)
  }

  // The move is said once it's made, as nothing on the button changes but its description. What had the focus keeps it.
  function move(id: string, to: number, by: 'box' | 'up' | 'down') {
    const held = by === 'box' ? checkboxOf(panel.current, id) : by === 'up' ? up.current : down.current
    if (held && held.ownerDocument.activeElement === held) moved.current = { id, to, by }
    onMove(id, to)
    announcePolitely(place(id, to))
  }

  // The latest click on a Move button, and where. The button goes with its row, so the next click there would be on the row
  // that took its place, and would choose that column: while the pointer stays, it goes on moving the same column instead.
  const pressed = useRef<{ id: string; by: 'up' | 'down'; x: number; y: number }>(undefined)
  const strayed = (event: MouseEvent) => pressed.current !== undefined && Math.hypot(event.clientX - pressed.current.x, event.clientY - pressed.current.y) > STILL

  function onClickCapture(event: MouseEvent<HTMLDivElement>) {
    const target = event.target instanceof Node ? event.target : null
    const by = up.current?.contains(target) ? 'up' : down.current?.contains(target) ? 'down' : undefined
    if (by) {
      // The button's own press moves the column. A screen reader's click has no place.
      pressed.current = current !== undefined && event.detail > 0 ? { id: current, by, x: event.clientX, y: event.clientY } : undefined
      return
    }
    const last = pressed.current
    if (!last || last.id !== current || strayed(event)) {
      pressed.current = undefined
      return
    }
    event.stopPropagation()
    const from = listed.indexOf(last.id)
    const to = last.by === 'up' ? from - 1 : from + 1
    if (from >= 1 && to >= 1 && to < listed.length) {
      // The press took the focus off the button
      focusOn(last.by === 'up' ? up.current : down.current)
      move(last.id, to, last.by)
    } else focusOn(checkboxOf(panel.current, last.id))
  }

  // A click on a row but not on its tick box or a button of its own: it chooses a shown column, by the focus, and shows
  // one that isn't shown. The tick box is the control for the keys and for a screen reader; this is the pointer's way.
  function onRowClick(event: MouseEvent<HTMLDivElement>, id: string) {
    if (event.target instanceof Element && event.target.closest('label, button')) return
    if (listed.includes(id)) focusOn(checkboxOf(panel.current, id))
    else show(id)
  }

  // Only the keys that move between the columns, and Alt with the up or down arrow, which moves a shown column but Title:
  // each tick box keeps its own
  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.altKey && !event.ctrlKey && !event.metaKey && (event.key === 'ArrowUp' || event.key === 'ArrowDown')) {
      if (!(event.target instanceof HTMLInputElement)) return
      event.preventDefault()
      const id = event.target.closest<HTMLElement>('[data-column]')?.dataset.column
      const from = id === undefined ? -1 : listed.indexOf(id)
      const to = event.key === 'ArrowUp' ? from - 1 : from + 1
      if (id !== undefined && from >= 1 && to >= 1 && to < listed.length) move(id, to, 'box')
      return
    }
    const step = STEPS[event.key]
    if (!step || event.altKey || event.ctrlKey || event.metaKey) return
    const boxes = [...event.currentTarget.querySelectorAll<HTMLInputElement>('input[type="checkbox"]')]
    const from = boxes.indexOf(event.target as HTMLInputElement)
    if (from < 0) return
    event.preventDefault()
    boxes[Math.min(Math.max(step(from, boxes.length), 0), boxes.length - 1)]?.focus()
  }

  // The drag: the column being dragged, and the gap the drop line is drawn in (before listed[line], or after the last
  // when it is listed.length). Gap 0, above Title, is never one.
  const dragging = useRef<string>(undefined)
  const [line, setLine] = useState<number>()
  // How many elements of Shown the drag is inside: dragenter and dragleave come in pairs for each element it crosses, and
  // WebKit may name none as dragleave's relatedTarget, which is why they are counted (as the Tree does)
  const inside = useRef(0)
  const ours = (event: DragEvent) => dragging.current !== undefined && Array.from(event.dataTransfer.types).includes(PANEL_COLUMN_TYPE)

  /** The gap between Shown's rows that the pointer is nearest, never above Title */
  function gapAt(event: DragEvent<HTMLElement>): number {
    const rows = [...event.currentTarget.querySelectorAll<HTMLElement>('[data-column]')]
    const below = rows.findIndex((row) => {
      const box = row.getBoundingClientRect()
      return event.clientY < box.top + box.height / 2
    })
    return Math.max(1, below < 0 ? rows.length : below)
  }

  /** Where a drop in `gap` moves the dragged column to, or nothing when it would stay where it is */
  function destination(gap: number): number | undefined {
    const from = dragging.current === undefined ? -1 : listed.indexOf(dragging.current)
    if (from < 1 || gap === from || gap === from + 1) return undefined
    return gap > from ? gap - 1 : gap
  }

  function endDrag() {
    dragging.current = undefined
    inside.current = 0
    setLine(undefined)
  }

  // Every drag that starts in the panel is a shown column's, or is cancelled (a column's name dragged as text), and none
  // reaches the list or the tree the panel is drawn over, whose own drag would take it. Each starts afresh, whatever an
  // earlier one left: a row drawn away mid-drag sends no dragleave or dragend.
  function onDragStart(event: DragEvent<HTMLDivElement>) {
    event.stopPropagation()
    endDrag()
    const id = event.target instanceof Element ? event.target.closest<HTMLElement>('[data-column]')?.dataset.column : undefined
    if (id === undefined || id === title || !listed.includes(id)) return event.preventDefault()
    dragging.current = id
    event.dataTransfer.setData(PANEL_COLUMN_TYPE, id)
    event.dataTransfer.effectAllowed = 'move'
  }

  // Drops are taken only within Shown, and only of the panel's own drag
  const drops = {
    onDragEnter: (event: DragEvent<HTMLDivElement>) => {
      if (ours(event)) inside.current++
    },
    onDragOver: (event: DragEvent<HTMLDivElement>) => {
      if (!ours(event)) return
      // Without a cancelled dragover the browser won't drop here
      event.preventDefault()
      event.stopPropagation()
      event.dataTransfer.dropEffect = 'move'
      const gap = gapAt(event)
      setLine(destination(gap) === undefined ? undefined : gap)
    },
    onDragLeave: () => {
      // Only a drag that entered was counted in, so its leaving is counted out
      if (inside.current === 0) return
      inside.current--
      if (inside.current === 0) setLine(undefined)
    },
    onDrop: (event: DragEvent<HTMLDivElement>) => {
      if (!ours(event)) return
      event.preventDefault()
      event.stopPropagation()
      const id = dragging.current
      const to = destination(gapAt(event))
      endDrag()
      if (id !== undefined && to !== undefined) onMove(id, to)
    },
  }

  const dropOf = (index: number) => (line === index ? 'before' : line === listed.length && index === listed.length - 1 ? 'after' : undefined)

  return (
    <div
      ref={panel}
      className={page ? `${styles.chooser} ${styles.page}` : styles.chooser}
      onFocus={onFocus}
      onBlur={onBlur}
      onClickCapture={onClickCapture}
      onPointerMove={(event) => {
        if (strayed(event)) pressed.current = undefined
      }}
      onDragStart={onDragStart}
      onDragEnd={endDrag}
    >
      {/* The handler only reads the keys that move between the tick boxes inside; the wrapper isn't a control of its own. */}
      <div className={styles.columns} onKeyDown={onKeyDown}>
        <CheckboxGroup
          className={styles.section}
          value={listed}
          onChange={(next) => {
            const gone = listed.find((id) => !next.includes(id))
            if (gone !== undefined) hide(gone)
          }}
        >
          <Label className={styles.legend}>{t(page ? 'columns.shownInOrder' : 'columns.shown')}</Label>
          <div className={styles.rows} {...drops}>
            {listed.map((id, index) => {
              const always = id === title
              const chosen = !always && id === current
              return (
                // The tick box inside is the control: the click only does for the pointer what the focus does for the keys
                <div key={id} className={styles.row} data-column={id} data-chosen={chosen || undefined} data-drop={dropOf(index)} draggable={always ? undefined : true} onClick={(event) => onRowClick(event, id)}>
                  <span className={styles.grip} aria-hidden>
                    {!always && <Icon name="gripVertical" size={14} />}
                  </span>
                  <Checkbox value={id} aria-label={nameOf(id)} aria-describedby={notes.get(id) === undefined ? `${ids}-${id}` : `${noteId(id)} ${ids}-${id}`} isReadOnly={always} excludeFromTabOrder={id !== stop} onFocus={() => setCurrent(id)} className={styles.tick}>
                    <span className={styles.box} title={page && !always ? t('columns.hide', { column: nameOf(id) }) : undefined} aria-hidden>
                      <Icon name={!page ? 'check' : always ? 'lock' : 'close'} size={page ? 14 : 12} />
                    </span>
                  </Checkbox>
                  <ColumnName name={nameOf(id)} note={notes.get(id)} noteId={noteId(id)} />
                  {always ? (
                    <span id={`${ids}-${id}`} className={styles.always}>
                      {t('columns.alwaysShown')}
                    </span>
                  ) : (
                    <span id={`${ids}-${id}`} hidden>
                      {t('columns.position', { n: index + 1, total: listed.length })}
                    </span>
                  )}
                  {chosen && (
                    // What the buttons move, which they are described by: the focus needn't be where a screen reader's
                    // cursor last read
                    <span className={styles.moves}>
                      <span id={`${ids}-moving`} hidden>
                        {place(id, index)}
                      </span>
                      <IconButton ref={up} icon="chevronUp" label={t('columns.moveUp')} size="small" variant="quiet" isDisabled={index < 2} aria-describedby={`${ids}-moving`} onPress={() => move(id, index - 1, 'up')} />
                      <IconButton ref={down} icon="chevronDown" label={t('columns.moveDown')} size="small" variant="quiet" isDisabled={index >= listed.length - 1} aria-describedby={`${ids}-moving`} onPress={() => move(id, index + 1, 'down')} />
                    </span>
                  )}
                </div>
              )
            })}
          </div>
        </CheckboxGroup>
        {more.length > 0 && (
          <CheckboxGroup
            className={styles.section}
            value={[]}
            onChange={(next) => {
              const added = next[0]
              if (added !== undefined) show(added)
            }}
          >
            <Label className={styles.legend}>{t(page ? 'columns.available' : 'columns.more')}</Label>
            {runsOf(more).map(({ group, columns }) => {
              const heading = group === undefined ? undefined : `${ids}-group-${columns[0]!.id}`
              return (
                <div key={group === undefined ? 'none' : `group-${group}`} className={styles.rows} role={heading && 'group'} aria-labelledby={heading}>
                  {heading && (
                    <span id={heading} className={styles.group}>
                      {group}
                    </span>
                  )}
                  {columns.map((column) => (
                    // As for a shown column's row: the tick box inside is the control
                    <div key={column.id} className={styles.row} data-column={column.id} onClick={(event) => onRowClick(event, column.id)}>
                      <span className={styles.grip} aria-hidden />
                      <Checkbox value={column.id} aria-label={column.name} aria-describedby={column.note === undefined ? undefined : noteId(column.id)} excludeFromTabOrder={column.id !== stop} onFocus={() => setCurrent(column.id)} className={styles.tick}>
                        <span className={styles.box} title={page ? t('columns.show', { column: column.name }) : undefined} aria-hidden>
                          <Icon name={page ? 'plus' : 'check'} size={page ? 14 : 12} />
                        </span>
                      </Checkbox>
                      <ColumnName name={column.name} note={column.note} noteId={noteId(column.id)} />
                    </div>
                  ))}
                </div>
              )
            })}
          </CheckboxGroup>
        )}
      </div>
    </div>
  )
}
