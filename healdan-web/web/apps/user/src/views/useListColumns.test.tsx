// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, renderHook } from '@testing-library/react'
import type { ReactElement, ReactNode } from 'react'
import { beforeEach, describe, expect, it } from 'vitest'
import { keepLayout, readLayout } from './columnLayouts'
import { classLayout, useDocumentListColumns } from './useListColumns'

beforeEach(() => window.localStorage.clear())

const ids = (columns: { id: string }[]) => columns.map(({ id }) => id)
/** The Columns panel's line under its title */
const forLabelOf = (panel: ReactNode) => (panel as ReactElement<{ forLabel: string }>).props.forLabel

describe('classLayout', () => {
  it('is none without a Class or its columns', () => {
    expect(classLayout(null)).toBeUndefined()
    expect(classLayout(undefined)).toBeUndefined()
    expect(classLayout({ docClass: null, columns: null })).toBeUndefined()
    expect(classLayout({ docClass: 'Email', columns: null })).toBeUndefined()
    expect(classLayout({ docClass: null, columns: ['title', 'from'] })).toBeUndefined()
  })

  it("is the Class's columns, Title first, under a name for the Class", () => {
    expect(classLayout({ docClass: 'Email', columns: ['from', 'title'] })).toEqual({ name: 'class.Email', defaults: ['title', 'from'] })
    expect(classLayout({ docClass: 'Email', columns: ['title', 'to', 'sent'] })).toEqual({ name: 'class.Email', defaults: ['title', 'to', 'sent'] })
  })

  it('drops ids the app does not know, and is none when no id is left', () => {
    const later = ['prop.matterRef', 'from'] as unknown as NonNullable<Parameters<typeof classLayout>[0]>['columns']
    expect(classLayout({ docClass: 'Email', columns: later })).toEqual({ name: 'class.Email', defaults: ['title', 'from'] })
    expect(classLayout({ docClass: 'Email', columns: ['prop.x'] as unknown as typeof later })).toBeUndefined()
    expect(classLayout({ docClass: 'Email', columns: [] })).toBeUndefined()
  })

  it('an awkward Class name keeps and reads back', () => {
    const names = ['R&D / 50% "x".y', 'R%26D / 50% "x".y', 'Émail 📧', 'Class ' + 'é'.repeat(229), 'a.b', 'a', 'A']
    expect(names[3]).toHaveLength(235)
    const layouts = names.map((docClass) => classLayout({ docClass, columns: ['title', 'from'] })!)
    // Two different names never share a key
    expect(new Set(layouts.map(({ name }) => name)).size).toBe(names.length)
    layouts.forEach((own, at) => keepLayout('folder', { shown: ['title', 'from'], widths: { from: at + 1 } }, own))
    names.forEach((docClass, at) => {
      expect(readLayout('folder', classLayout({ docClass, columns: ['title', 'from'] })!), docClass).toEqual({ shown: ['title', 'from'], widths: { from: at + 1 } })
    })
    // And none of them touched the folder layout
    expect(readLayout('folder')).toEqual({ widths: {} })
  })
})

describe('useDocumentListColumns with a Class layout', () => {
  const D1 = classLayout({ docClass: 'Email', columns: ['title', 'from', 'to', 'sent'] })
  const D2 = classLayout({ docClass: 'Email', columns: ['title', 'docNumber', 'from'] })

  it('shows the layout and names the Class in the panel', () => {
    const { result } = renderHook(() => useDocumentListColumns('folder', { beside: false, serverSorted: true, own: D1 }))
    expect(ids(result.current.columns)).toEqual(['title', 'from', 'to', 'sent'])
    expect(forLabelOf(result.current.choice.panel)).toBe('For Folders of Class Email')
  })

  it('names an awkward Class as it is written', () => {
    const own = classLayout({ docClass: 'R&D / 50% "x".y 📧', columns: ['title'] })
    const { result } = renderHook(() => useDocumentListColumns('folder', { beside: false, serverSorted: true, own }))
    expect(forLabelOf(result.current.choice.panel)).toBe('For Folders of Class R&D / 50% "x".y 📧')
  })

  it("the person's choice outlives the firm's change", () => {
    const { result, rerender } = renderHook(({ own }) => useDocumentListColumns('folder', { beside: false, serverSorted: true, own }), { initialProps: { own: D1 } })
    act(() => result.current.choice.onHide('to'))
    expect(ids(result.current.columns)).toEqual(['title', 'from', 'sent'])
    // The administrator changes the Class's layout: the person's own still shows
    rerender({ own: D2 })
    expect(ids(result.current.columns)).toEqual(['title', 'from', 'sent'])
    // Reset to Default brings the firm's present layout
    act(() => result.current.onResetColumns())
    expect(ids(result.current.columns)).toEqual(['title', 'docNumber', 'from'])
  })

  it("clearing the firm's layout returns to the folder layout", () => {
    keepLayout('folder', { shown: ['title', 'author', 'size'], widths: {} })
    keepLayout('folder', { shown: ['title', 'sent'], widths: {} }, D1)
    const { result, rerender } = renderHook(({ own }) => useDocumentListColumns('folder', { beside: false, serverSorted: true, own }), {
      initialProps: { own: D1 as typeof D1 | undefined },
    })
    expect(ids(result.current.columns)).toEqual(['title', 'sent'])
    rerender({ own: undefined })
    expect(ids(result.current.columns)).toEqual(['title', 'author', 'size'])
    expect(forLabelOf(result.current.choice.panel)).toBe('For Folders')
  })

  it("beside the reading pane the Class's layout isn't used", () => {
    const { result } = renderHook(() => useDocumentListColumns('folder', { beside: true, serverSorted: true, own: D1 }))
    expect(ids(result.current.columns)).toEqual(['title', 'docNumber', 'edited'])
    expect(forLabelOf(result.current.choice.panel)).toBe('For Lists Beside the Reading Pane')
    act(() => result.current.choice.onHide('docNumber'))
    expect(JSON.parse(window.localStorage.getItem('healdan.columns.beside')!).shown).toEqual(['title', 'edited'])
    expect(window.localStorage.getItem('healdan.columns.folder.class.Email')).toBeNull()
  })
})
