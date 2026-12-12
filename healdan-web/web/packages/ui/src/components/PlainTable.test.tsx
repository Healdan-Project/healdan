// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createRef } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import '../tokens.css'
import tableCss from './PlainTable.module.css?raw'
import { PlainTable, TableBox, type PlainTableProps } from './PlainTable'

function Devices(props: Omit<PlainTableProps, 'children'>) {
  return (
    <TableBox>
      <PlainTable aria-label="Devices" {...props}>
        <thead>
          <tr>
            <th scope="col">Device</th>
            <th scope="col">Last Used</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>Office laptop</td>
            <td>Today</td>
          </tr>
        </tbody>
      </PlainTable>
    </TableBox>
  )
}

const cell = (name: string) => screen.getByRole('cell', { name })
const heading = (name: string) => screen.getByRole('columnheader', { name })
const rule = (selector: string) => new RegExp(`${selector.replace(/[.[\]()*+?]/g, '\\$&')}\\s*\\{([^}]*)\\}`).exec(tableCss)?.[1] ?? ''

/**
 * jsdom has no ResizeObserver and lays nothing out: the box is given its widths, and its observers are called back by
 * hand, as a browser calls them when the box or its table changes size
 */
function observedSizes() {
  const observers: (() => void)[] = []
  vi.stubGlobal(
    'ResizeObserver',
    class {
      constructor(callback: () => void) {
        observers.push(callback)
      }
      observe() {}
      disconnect() {}
    },
  )
  return (box: HTMLElement, holds: number) => {
    Object.defineProperty(box, 'clientWidth', { configurable: true, value: 700 })
    Object.defineProperty(box, 'scrollWidth', { configurable: true, value: holds })
    act(() => observers.forEach((observer) => observer()))
  }
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('PlainTable', () => {
  it("is a table named by the place, with its headings and cells, and the place's own class", async () => {
    const { container } = render(<Devices className="devices" />)
    const table = screen.getByRole('table', { name: 'Devices' })
    expect(table.className).toMatch(/\bplainTable\b.*\bdevices\b/)
    expect(heading('Device')).toBeTruthy()
    expect(cell('Office laptop')).toBeTruthy()
    await expectNoAxeViolations(container)
  })

  it('draws compact cells flush at the start, a line under each, and small secondary bold headings', () => {
    render(<Devices />)
    const style = getComputedStyle(cell('Office laptop'))
    expect([style.paddingTop, style.paddingRight, style.paddingBottom, style.paddingLeft]).toEqual(['4px', '12px', '4px', '0px'])
    expect(style.verticalAlign).toBe('middle')
    expect(rule('.plainTable th,\n.plainTable td')).toMatch(/border-bottom:\s*1px solid var\(--hd-line\)/)
    const head = getComputedStyle(heading('Device'))
    expect([head.color, head.fontSize, head.fontWeight]).toEqual(['rgb(110, 110, 115)', '12px', '600'])
  })

  it('takes roomy cells, inset cells, cells at the top and medium headings', () => {
    render(<Devices density="roomy" inset verticalAlign="top" headings="medium" />)
    const style = getComputedStyle(cell('Office laptop'))
    expect([style.paddingTop, style.paddingRight, style.paddingBottom, style.paddingLeft]).toEqual(['8px', '8px', '8px', '8px'])
    expect(style.verticalAlign).toBe('top')
    expect(getComputedStyle(heading('Device')).fontWeight).toBe('500')
  })

  it('keeps the browser wrapping by default, else every cell, only the data cells or a long word as asked', () => {
    const { unmount } = render(<Devices />)
    expect(getComputedStyle(cell('Today')).whiteSpace).not.toBe('nowrap')
    unmount()
    const never = render(<Devices wrap="never" />)
    expect([getComputedStyle(heading('Device')).whiteSpace, getComputedStyle(cell('Today')).whiteSpace]).toEqual(['nowrap', 'nowrap'])
    never.unmount()
    const headings = render(<Devices wrap="headings" />)
    expect(getComputedStyle(heading('Device')).whiteSpace).not.toBe('nowrap')
    expect(getComputedStyle(cell('Today')).whiteSpace).toBe('nowrap')
    headings.unmount()
    render(<Devices wrap="anywhere" />)
    expect(rule('.plainTableAnywhere td')).toMatch(/overflow-wrap:\s*anywhere/)
    expect(screen.getByRole('table').className).toMatch(/\bplainTableAnywhere\b/)
  })

  // A place's `.table th`, `.table .name` or `.table tbody td` must win wherever its stylesheet comes, so no shared rule for
  // the cells weighs more than one class and one element (what's inside `:where()` weighs nothing)
  it("lets a place's own rules for its cells outweigh the shared ones", () => {
    for (const [, selector] of tableCss.replace(/\/\*[\s\S]*?\*\//g, '').matchAll(/([^{}]+)\{[^}]*\}/g)) {
      for (const one of selector!.split(',')) {
        if (!/\b(th|td)\b/.test(one) || /^\s*\.plainTableBoxFramed/.test(one)) continue
        const weighed = one.replace(/:where\([^)]*\)/g, ' ')
        const classes = (weighed.match(/\.[\w-]+|:[\w-]+/g) ?? []).length
        const elements = (weighed.match(/(?:^|[\s>+~])[a-z][\w-]*/g) ?? []).length
        expect([one.trim(), classes, elements]).toEqual([one.trim(), 1, 1])
      }
    }
  })
})

describe('TableBox', () => {
  it('scrolls a table sideways, never the page, and is no region or Tab stop without a name', () => {
    const resize = observedSizes()
    const { container } = render(<Devices />)
    const box = container.firstElementChild as HTMLElement
    expect(box.className).toMatch(/\bplainTableBox\b/)
    expect(rule('.plainTableBox')).toMatch(/max-width:\s*100%/)
    expect(rule('.plainTableBox')).toMatch(/overflow-x:\s*auto/)
    resize(box, 1100)
    expect(screen.queryByRole('region')).toBeNull()
    expect(box.hasAttribute('tabindex')).toBe(false)
  })

  it('is a named region and a Tab stop while what it holds is wider than it, and neither once it fits', async () => {
    const resize = observedSizes()
    const { container } = render(
      <>
        <button type="button">Before</button>
        <TableBox name="Index Events (Scrolls Sideways)">
          <table aria-label="Index Events">
            <tbody>
              <tr>
                <td>A wide row</td>
              </tr>
            </tbody>
          </table>
        </TableBox>
      </>,
    )
    const box = container.querySelector('table')!.parentElement!
    expect(screen.queryByRole('region')).toBeNull()
    resize(box, 1100)
    const region = screen.getByRole('region', { name: 'Index Events (Scrolls Sideways)' })
    expect(region).toBe(box)
    await userEvent.click(screen.getByRole('button', { name: 'Before' }))
    await userEvent.tab()
    expect(document.activeElement).toBe(box)
    await expectNoAxeViolations(container)
    resize(box, 700)
    expect(screen.queryByRole('region')).toBeNull()
    expect(box.hasAttribute('tabindex')).toBe(false)
  })

  it("hands its element to the place's ref, with a class of the place's", () => {
    const ref = createRef<HTMLDivElement>()
    render(
      <TableBox ref={ref} className="spaced">
        <table />
      </TableBox>,
    )
    expect(ref.current?.className).toMatch(/\bplainTableBox\b.*\bspaced\b/)
  })

  // As in a dialog: an edge round it, at most half the window high, its headings in view at its top, no line under its last
  it('frames a table, keeping its headings in view and leaving the edge under its last row', () => {
    const { container } = render(
      <TableBox framed>
        <PlainTable inset>
          <thead>
            <tr>
              <th scope="col">When</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <td>Today</td>
            </tr>
          </tbody>
        </PlainTable>
      </TableBox>,
    )
    expect((container.firstElementChild as HTMLElement).className).toMatch(/\bplainTableBoxFramed\b/)
    expect(rule('.plainTableBoxFramed')).toMatch(/max-height:\s*50vh/)
    expect(rule('.plainTableBoxFramed')).toMatch(/border:\s*1px solid var\(--hd-line\)/)
    const head = getComputedStyle(heading('When'))
    expect([head.position, head.top]).toEqual(['sticky', '0px'])
    expect(rule('.plainTableBoxFramed th')).toMatch(/background:\s*var\(--hd-window\)/)
    expect(getComputedStyle(cell('Today')).borderBottomWidth).toMatch(/^0(px)?$/)
  })
})
