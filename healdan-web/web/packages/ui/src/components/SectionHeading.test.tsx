// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { render, screen } from '@testing-library/react'
import { createRef } from 'react'
import { describe, expect, it } from 'vitest'
import { Note, Tag } from './Note'
import { SectionHeading } from './SectionHeading'

describe('SectionHeading', () => {
  it('is a second-level heading unless told, in the look asked for', () => {
    render(
      <>
        <SectionHeading>Classes</SectionHeading>
        <SectionHeading level={3} look="group" className="own">
          Preview
        </SectionHeading>
      </>,
    )
    expect(screen.getByRole('heading', { level: 2, name: 'Classes' }).className).toBe('sectionHeading headingSection')
    expect(screen.getByRole('heading', { level: 3, name: 'Preview' }).className).toBe('sectionHeading headingGroup own')
  })

  it('takes the focus only with a ref, or when told, and is never a Tab stop', () => {
    const ref = createRef<HTMLHeadingElement>()
    render(
      <>
        <SectionHeading ref={ref}>Members</SectionHeading>
        <SectionHeading focusable data-name>
          Reindex
        </SectionHeading>
        <SectionHeading>Plain</SectionHeading>
      </>,
    )
    ref.current!.focus()
    expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Members' }))
    const found = document.querySelector<HTMLElement>('[data-name]')!
    expect(found.textContent).toBe('Reindex')
    expect(found.tabIndex).toBe(-1)
    expect(screen.getByRole('heading', { name: 'Plain' }).hasAttribute('tabindex')).toBe(false)
  })
})

describe('Note and Tag', () => {
  it('draw their words in the element asked for, with the place the page gives them', () => {
    render(
      <>
        <Note role="status" className="own">
          Loading…
        </Note>
        <Note as="span" title="Why">
          Not here
        </Note>
        <Tag>Default</Tag>
      </>,
    )
    const status = screen.getByRole('status')
    expect([status.tagName, status.className]).toEqual(['P', 'quietNote own'])
    expect(screen.getByTitle('Why').tagName).toBe('SPAN')
    expect(screen.getByText('Default').className).toBe('wordTag')
  })
})
