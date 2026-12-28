// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { QueryClientProvider } from '@tanstack/react-query'
import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it } from 'vitest'
import { createQueryClient, createSignedOut, ServicesProvider } from '@healdan/shell'
import { TYPING_DELAY_MS } from '../pickers/typing'
import { expectNoAxeViolations } from '../test/axe'
import { fakeApi, ruleBuiltIn, ruleColumns, userList, type Routes } from '../test/fakeApi'
import { conditionOf, newCondition, type ConditionDraft, type RuleProperty } from './conditions'
import { RuleConditions } from './RuleConditions'

const offered: RuleProperty[] = ruleColumns.map((column) => (column.id === 'p.status' ? { ...column, options: ['Late', 'Open', 'Paid'] } : column))
const everything: RuleProperty[] = [...ruleBuiltIn, ...offered]
const users: Routes = { 'GET /v1/admin/users': ({ query }: { query?: Record<string, unknown> }) => userList(query) }

/** The conditions as a form holds them, with what it would send of each: undefined for one that isn't right yet */
function open({
  start = [],
  stored = {},
  docClass = '',
  classLabel = docClass,
  properties = offered,
  kind = 'all',
  offers = properties,
}: { start?: string[]; stored?: Partial<ConditionDraft>; docClass?: string; classLabel?: string; properties?: RuleProperty[]; kind?: 'all' | 'documents' | 'emails'; offers?: RuleProperty[] } = {}) {
  let held: ConditionDraft[] = []
  function Form() {
    const [conditions, setConditions] = useState(() => properties.filter((one) => start.includes(one.id)).map((one) => ({ ...newCondition(one), ...stored })))
    held = conditions
    return <RuleConditions conditions={conditions} docClass={docClass} classLabel={classLabel} kind={kind} offered={offers} refused={new Map()} onChange={setConditions} />
  }
  const view = render(
    <ServicesProvider api={fakeApi(users)} signedOut={createSignedOut()}>
      <QueryClientProvider client={createQueryClient({ retry: false })}>
        <Form />
      </QueryClientProvider>
    </ServicesProvider>,
  )
  return { view, sent: () => held.map(conditionOf) }
}

const adder = () => screen.getByRole('combobox', { name: 'Add a Condition' }) as HTMLSelectElement
const offers = () => [...adder().options].slice(1).map((option) => option.textContent)
const groups = () => [...adder().querySelectorAll('optgroup')].map((group) => [group.label, ...[...group.children].map((option) => option.textContent)])
const row = (label: string) => within(screen.getByRole('group', { name: `${label} Condition` }))
const checked = (box: HTMLElement) => (box as HTMLInputElement).checked

