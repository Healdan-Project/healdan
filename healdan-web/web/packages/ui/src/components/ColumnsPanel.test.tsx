// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, createEvent, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { Dialog } from 'react-aria-components'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import '../tokens.css'
import tokensCss from '../tokens.css?raw'
import { ColumnsPanel } from './ColumnsPanel'
import panelCss from './ColumnsPanel.module.css?raw'

const offered = [
  { id: 'title', name: 'Title' },
  { id: 'docNumber', name: 'Doc #' },
  { id: 'version', name: 'Version' },
  { id: 'author', name: 'Author' },
  { id: 'edited', name: 'Edit Date' },
  { id: 'matter', name: 'Matter' },
  { id: 'client', name: 'Client' },
  { id: 'size', name: 'Size' },
]
const DEFAULT = ['title', 'docNumber', 'version', 'matter']

interface Calls {
  onShow?: (id: string) => void
  onHide?: (id: string) => void
  onMove?: (id: string, to: number) => void
  onReset?: () => void
}

// The panel is the caller's to keep, as a view keeps its layout: each change comes back as new props. It sits in a
// dialog, as the popover that holds it is one.
function Harness({ initial = DEFAULT, onShow, onHide, onMove, onReset }: Calls & { initial?: string[] }) {
  const [shown, setShown] = useState(initial)
  return (
    <Dialog>
      <ColumnsPanel
        forLabel="For Recent Documents"
        offered={offered}
        shown={shown}
        onShow={(id) => {
          onShow?.(id)
          setShown((before) => [...before, id])
        }}
        onHide={(id) => {
          onHide?.(id)
          setShown((before) => before.filter((other) => other !== id))
        }}
        onMove={(id, to) => {
          onMove?.(id, to)
          setShown((before) => {
            const rest = before.filter((other) => other !== id)
            rest.splice(to, 0, id)
            return rest
          })
        }}
        onReset={() => {
          onReset?.()
          setShown(DEFAULT)
        }}
      />
    </Dialog>
  )
}

const section = (name: string) => screen.getByRole('group', { name })
const box = (name: string) => screen.getByRole('checkbox', { name }) as HTMLInputElement
const names = (name: string) => within(section(name)).getAllByRole('checkbox').map((input) => input.getAttribute('aria-label'))
const button = (name: string) => screen.getByRole('button', { name }) as HTMLButtonElement
const row = (name: string) => box(name).closest('[data-column]') as HTMLElement

