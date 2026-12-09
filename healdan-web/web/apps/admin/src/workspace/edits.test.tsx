// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, render, renderHook } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { EditsContext, useEditParts, useEditState, type EditState } from './edits'

describe('useEditParts', () => {
  it('stands as its parts do together: saving over dirty over clean', () => {
    const { result } = renderHook(() => useEditParts())
    expect(result.current.standing).toBe('clean')
    expect(result.current.changing()).toBe(false)
    act(() => result.current.report('values', 'dirty'))
    expect(result.current.standing).toBe('dirty')
    act(() => result.current.report('access', 'saving'))
    expect(result.current.standing).toBe('saving')
    expect(result.current.states().sort()).toEqual(['dirty', 'saving'])
    act(() => result.current.report('access', 'clean'))
    expect(result.current.standing).toBe('dirty')
    expect(result.current.changing()).toBe(true)
    act(() => result.current.report('values', 'clean'))
    expect(result.current.standing).toBe('clean')
    expect(result.current.changing()).toBe(false)
  })

  it('keeps one report for the life of the page, and tells the page each change with what the part was before', () => {
    const heard: [string, EditState | undefined, EditState, EditState[]][] = []
    const { result, rerender } = renderHook(({ after }) => useEditParts(after), {
      initialProps: { after: (part: string, was: EditState | undefined, state: EditState, all: EditState[]) => void heard.push([part, was, state, all]) },
    })
    const first = result.current.report
    rerender({ after: (part, was, state, all) => void heard.push([part, was, state, all]) })
    expect(result.current.report).toBe(first)
    act(() => result.current.report('values', 'dirty'))
    act(() => result.current.report('rule', 'saving'))
    act(() => result.current.report('rule', 'clean'))
    expect(heard).toEqual([
      ['values', undefined, 'dirty', ['dirty']],
      ['rule', undefined, 'saving', ['dirty', 'saving']],
      ['rule', 'saving', 'clean', ['dirty']],
    ])
  })

  it('hears its parts through EditsContext, and a part that goes is clean', () => {
    const after = vi.fn()
    function Part({ dirty }: { dirty: boolean }) {
      useEditState('groups', dirty, false)
      return null
    }
    let parts: ReturnType<typeof useEditParts> | undefined
    function Page({ shown, dirty }: { shown: boolean; dirty: boolean }) {
      parts = useEditParts(after)
      return <EditsContext.Provider value={parts.report}>{shown && <Part dirty={dirty} />}</EditsContext.Provider>
    }
    const { rerender } = render(<Page shown dirty={false} />)
    expect(parts!.standing).toBe('clean')
    rerender(<Page shown dirty />)
    expect(parts!.standing).toBe('dirty')
    rerender(<Page shown={false} dirty />)
    expect(parts!.standing).toBe('clean')
    expect(parts!.changing()).toBe(false)
    expect(after).toHaveBeenCalledWith('groups', 'dirty', 'clean', [])
  })

  it('forgets every change at once with clear', () => {
    const { result } = renderHook(() => useEditParts())
    act(() => result.current.report('values', 'dirty'))
    act(() => result.current.clear())
    expect(result.current.standing).toBe('clean')
    expect(result.current.changing()).toBe(false)
  })
})