describe('Add a Condition', () => {
  it('offers the properties of every Class, and with a Class its own too, those with no condition yet', async () => {
    const { view } = open()
    expect(offers()).toEqual(['Status', 'Reference', 'Amount Due', 'Due', 'Paid', 'Approver'])
    expect(screen.getByText('A document has to meet every condition.', { exact: false })).toBeTruthy()
    expect(screen.getByText(/Built-in properties can always be used\. With no Class chosen, custom ones have to be of every Class\.$/)).toBeTruthy()
    await userEvent.selectOptions(adder(), 'Reference')
    expect(offers()).toEqual(['Status', 'Amount Due', 'Due', 'Paid', 'Approver'])
    // The new condition's own field has the focus, and the list is ready for the next
    expect(document.activeElement).toBe(row('Reference').getByRole('textbox', { name: 'Reference' }))
    expect(adder().value).toBe('')
    view.unmount()
    open({ docClass: 'Evidence' })
    expect(offers()).toEqual(['Status', 'Reference', 'Amount Due', 'Due', 'Paid', 'Approver', 'Exhibit No', 'Court'])
    expect(screen.getByText(/Built-in properties can always be used, and the custom ones of every Class and of Evidence\.$/)).toBeTruthy()
  })

  it("groups Healdan's own properties, an email's and the custom ones, and draws no empty group", async () => {
    const { view } = open({ properties: everything })
    const builtIn = ['Built In', 'Author', 'Typist', 'Comments', 'Legacy doc #']
    const emails = ['Emails Only', 'From', 'To', 'CC', 'Subject', 'Sent', 'Received']
    expect(groups()).toEqual([builtIn, emails, ['Custom', 'Status', 'Reference', 'Amount Due', 'Due', 'Paid', 'Approver']])
    await expectNoAxeViolations(view.container)
    view.unmount()
    const documents = open({ properties: everything, kind: 'documents' })
    expect(groups().map((group) => group[0])).toEqual(['Built In', 'Custom'])
    documents.view.unmount()
    // Whatever the Class, and with no custom property at all
    open({ properties: ruleBuiltIn, kind: 'emails', docClass: 'Evidence', start: ruleBuiltIn.slice(0, 4).map((one) => one.id) })
    expect(groups()).toEqual([emails])
  })

  it("puts the focus in a new Date's first part, and in a new Person's box", async () => {
    open()
    await userEvent.selectOptions(adder(), 'Due')
    expect(document.activeElement).toBe(within(row('Due').getByRole('group', { name: 'From' })).getAllByRole('spinbutton')[0])
    await userEvent.selectOptions(adder(), 'Approver')
    expect(document.activeElement).toBe(row('Approver').getByRole('combobox', { name: 'Add a Person' }))
  })

  it('takes ten at most, and says so', async () => {
    const many: RuleProperty[] = Array.from({ length: 11 }, (_, i) => ({ id: `p.text${i}`, label: `Text ${i}`, type: 'string', list: false, builtIn: false, emailsOnly: false }))
    open({ properties: many, start: many.slice(0, 9).map((one) => one.id) })
    expect(adder().disabled).toBe(false)
    await userEvent.selectOptions(adder(), 'Text 9')
    expect(adder().disabled).toBe(true)
    expect(screen.getByText('A rule takes ten conditions at most.')).toBeTruthy()
    await userEvent.click(screen.getByRole('button', { name: 'Remove Text 3 Condition' }))
    expect(adder().disabled).toBe(false)
    expect(offers()).toEqual(['Text 3', 'Text 10'])
  })

  it('is greyed once every property offered has a condition', () => {
    open({ properties: offered.slice(0, 1), start: ['p.status'] })
    expect(adder().disabled).toBe(true)
    expect(screen.getByText("No other property applies to this Class and Kind. A custom property's Classes are set in Settings → Properties.")).toBeTruthy()
  })

  it('removes a condition, the focus going to the next one, then to Add a Condition', async () => {
    const { sent } = open({ start: ['p.reference', 'p.paid'] })
    await userEvent.click(screen.getByRole('button', { name: 'Remove Reference Condition' }))
    expect(screen.queryByRole('group', { name: 'Reference Condition' })).toBeNull()
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Remove Paid Condition' }))
    await userEvent.keyboard('{Enter}')
    expect(sent()).toEqual([])
    expect(document.activeElement).toBe(adder())
  })
})

