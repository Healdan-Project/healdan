// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useRef, useState, type DragEvent } from 'react'
import { IconButton, toast } from '@healdan/ui'
import { t } from '../strings'
import styles from './Properties.module.css'

export type Direction = 'up' | 'down'

/** The ids with `id` moved to where `target` is, the others in their order */
export function movedTo(ids: readonly string[], id: string, target: number): string[] {
  const others = ids.filter((one) => one !== id)
  return [...others.slice(0, target), id, ...others.slice(target)]
}

export interface Ordering {
  /** An order is on its way: the moves are held */
  busy: boolean
  /** The last order's refusal, for the list to say under it */
  failure: unknown
  move: (id: string, direction: Direction) => void
  /** A row's drag and drop: dragged onto another, it goes where that one is */
  rowProps: (id: string, index: number) => {
    draggable: boolean
    'data-drop'?: 'before' | 'after'
    className?: string
    onDragStart: (event: DragEvent) => void
    onDragOver: (event: DragEvent) => void
    onDragLeave: () => void
    onDrop: (event: DragEvent) => void
    onDragEnd: () => void
  }
  /** Where a row's Move Up and Move Down are kept, so the focus can stay on the one pressed */
  buttonRef: (id: string, direction: Direction) => (element: HTMLButtonElement | null) => void
}

/**
 * A list put in a new order by dragging a row onto another, or by each row's Move Up and Move Down, which the keyboard
 * and a single pointer reach (Sign-In's pattern): each move is sent at once (`send`, which answers the ids in the order the
 * server now has), the moves held meanwhile, and said as it's done, the focus kept on the button moved once the rows are
 * drawn in the new order. `scope` names the list the rows are of where one hook serves several (a Class's Subclasses):
 * a refusal, and the focus a move would put back, belong to the list it was of, and go when another is shown.
 */
export function useOrdering(
  ids: readonly string[],
  nameOf: (id: string) => string,
  send: (next: string[]) => Promise<string[]>,
  scope?: string,
): Ordering {
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<{ error: unknown; scope?: string }>()
  const [dragging, setDragging] = useState<string>()
  const [over, setOver] = useState<string>()
  const moved = useRef<{ id: string; direction: Direction; order: string[]; scope?: string }>(undefined)
  const buttons = useRef(new Map<string, HTMLButtonElement>())

  // Another list shown: the last one's refusal goes (set while drawing, as React adjusts state to a changed prop)
  const [shownScope, setShownScope] = useState(scope)
  if (shownScope !== scope) {
    setShownScope(scope)
    setFailure(undefined)
  }

  // After every render, until the rows are in the move's order
  useEffect(() => {
    const move = moved.current
    if (move !== undefined && move.scope !== scope) moved.current = undefined
    if (move === undefined || move.scope !== scope || busy || move.order.join('\u0000') !== ids.join('\u0000')) return
    moved.current = undefined
    const index = ids.indexOf(move.id)
    // At the top or the bottom its button is greyed, so the focus goes to the other
    const stuck = (move.direction === 'up' && index === 0) || (move.direction === 'down' && index === ids.length - 1)
    const direction = stuck ? (move.direction === 'up' ? 'down' : 'up') : move.direction
    buttons.current.get(`${direction}\u0000${move.id}`)?.focus()
  })

  async function order(next: string[], id: string, direction?: Direction) {
    if (busy || next.every((one, index) => one === ids[index])) return
    setBusy(true)
    setFailure(undefined)
    try {
      const saved = await send(next)
      toast(t('admin.settings.properties.moved', { name: nameOf(id), position: saved.indexOf(id) + 1, count: saved.length }))
      if (direction !== undefined) moved.current = { id, direction, order: saved, scope }
    } catch (error) {
      setFailure({ error, scope })
    } finally {
      setBusy(false)
    }
  }

  return {
    busy,
    failure: failure !== undefined && failure.scope === scope ? failure.error : undefined,
    move: (id, direction) => {
      const index = ids.indexOf(id)
      void order(movedTo(ids, id, direction === 'up' ? index - 1 : index + 1), id, direction)
    },
    rowProps: (id, index) => ({
      draggable: !busy,
      // Dragged up, it goes before the row it's over, and dragged down after it, so the line is above or below it
      'data-drop': dragging === undefined || over !== id || dragging === id ? undefined : ids.indexOf(dragging) < index ? 'after' : 'before',
      className: dragging === id ? styles.dragging : undefined,
      onDragStart: (event) => {
        event.dataTransfer?.setData('text/plain', id)
        if (event.dataTransfer) event.dataTransfer.effectAllowed = 'move'
        setDragging(id)
      },
      onDragOver: (event) => {
        if (dragging === undefined) return
        event.preventDefault()
        setOver(id)
      },
      onDragLeave: () => setOver((now) => (now === id ? undefined : now)),
      onDrop: (event) => {
        event.preventDefault()
        if (dragging !== undefined && dragging !== id) void order(movedTo(ids, dragging, ids.indexOf(id)), dragging)
        setDragging(undefined)
        setOver(undefined)
      },
      onDragEnd: () => {
        setDragging(undefined)
        setOver(undefined)
      },
    }),
    buttonRef: (id, direction) => (element) => {
      const key = `${direction}\u0000${id}`
      if (element) buttons.current.set(key, element)
      else buttons.current.delete(key)
    },
  }
}

/** A row's Move Up and Move Down, named by what they move, the first's Up and the last's Down greyed */
export function MoveButtons({ id, name, index, count, ordering }: { id: string; name: string; index: number; count: number; ordering: Ordering }) {
  return (
    <span className={styles.moves}>
      <IconButton
        ref={ordering.buttonRef(id, 'up')}
        icon="arrowUp"
        size="small"
        variant="quiet"
        label={t('admin.settings.properties.moveUp')}
        name={t('admin.settings.properties.moveUpName', { name })}
        isDisabled={index === 0 || ordering.busy}
        onPress={() => ordering.move(id, 'up')}
      />
      <IconButton
        ref={ordering.buttonRef(id, 'down')}
        icon="arrowDown"
        size="small"
        variant="quiet"
        label={t('admin.settings.properties.moveDown')}
        name={t('admin.settings.properties.moveDownName', { name })}
        isDisabled={index === count - 1 || ordering.busy}
        onPress={() => ordering.move(id, 'down')}
      />
    </span>
  )
}