/** The declarations of the panel's rule for exactly this selector */
function rule(selector: string): string {
  const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  return new RegExp(`(?:^|\\})\\s*${escaped}\\s*\\{([^}]*)\\}`).exec(panelCss.replace(/\/\*[\s\S]*?\*\//g, ''))?.[1] ?? ''
}

describe('ColumnsPanel', () => {
  it('titles itself Columns, with its list under it', () => {
    render(<Harness />)
    const heading = screen.getByRole('heading', { name: 'Columns' })
    expect(screen.getByRole('dialog', { name: 'Columns' })).toBeTruthy()
    expect(heading.nextElementSibling?.textContent).toBe('For Recent Documents')
  })

  it('lists the shown columns in order, Title first with Always Shown and no tick to change, then More Columns', async () => {
    const onHide = vi.fn()
    render(<Harness onHide={onHide} />)
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Version', 'Matter'])
    expect(within(section('Shown')).getAllByRole('checkbox').every((input) => (input as HTMLInputElement).checked)).toBe(true)
    // Each shown column says where it is, Title that it stays
    expect(screen.getByRole('checkbox', { name: 'Title', description: 'Always Shown' }).getAttribute('aria-readonly')).toBe('true')
    expect(screen.getByRole('checkbox', { name: 'Doc #', description: '2 of 4' })).toBeTruthy()
    expect(screen.getByRole('checkbox', { name: 'Matter', description: '4 of 4' })).toBeTruthy()
    await userEvent.click(box('Title'))
    expect(onHide).not.toHaveBeenCalled()
    expect(box('Title').checked).toBe(true)
    // The rest the list offers, in its order, after Shown
    expect(names('More Columns')).toEqual(['Author', 'Edit Date', 'Client', 'Size'])
    expect(within(section('More Columns')).getAllByRole('checkbox').some((input) => (input as HTMLInputElement).checked)).toBe(false)
    expect(section('Shown').compareDocumentPosition(section('More Columns')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('ticking shows a column at the end of Shown, and unticking hides it', async () => {
    const onShow = vi.fn()
    const onHide = vi.fn()
    render(<Harness onShow={onShow} onHide={onHide} />)
    await userEvent.click(box('Client'))
    expect(onShow).toHaveBeenCalledWith('client')
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Version', 'Matter', 'Client'])
    expect(box('Client').checked).toBe(true)
    await userEvent.click(box('Doc #'))
    expect(onHide).toHaveBeenCalledWith('docNumber')
    expect(names('Shown')).toEqual(['Title', 'Version', 'Matter', 'Client'])
    expect(names('More Columns')).toEqual(['Doc #', 'Author', 'Edit Date', 'Size'])
    expect(box('Doc #').checked).toBe(false)
    expect(onShow).toHaveBeenCalledTimes(1)
    expect(onHide).toHaveBeenCalledTimes(1)
  })

  it('keeps the focus on a column Space ticks or unticks, as it moves to the other section', async () => {
    const user = userEvent.setup()
    render(<Harness />)
    act(() => box('Client').focus())
    await user.keyboard(' ')
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Version', 'Matter', 'Client'])
    expect(document.activeElement).toBe(within(section('Shown')).getByRole('checkbox', { name: 'Client' }))
    await user.keyboard(' ')
    expect(document.activeElement).toBe(within(section('More Columns')).getByRole('checkbox', { name: 'Client' }))
  })

  it('moves through both sections by the arrow keys, and Tab reaches the list, its chosen column\'s Move Up and Move Down, and Reset to Default', async () => {
    const user = userEvent.setup()
    render(<Harness />)
    await user.tab()
    expect(document.activeElement).toBe(box('Title'))
    await user.keyboard('{ArrowDown}')
    expect(document.activeElement).toBe(box('Doc #'))
    await user.keyboard('{ArrowDown}{ArrowDown}{ArrowDown}')
    expect(document.activeElement).toBe(box('Author'))
    await user.keyboard('{End}')
    expect(document.activeElement).toBe(box('Size'))
    await user.keyboard('{ArrowDown}')
    expect(document.activeElement).toBe(box('Size'))
    await user.keyboard('{Home}{ArrowUp}')
    expect(document.activeElement).toBe(box('Title'))
    await user.keyboard('{ArrowDown}{ArrowDown}')
    expect(document.activeElement).toBe(box('Version'))
    // The list is one stop, the column last focused
    await user.tab()
    expect(document.activeElement).toBe(button('Move Up'))
    await user.tab()
    expect(document.activeElement).toBe(button('Move Down'))
    await user.tab()
    expect(document.activeElement).toBe(button('Reset to Default'))
    await user.tab({ shift: true })
    await user.tab({ shift: true })
    await user.tab({ shift: true })
    expect(document.activeElement).toBe(box('Version'))
  })

  it('a click on a shown column but on its tick box chooses it, and hides nothing (#434)', async () => {
    const onHide = vi.fn()
    const onMove = vi.fn()
    render(<Harness onHide={onHide} onMove={onMove} />)
    expect(document.querySelector('[data-chosen]')).toBeNull()
    await userEvent.click(within(row('Version')).getByText('Version'))
    expect(onHide).not.toHaveBeenCalled()
    expect(box('Version').checked).toBe(true)
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Version', 'Matter'])
    // The chosen column has the focus and holds the Move buttons, which move it with no tick or untick first
    expect(document.activeElement).toBe(box('Version'))
    expect(row('Version').hasAttribute('data-chosen')).toBe(true)
    await userEvent.click(within(row('Version')).getByRole('button', { name: 'Move Up' }))
    expect(onMove).toHaveBeenCalledWith('version', 1)
    expect(names('Shown')).toEqual(['Title', 'Version', 'Doc #', 'Matter'])
    // Another click, elsewhere, chooses another, and only one is chosen
    await userEvent.pointer({ target: within(row('Matter')).getByText('Matter'), coords: { clientX: 60, clientY: 80 }, keys: '[MouseLeft]' })
    expect([...document.querySelectorAll('[data-chosen]')]).toEqual([row('Matter')])
    expect(within(row('Matter')).getByRole('button', { name: 'Move Up' })).toBeTruthy()
    expect(within(row('Version')).queryByRole('button')).toBeNull()
    // Title is never chosen, and its row's click hides nothing
    await userEvent.click(within(row('Title')).getByText('Title'))
    expect(document.activeElement).toBe(box('Title'))
    expect(document.querySelector('[data-chosen]')).toBeNull()
    expect(onHide).not.toHaveBeenCalled()
  })

  it('a click anywhere on a row under More Columns shows its column', async () => {
    const onShow = vi.fn()
    render(<Harness onShow={onShow} />)
    await userEvent.click(within(row('Client')).getByText('Client'))
    expect(onShow).toHaveBeenCalledTimes(1)
    expect(onShow).toHaveBeenCalledWith('client')
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Version', 'Matter', 'Client'])
    // Shown, it is the chosen one, ready to move
    expect(document.activeElement).toBe(box('Client'))
    expect(row('Client').hasAttribute('data-chosen')).toBe(true)
  })

  it('Move Up and Move Down are on the chosen column, and move it, never above Title', async () => {
    const user = userEvent.setup()
    const onMove = vi.fn()
    render(<Harness onMove={onMove} />)
    // Nothing chosen yet, and Title, have no Move buttons
    expect(screen.queryByRole('button', { name: 'Move Up' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Move Down' })).toBeNull()
    await user.tab()
    expect(screen.queryByRole('button', { name: 'Move Up' })).toBeNull()
    await user.keyboard('{ArrowDown}{ArrowDown}')
    expect(document.activeElement).toBe(box('Version'))
    expect(row('Version').contains(button('Move Up'))).toBe(true)
    await user.tab()
    await user.keyboard('{Enter}')
    expect(onMove).toHaveBeenLastCalledWith('version', 1)
    expect(names('Shown')).toEqual(['Title', 'Version', 'Doc #', 'Matter'])
    // It can go no higher: Move Up can't be pressed, and the focus goes back to the column, which says its new place
    expect(button('Move Up').disabled).toBe(true)
    expect(document.activeElement).toBe(screen.getByRole('checkbox', { name: 'Version', description: '2 of 4' }))
    // From the list, Tab passes Move Up, which can't be pressed
    await user.tab()
    expect(document.activeElement).toBe(button('Move Down'))
    await user.keyboard('{Enter}')
    expect(onMove).toHaveBeenLastCalledWith('version', 2)
    // The row is drawn in its new place with the focus still on its button
    expect(document.activeElement).toBe(button('Move Down'))
    await user.keyboard('{Enter}')
    expect(onMove).toHaveBeenLastCalledWith('version', 3)
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Matter', 'Version'])
    expect(button('Move Down').disabled).toBe(true)
    expect(document.activeElement).toBe(screen.getByRole('checkbox', { name: 'Version', description: '4 of 4' }))
    // A column that isn't shown has nowhere to move
    act(() => box('Author').focus())
    expect(screen.queryByRole('button', { name: 'Move Up' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Move Down' })).toBeNull()
    expect(onMove).toHaveBeenCalledTimes(3)
  })

  it('Alt with the up or down arrow moves the focused column, which keeps the focus, never above Title or past the end', async () => {
    const user = userEvent.setup()
    const onMove = vi.fn()
    render(<Harness onMove={onMove} />)
    await user.tab()
    // Title stays
    await user.keyboard('{Alt>}{ArrowDown}{/Alt}')
    expect(onMove).not.toHaveBeenCalled()
    expect(document.activeElement).toBe(box('Title'))
    await user.keyboard('{ArrowDown}{ArrowDown}')
    await user.keyboard('{Alt>}{ArrowDown}{/Alt}')
    expect(onMove).toHaveBeenLastCalledWith('version', 3)
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Matter', 'Version'])
    expect(document.activeElement).toBe(screen.getByRole('checkbox', { name: 'Version', description: '4 of 4' }))
    await waitFor(() => expect(document.querySelector('[data-live-announcer] [aria-live="polite"]')?.textContent).toBe('Version, 4 of 4'))
    // The last goes no lower
    await user.keyboard('{Alt>}{ArrowDown}{/Alt}')
    expect(onMove).toHaveBeenCalledTimes(1)
    await user.keyboard('{Alt>}{ArrowUp}{ArrowUp}{/Alt}')
    expect(names('Shown')).toEqual(['Title', 'Version', 'Doc #', 'Matter'])
    expect(document.activeElement).toBe(box('Version'))
    // Nor above Title
    await user.keyboard('{Alt>}{ArrowUp}{/Alt}')
    expect(onMove).toHaveBeenCalledTimes(3)
    expect(names('Shown')).toEqual(['Title', 'Version', 'Doc #', 'Matter'])
    // A column that isn't shown has no place to change, and the keys don't walk the list either
    act(() => box('Author').focus())
    await user.keyboard('{Alt>}{ArrowUp}{/Alt}')
    expect(onMove).toHaveBeenCalledTimes(3)
    expect(document.activeElement).toBe(box('Author'))
  })

  it('clicks that stay on one spot go on moving the same column, though its button has gone with its row', async () => {
    const onMove = vi.fn()
    render(<Harness onMove={onMove} />)
    const user = userEvent.setup()
    const click = (target: Element, clientX: number, clientY: number) => user.pointer({ target, coords: { clientX, clientY }, keys: '[MouseLeft]' })
    await click(within(row('Matter')).getByText('Matter'), 60, 80)
    await click(button('Move Up'), 200, 80)
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Matter', 'Version'])
    // Version's row is under the pointer now, a pixel of a hand's drift aside
    await click(within(row('Version')).getByText('Version'), 201, 80)
    expect(names('Shown')).toEqual(['Title', 'Matter', 'Doc #', 'Version'])
    expect(row('Matter').hasAttribute('data-chosen')).toBe(true)
    // At the top it goes no further, and it is still the one chosen
    await click(within(row('Version')).getByText('Version'), 200, 80)
    expect(onMove.mock.calls).toEqual([['matter', 2], ['matter', 1]])
    expect(document.activeElement).toBe(box('Matter'))
    // Once the pointer has gone elsewhere, a click on a row chooses its column again, on that spot too
    await user.pointer({ target: row('Title'), coords: { clientX: 100, clientY: 10 } })
    await click(within(row('Version')).getByText('Version'), 200, 80)
    expect(onMove).toHaveBeenCalledTimes(2)
    expect(row('Version').hasAttribute('data-chosen')).toBe(true)
  })

  it('scrolls the list with a column the keys move', async () => {
    // jsdom has no scrollIntoView
    const scrolled: [string | undefined, unknown][] = []
    HTMLElement.prototype.scrollIntoView = function (this: HTMLElement, options) {
      scrolled.push([this.dataset.column, options])
    }
    try {
      const user = userEvent.setup()
      render(<Harness />)
      act(() => box('Matter').focus())
      await user.keyboard('{Alt>}{ArrowUp}{/Alt}')
      await user.tab()
      await user.keyboard('{Enter}')
      expect(names('Shown')).toEqual(['Title', 'Matter', 'Doc #', 'Version'])
      expect(scrolled).toEqual([['matter', { block: 'nearest' }], ['matter', { block: 'nearest' }]])
    } finally {
      delete (HTMLElement.prototype as Partial<HTMLElement>).scrollIntoView
    }
  })

  it('Move Up and Move Down say which column they move, and a move says where it went', async () => {
    const user = userEvent.setup()
    render(<Harness />)
    await user.tab()
    await user.keyboard('{ArrowDown}{ArrowDown}')
    expect(screen.getByRole('button', { name: 'Move Up', description: 'Version, 3 of 4' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Move Down', description: 'Version, 3 of 4' })).toBeTruthy()
    await user.tab()
    await user.keyboard('{Enter}')
    // Said politely, as the focus may stay on the button, whose name hasn't changed
    await waitFor(() => expect(document.querySelector('[data-live-announcer] [aria-live="polite"]')?.textContent).toBe('Version, 2 of 4'))
    expect(screen.getByRole('button', { name: 'Move Down', description: 'Version, 2 of 4' })).toBeTruthy()
  })

  it('draws only the shown columns the list offers, and counts only them', async () => {
    const user = userEvent.setup()
    const onMove = vi.fn()
    render(<Harness initial={['title', 'docNumber', 'retired', 'version']} onMove={onMove} />)
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Version'])
    expect(screen.getByRole('checkbox', { name: 'Version', description: '3 of 3' })).toBeTruthy()
    await user.tab()
    await user.keyboard('{ArrowDown}{ArrowDown}')
    expect(button('Move Down').disabled).toBe(true)
    await user.tab()
    await user.keyboard('{Enter}')
    expect(onMove).toHaveBeenCalledWith('version', 1)
  })

  it('Reset to Default calls onReset', async () => {
    const onReset = vi.fn()
    render(<Harness initial={['title', 'client']} onReset={onReset} />)
    await userEvent.click(button('Reset to Default'))
    expect(onReset).toHaveBeenCalledTimes(1)
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Version', 'Matter'])
  })

  it('passes axe on its markup', async () => {
    const { container } = render(<Harness />)
    await expectNoAxeViolations(container)
  })

  // jsdom draws no style, so axe can't weigh colours: the stylesheet is read instead. It draws only in tokens.css's
  // colours, which it defines again for dark, each text in a pair tokens.test.ts checks at AA in both themes: on the
  // popover's surface (--hd-window), a hovered row's (--hd-row-alt), the chosen row's (--hd-selection-inactive), the
  // accent fill and a read-only field's face.
  it('draws in tokens whose pairs pass in both themes', () => {
    expect(rule('.row')).toMatch(/(?:^|;)\s*color:\s*var\(--hd-text\)/)
    expect(rule('.row:hover')).toMatch(/background:\s*var\(--hd-row-alt\)/)
    expect(rule('.row[data-chosen]')).toMatch(/background:\s*var\(--hd-selection-inactive\)/)
    for (const quiet of ['.for', '.legend', '.always', '.note', '.grip']) expect(rule(quiet)).toMatch(/color:\s*var\(--hd-text-secondary\)/)
    expect(rule('.tick[data-selected] .box')).toMatch(/(?=[\s\S]*background:\s*var\(--hd-accent-fill\))(?=[\s\S]*color:\s*var\(--hd-accent-on-fill\))/)
    expect(rule('.tick[data-readonly] .box')).toMatch(/(?=[\s\S]*background:\s*var\(--hd-field-readonly\))(?=[\s\S]*color:\s*var\(--hd-text-secondary\))/)
    const colours = [...panelCss.replace(/\/\*[\s\S]*?\*\//g, '').matchAll(/(?:^|[\s;{])(color|background|border(?:-[\w-]+)?):\s*([^;]+);/g)]
    expect(colours.length).toBeGreaterThan(0)
    for (const [, , value] of colours) {
      for (const token of value!.match(/--hd-[\w-]+/g) ?? []) expect(tokensCss).toContain(`${token}:`)
      expect(value!.replace(/var\(--hd-[\w-]+\)/g, '')).not.toMatch(/#|rgb|hsl/)
    }
    // The drop line is the accent, 2 pixels, and a row that drags says so under the pointer
    expect(rule('.row[data-drop]::before')).toMatch(/(?=[\s\S]*height:\s*2px)(?=[\s\S]*background:\s*var\(--hd-accent-fill\))/)
    expect(rule(".row[draggable='true']")).toMatch(/cursor:\s*grab/)
    // The grip shows only where a row drags: under the pointer, and on the chosen one
    expect(rule('.grip')).toMatch(/visibility:\s*hidden/)
    expect(panelCss).toMatch(/\.row\[draggable='true'\]:hover \.grip,\s*\.row\[data-chosen\] \.grip \{\s*visibility:\s*visible/)
  })
})

describe('ColumnsPanel drags', () => {
  const PANEL_TYPE = 'application/x-healdan-panel-column'

  /** A DataTransfer whose data is kept, as a drag's source writes it and a drop reads it */
  function transfer() {
    const stored = new Map<string, string>()
    return {
      get types() {
        return [...stored.keys()]
      },
      setData: (kind: string, data: string) => void stored.set(kind, data),
      getData: (kind: string) => stored.get(kind) ?? '',
      effectAllowed: 'uninitialized',
      dropEffect: 'none',
    }
  }

  // jsdom has no DragEvent, so the pointer's place is put on the event; and no layout, so each row is 20 pixels tall, one
  // under another, in the order they are drawn
  function fire(kind: 'dragStart' | 'dragEnter' | 'dragOver' | 'dragLeave' | 'drop' | 'dragEnd', element: Element, dataTransfer: object, clientY = 0) {
    const event = createEvent[kind](element, { dataTransfer })
    Object.defineProperty(event, 'clientY', { value: clientY })
    return fireEvent(element, event)
  }
  beforeEach(() => {
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
      const top = [...document.querySelectorAll('[data-column]')].indexOf(this) * 20
      return { top, bottom: top + 20, height: 20, left: 0, right: 200, width: 200, x: 0, y: top, toJSON: () => ({}) } as DOMRect
    })
  })
  afterEach(() => vi.restoreAllMocks())

  it('drops a shown column between two others, with a line where it will go, and reports the move', () => {
    const onMove = vi.fn()
    render(<Harness onMove={onMove} />)
    const data = transfer()
    expect(fire('dragStart', row('Matter'), data)).toBe(true)
    expect(data.types).toEqual([PANEL_TYPE])
    fire('dragEnter', row('Doc #'), data, 25)
    // Above Doc #'s middle (rows at 0, 20, 40 and 60): between Title and Doc #
    expect(fire('dragOver', row('Doc #'), data, 25)).toBe(false)
    expect(row('Doc #').getAttribute('data-drop')).toBe('before')
    fire('drop', row('Doc #'), data, 25)
    fire('dragEnd', row('Matter'), data)
    expect(onMove).toHaveBeenCalledWith('matter', 1)
    expect(names('Shown')).toEqual(['Title', 'Matter', 'Doc #', 'Version'])
    expect(document.querySelector('[data-drop]')).toBeNull()
    // Below the last's middle: after it
    fire('dragStart', row('Matter'), data)
    fire('dragOver', row('Version'), data, 75)
    expect(row('Version').getAttribute('data-drop')).toBe('after')
    fire('drop', row('Version'), data, 75)
    expect(onMove).toHaveBeenLastCalledWith('matter', 3)
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Version', 'Matter'])
  })

  it('never drags Title nor a column that is not shown, and never drops above Title', () => {
    const onMove = vi.fn()
    render(<Harness onMove={onMove} />)
    expect(row('Title').getAttribute('draggable')).toBeNull()
    expect(row('Client').getAttribute('draggable')).toBeNull()
    expect(row('Doc #').getAttribute('draggable')).toBe('true')
    const data = transfer()
    expect(fire('dragStart', row('Title'), data)).toBe(false)
    const more = transfer()
    expect(fire('dragStart', row('Client'), more)).toBe(false)
    expect(more.types).toEqual([])
    fire('dragStart', row('Version'), data)
    // Above Title's middle is still below Title
    fire('dragOver', row('Title'), data, 2)
    expect(row('Doc #').getAttribute('data-drop')).toBe('before')
    expect(row('Title').getAttribute('data-drop')).toBeNull()
    fire('drop', row('Title'), data, 2)
    expect(onMove).toHaveBeenCalledWith('version', 1)
  })

  it('cancels a drag begun on its title, its "For" line or Reset, and the list behind it never hears of one', () => {
    const behind = vi.fn()
    // What the panel is drawn over, as a list or a tree whose own drag would take one
    render(
      <div onDragStart={behind}>
        <Harness />
      </div>,
    )
    for (const element of [screen.getByRole('heading', { name: 'Columns' }), screen.getByText('For Recent Documents'), screen.getByRole('button', { name: 'Reset to Default' })]) {
      const data = transfer()
      expect(fire('dragStart', element, data)).toBe(false)
      expect(data.types).toEqual([])
    }
    expect(behind).not.toHaveBeenCalled()
  })

  it('reports nothing for a drag that ends where it began', () => {
    const onMove = vi.fn()
    render(<Harness onMove={onMove} />)
    const data = transfer()
    fire('dragStart', row('Version'), data)
    // Just above Version, and just below it: it would stay where it is, so no line is drawn
    for (const y of [35, 45, 55, 65]) {
      fire('dragOver', row('Version'), data, y)
      expect(document.querySelector('[data-drop]')).toBeNull()
    }
    fire('drop', row('Version'), data, 45)
    fire('dragEnd', row('Version'), data)
    expect(onMove).not.toHaveBeenCalled()
    expect(names('Shown')).toEqual(['Title', 'Doc #', 'Version', 'Matter'])
  })

  it('takes only its own drags, and keeps them from the list it is drawn over', () => {
    const outside = { onDragStart: vi.fn(), onDragOver: vi.fn(), onDrop: vi.fn() }
    render(
      <div {...outside}>
        <Harness />
      </div>,
    )
    const data = transfer()
    fire('dragStart', row('Doc #'), data)
    fire('dragOver', row('Version'), data, 55)
    fire('drop', row('Version'), data, 55)
    expect(outside.onDragStart).not.toHaveBeenCalled()
    expect(outside.onDragOver).not.toHaveBeenCalled()
    expect(outside.onDrop).not.toHaveBeenCalled()
    // Rows dragged from a list, or files, aren't the panel's to take, before its own drag, during it and after
    const foreign = [['application/x-healdan-documents'], ['Files']]
    const refused = () => {
      for (const types of foreign) {
        expect(fire('dragOver', row('Doc #'), { types }, 25)).toBe(true)
        expect(document.querySelector('[data-drop]')).toBeNull()
      }
    }
    refused()
    fire('dragStart', row('Matter'), transfer())
    refused()
    fire('dragEnd', row('Matter'), data)
    refused()
  })

  it('starts each drag afresh, whatever an earlier one left', () => {
    render(<Harness />)
    const first = transfer()
    fire('dragStart', row('Matter'), first)
    // Two elements entered, and the drag then ended with no dragleave or dragend, as when its row is drawn away
    fire('dragEnter', row('Doc #'), first, 25)
    fire('dragEnter', row('Doc #'), first, 25)
    fire('dragOver', row('Doc #'), first, 25)
    expect(row('Doc #').getAttribute('data-drop')).toBe('before')
    const second = transfer()
    fire('dragStart', row('Version'), second)
    expect(document.querySelector('[data-drop]')).toBeNull()
    fire('dragEnter', row('Doc #'), second, 25)
    fire('dragOver', row('Doc #'), second, 25)
    expect(row('Doc #').getAttribute('data-drop')).toBe('before')
    // Leaving the one element it entered leaves Shown
    fire('dragLeave', row('Doc #'), second, 25)
    expect(document.querySelector('[data-drop]')).toBeNull()
  })
})