describe("A condition's control", () => {
  it("ticks a List's options and None", async () => {
    const { sent, view } = open({ start: ['p.status'] })
    expect(row('Status').getByText('Say what Status has to be, or remove the condition.')).toBeTruthy()
    expect(sent()).toEqual([undefined])
    expect(row('Status').getAllByRole('checkbox').map((box) => box.closest('label')!.textContent)).toEqual(['Late', 'Open', 'Paid', 'None'])
    await userEvent.click(row('Status').getByRole('checkbox', { name: 'None' }))
    expect(sent()).toEqual([{ property: 'p.status', none: true }])
    await userEvent.click(row('Status').getByRole('checkbox', { name: 'Open' }))
    expect(sent()).toEqual([{ property: 'p.status', values: ['Open'], none: true }])
    expect(row('Status').queryByText(/^Say what/)).toBeNull()
    await expectNoAxeViolations(view.container)
  })

  it('ticks Yes, No and None of a Yes or No', async () => {
    const { sent } = open({ start: ['p.paid'] })
    expect(row('Paid').getAllByRole('checkbox').map((box) => box.closest('label')!.textContent)).toEqual(['Yes', 'No', 'None'])
    await userEvent.click(row('Paid').getByRole('checkbox', { name: 'No' }))
    await userEvent.click(row('Paid').getByRole('checkbox', { name: 'None' }))
    expect(sent()).toEqual([{ property: 'p.paid', values: ['no'], none: true }])
  })

  it('takes people by name, each once and each removable, and None', async () => {
    const { sent } = open({ start: ['p.approver'] })
    const box = () => row('Approver').getByRole('combobox', { name: 'Add a Person' }) as HTMLInputElement
    for (let i = 0; i < 2; i++) {
      await userEvent.type(box(), 'hel')
      await act(() => new Promise((resolve) => setTimeout(resolve, TYPING_DELAY_MS + 100)))
      await userEvent.click(await screen.findByRole('option', { name: /Helen Ashcombe/ }))
    }
    expect(box().value).toBe('')
    expect(within(row('Approver').getByRole('list', { name: 'Approver' })).getAllByRole('listitem').map((one) => one.textContent)).toEqual(['Helen Ashcombe'])
    expect(sent()).toEqual([{ property: 'p.approver', values: ['helen'] }])
    await userEvent.click(row('Approver').getByRole('checkbox', { name: 'None' }))
    await userEvent.click(row('Approver').getByRole('button', { name: 'Remove Helen Ashcombe' }))
    expect(sent()).toEqual([{ property: 'p.approver', none: true }])
  })

  it("takes an Author by name and an email's Subject as text", async () => {
    const { sent } = open({ properties: everything, start: ['p.author', 'p.emailsubject'] })
    await userEvent.type(row('Author').getByRole('combobox', { name: 'Add a Person' }), 'hel')
    await act(() => new Promise((resolve) => setTimeout(resolve, TYPING_DELAY_MS + 100)))
    await userEvent.click(await screen.findByRole('option', { name: /Helen Ashcombe/ }))
    await userEvent.type(row('Subject').getByRole('textbox', { name: 'Subject' }), 'Matter Intake:')
    expect(sent()).toEqual([
      { property: 'p.author', values: ['helen'] },
      { property: 'p.emailsubject', text: 'Matter Intake:' },
    ])
  })

  it('says only emails can meet a condition on what only they have, unless the Kind says it', () => {
    const { view } = open({ properties: everything, start: ['p.author', 'p.emailsubject'] })
    expect(row('Subject').getByText('Only emails can meet this condition.')).toBeTruthy()
    expect(row('Author').queryByText('Only emails can meet this condition.')).toBeNull()
    view.unmount()
    open({ properties: everything, start: ['p.emailsubject'], kind: 'emails' })
    expect(row('Subject').queryByText('Only emails can meet this condition.')).toBeNull()
  })

  it('says a property no rule can name has to go, whatever the Class', () => {
    // Hidden in the profile since the rule was saved, so the server lists it for no rule
    const { view } = open({ properties: everything, start: ['p.emailsubject'], offers: everything.filter((one) => one.id !== 'p.emailsubject') })
    expect(row('Subject').getByText("Subject can't be used in a rule any more. Remove the condition.")).toBeTruthy()
    expect(row('Subject').queryByText(/isn't a property of/)).toBeNull()
    view.unmount()
    open({ properties: everything, start: ['p.emailsubject'], offers: ruleBuiltIn.slice(0, 4), docClass: 'Evidence' })
    expect(row('Subject').getByText("Subject can't be used in a rule any more. Remove the condition.")).toBeTruthy()
  })

  it("says when the rule's Kind leaves out what the property belongs to", () => {
    open({ properties: everything, start: ['p.author', 'p.emailsubject'], kind: 'documents' })
    expect(row('Subject').getByText('Subject is a property of emails only. Remove the condition, or choose another Kind.')).toBeTruthy()
    expect(row('Subject').queryByText('Only emails can meet this condition.')).toBeNull()
    expect(row('Author').queryByText(/is a property of emails only|isn't a property/)).toBeNull()
  })

  it('puts the focus back in the box after a pick, someone already there included', async () => {
    open({ start: ['p.approver'] })
    const box = () => row('Approver').getByRole('combobox', { name: 'Add a Person' })
    await userEvent.click(box())
    for (let i = 0; i < 2; i++) {
      // Typed where the focus is, as someone at the keyboard does
      await userEvent.keyboard('hel')
      await act(() => new Promise((resolve) => setTimeout(resolve, TYPING_DELAY_MS + 100)))
      await screen.findByRole('option', { name: /Helen Ashcombe/ })
      await userEvent.keyboard('{ArrowDown}{Enter}')
      expect(row('Approver').getAllByRole('listitem')).toHaveLength(1)
      expect(document.activeElement).toBe(box())
    }
  })

  it('removes a person, the focus going to the next one, then the one before, then the box', async () => {
    const { sent } = open({ start: ['p.approver'], stored: { values: ['ann', 'helen', 'omar'], people: { ann: 'Ann Lee', helen: 'Helen Ashcombe', omar: 'Omar Reyes' } } })
    const remove = (name: string) => row('Approver').getByRole('button', { name: `Remove ${name}` })
    await userEvent.click(remove('Helen Ashcombe'))
    expect(document.activeElement).toBe(remove('Omar Reyes'))
    await userEvent.keyboard('{Enter}')
    expect(document.activeElement).toBe(remove('Ann Lee'))
    await userEvent.keyboard('{Enter}')
    expect(document.activeElement).toBe(row('Approver').getByRole('combobox', { name: 'Add a Person' }))
    expect(sent()).toEqual([undefined])
  })

  it("keeps a List's value that is no longer one of its options, until it's unticked", async () => {
    const { sent } = open({ start: ['p.status'], stored: { values: ['Disputed', 'Open'] } })
    const ticks = () => (row('Status').getAllByRole('checkbox') as HTMLInputElement[]).map((box) => [box.closest('label')!.textContent, box.checked])
    expect(ticks()).toEqual([['Late', false], ['Open', true], ['Paid', false], ['Disputed', true], ['None', false]])
    expect(sent()).toEqual([{ property: 'p.status', values: ['Disputed', 'Open'] }])
    await userEvent.click(row('Status').getByRole('checkbox', { name: 'Disputed' }))
    expect(ticks()).toEqual([['Late', false], ['Open', true], ['Paid', false], ['None', false]])
    expect(sent()).toEqual([{ property: 'p.status', values: ['Open'] }])
  })

  it('takes a text, trimmed and of 200 characters at most, or Has No Value in its place', async () => {
    const { sent } = open({ start: ['p.reference'] })
    const text = () => row('Reference').getByRole('textbox', { name: 'Reference' })
    await userEvent.type(text(), '  ')
    expect(sent()).toEqual([undefined])
    await userEvent.type(text(), 'north ')
    expect(sent()).toEqual([{ property: 'p.reference', text: 'north' }])
    await userEvent.click(text())
    await userEvent.paste('x'.repeat(196))
    expect(row('Reference').getByText('Use 200 characters at most.')).toBeTruthy()
    expect(sent()).toEqual([undefined])
    await userEvent.click(row('Reference').getByRole('checkbox', { name: 'Has No Value' }))
    expect(text().matches(':disabled')).toBe(true)
    expect(row('Reference').queryByText('Use 200 characters at most.')).toBeNull()
    expect(sent()).toEqual([{ property: 'p.reference', none: true }])
  })

  it('takes a least, a most or both, commas allowed, and says what is wrong with them', async () => {
    const { sent } = open({ start: ['p.amountdue'] })
    const least = row('Amount Due').getByRole('textbox', { name: 'At Least' })
    const most = row('Amount Due').getByRole('textbox', { name: 'At Most' })
    await userEvent.type(least, '2,000')
    expect(sent()).toEqual([{ property: 'p.amountdue', min: '2000' }])
    await userEvent.type(most, '1e3')
    expect(row('Amount Due').getByText('Enter a number.')).toBeTruthy()
    expect(sent()).toEqual([undefined])
    await userEvent.clear(most)
    await userEvent.type(most, '1999.5')
    expect(row('Amount Due').getByText('At Most is below At Least.')).toBeTruthy()
    expect(sent()).toEqual([undefined])
    await userEvent.click(row('Amount Due').getByRole('checkbox', { name: 'Has No Value' }))
    expect(least.matches(':disabled')).toBe(true)
    expect(row('Amount Due').queryByText('At Most is below At Least.')).toBeNull()
    expect(sent()).toEqual([{ property: 'p.amountdue', none: true }])
  })

  it('takes a first day, a last day or both, holding a reversed range back, or Has No Value', async () => {
    const { sent } = open({ start: ['p.due'] })
    const day = async (end: string, typed: string) => {
      await userEvent.click(within(row('Due').getByRole('group', { name: end })).getByRole('spinbutton', { name: /month/i }))
      await userEvent.keyboard(typed)
    }
    await day('From', '03102026')
    expect(sent()).toEqual([{ property: 'p.due', from: '2026-03-10' }])
    await day('To', '03012026')
    expect(row('Due').getByText('The end date is before the start date.')).toBeTruthy()
    expect(sent()).toEqual([undefined])
    const none = row('Due').getByRole('checkbox', { name: 'Has No Value' })
    await userEvent.click(none)
    expect(checked(none)).toBe(true)
    expect(row('Due').queryByText('The end date is before the start date.')).toBeNull()
    expect(row('Due').getAllByRole('spinbutton').every((one) => one.getAttribute('aria-disabled') === 'true')).toBe(true)
    expect(sent()).toEqual([{ property: 'p.due', none: true }])
  })

  it("holds back a day that isn't whole, a stored one it stands in for included", async () => {
    const { sent } = open({ start: ['p.due'], stored: { from: '2026-03-01' } })
    const unfinished = 'Enter a whole day, with all four digits of the year.'
    const part = (end: string, name: RegExp) => within(row('Due').getByRole('group', { name: new RegExp(`^${end}`) })).getByRole('spinbutton', { name })
    // A year of two digits beside a whole day
    await userEvent.click(part('To', /month/i))
    await userEvent.keyboard('033126')
    expect(row('Due').getByText(unfinished)).toBeTruthy()
    expect(sent()).toEqual([undefined])
    // From another part, as the year goes on from what was typed while it keeps the focus
    await userEvent.click(part('To', /month/i))
    await userEvent.click(part('To', /year/i))
    await userEvent.keyboard('2026')
    expect(row('Due').queryByText(unfinished)).toBeNull()
    expect(sent()).toEqual([{ property: 'p.due', from: '2026-03-01', to: '2026-03-31' }])
    // The stored day's year typed short, then a part of it cleared
    await userEvent.click(part('From', /year/i))
    await userEvent.keyboard('25')
    expect(sent()).toEqual([undefined])
    await userEvent.keyboard('{Backspace}{Backspace}')
    expect(row('Due').getByText(unfinished)).toBeTruthy()
    expect(sent()).toEqual([undefined])
    // Has No Value stands in for it
    await userEvent.click(row('Due').getByRole('checkbox', { name: 'Has No Value' }))
    expect(row('Due').queryByText(unfinished)).toBeNull()
    expect(sent()).toEqual([{ property: 'p.due', none: true }])
    await userEvent.click(row('Due').getByRole('checkbox', { name: 'Has No Value' }))
    expect(sent()).toEqual([undefined])
    await userEvent.click(part('From', /year/i))
    await userEvent.keyboard('2026')
    expect(sent()).toEqual([{ property: 'p.due', from: '2026-03-01', to: '2026-03-31' }])
  })

  it("says when the rule's Class doesn't have the property", () => {
    open({ start: ['p.court', 'p.exhibit'], docClass: 'Pleadings' })
    expect(row('Exhibit No').getByText("Exhibit No isn't a property of Pleadings. Remove the condition, or choose another Class.")).toBeTruthy()
    expect(row('Court').queryByText(/isn't a property/)).toBeNull()
  })

  it('calls the Class by its label', () => {
    open({ start: ['p.exhibit'], docClass: 'Pleadings', classLabel: 'Court Pleadings' })
    expect(screen.getByText(/ and of Court Pleadings\./)).toBeTruthy()
    expect(row('Exhibit No').getByText(/^Exhibit No isn't a property of Court Pleadings\./)).toBeTruthy()
  })

  it("describes its group by what's wrong with it", async () => {
    const { view } = open({ start: ['p.reference', 'p.exhibit'], docClass: 'Pleadings' })
    const describedBy = (label: string) =>
      (screen.getByRole('group', { name: `${label} Condition` }).getAttribute('aria-describedby') ?? '')
        .split(' ')
        .filter((id) => id !== '')
        .map((id) => document.getElementById(id)?.textContent)
    expect(describedBy('Reference')).toEqual(['Say what Reference has to be, or remove the condition.'])
    expect(describedBy('Exhibit No')).toEqual([
      'Say what Exhibit No has to be, or remove the condition.',
      "Exhibit No isn't a property of Pleadings. Remove the condition, or choose another Class.",
    ])
    await expectNoAxeViolations(view.container)
    await userEvent.type(row('Reference').getByRole('textbox', { name: 'Reference' }), 'north')
    expect(describedBy('Reference')).toEqual([])
  })
})
