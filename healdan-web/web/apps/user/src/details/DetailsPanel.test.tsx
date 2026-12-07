// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { expectNoAxeViolations } from '../test/axe'
import { detailsRoutes, letter, propertiesOf as fields } from '../test/details'
import { children, document, favorite, folder, page, problem, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { formatDateTime } from '@healdan/ui'
import { THUMBNAIL_RETRY_MS } from './DetailsPanel'
import detailsCss from './details.module.css?raw'
import type { components } from '@healdan/api'

type S = components['schemas']

const correspondence = folder({ id: 7, name: 'Correspondence' })

function routes(over: Routes = {}): Routes {
  return {
    'GET /v1/folders/7': correspondence,
    'GET /v1/folders/7/children': children([letter]),
    ...detailsRoutes(letter),
    ...over,
  }
}

const details = () => screen.findByRole('region', { name: 'Details' })
// The tabs are there while their answers come, so wait for what they list. Only the selected tab's panel is drawn.
async function propertiesOf(panel: HTMLElement) {
  await within(panel).findAllByRole('term')
  return within(panel).getByRole('tabpanel', { name: 'Properties' })
}
async function versionsOf(panel: HTMLElement) {
  await userEvent.click(await within(panel).findByRole('tab', { name: /^Versions/ }))
  await within(panel).findAllByRole('listitem')
  return within(panel).getByRole('tabpanel', { name: /^Versions/ })
}

afterEach(() => Object.defineProperty(navigator, 'clipboard', { value: undefined, configurable: true }))

describe('DetailsPanel', () => {
  it('shows the thumbnail with Preview, the name, the doc #, version and size, and the actions', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()

    expect(await within(panel).findByRole('heading', { level: 2, name: 'Letter from Dunmere Pryce.pdf' })).toBeTruthy()
    expect(within(panel).getByText('# 10388 · Version 2.1 · 209 KB')).toBeTruthy()
    const thumbnail = panel.querySelector('img')
    // Addressed by its file version, so a new version's never comes from the browser's cache
    expect(thumbnail?.getAttribute('src')).toBe('/api/v1/documents/10388/thumbnail?v=2.1')
    for (const name of ['Open', 'Download', 'Preview', 'Copy Link']) {
      expect((within(panel).getByRole('button', { name }) as HTMLButtonElement).disabled).toBe(false)
    }
    // Edit Properties is in the Properties tab, not among the actions, where it read as editing the document. It's for
    // a document whose properties the person may change: none of these fields says it may be.
    const properties = await propertiesOf(panel)
    expect((within(properties).getByRole('button', { name: 'Edit Properties' }) as HTMLButtonElement).disabled).toBe(true)
    expect(within(panel).queryByRole('button', { name: 'Edit' })).toBeNull()
  })

  // Web polish spec 5.2 and 6: the details' buttons as one group of icons, Preview first, and nothing on the thumbnail
  it('groups Preview, Open, Download, Copy Link and Check Out as icons', async () => {
    const user = userEvent.setup()
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    const group = await within(panel).findByRole('group', { name: 'Document Actions' })
    const buttons = within(group).getAllByRole('button')
    expect(buttons.map((button) => button.getAttribute('aria-label'))).toEqual(['Preview', 'Open', 'Download', 'Copy Link', 'Check Out'])
    for (const button of buttons) expect(button.textContent).toBe('')
    expect(within(group).getByRole('button', { name: 'Copy Link' }).querySelector('.tabler-icon-link')).toBeTruthy()
    await user.hover(within(group).getByRole('button', { name: 'Preview' }))
    expect((await screen.findByRole('tooltip', {}, { timeout: 2000 })).textContent).toBe('Preview Space')
    await user.hover(within(group).getByRole('button', { name: 'Open' }))
    await waitFor(() => expect(screen.getByRole('tooltip').textContent).toBe('Open Enter'), { timeout: 2000 })
  })

  it('tints the header', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    const heading = await within(panel).findByRole('heading', { level: 2, name: 'Letter from Dunmere Pryce.pdf' })
    const header = heading.closest('[class*="detailsHeader"]')!
    expect(header.contains(panel.querySelector('.thumb'))).toBe(true)
    expect(getComputedStyle(header).backgroundColor).toBe('rgb(245, 248, 252)')
    // The tabs come after it, outside it
    expect(header.contains(within(panel).getByRole('tablist'))).toBe(false)
  })

  it('puts no button on the thumbnail, and opens Quick Look on a click', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    const thumb = await waitFor(() => {
      const found = panel.querySelector<HTMLElement>('.thumb')
      expect(found?.querySelector('img')).toBeTruthy()
      return found!
    })
    expect(within(thumb).queryByRole('button')).toBeNull()
    // Not a Tab stop: the group's Preview is the keyboard's way
    expect(thumb.tabIndex).toBe(-1)
    expect(thumb.hasAttribute('tabindex')).toBe(false)
    await userEvent.click(thumb.querySelector('img')!)
    expect(await screen.findByRole('dialog', { name: 'Quick Look: Letter from Dunmere Pryce.pdf' })).toBeTruthy()
  })

  it("opens Quick Look from the kind's icon when there's no thumbnail", async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    const img = await waitFor(() => {
      const found = panel.querySelector('img')
      expect(found).toBeTruthy()
      return found!
    })
    fireEvent.error(img)
    const icon = await waitFor(() => {
      const found = panel.querySelector('.thumb svg')
      expect(found).toBeTruthy()
      return found!
    })
    await userEvent.click(icon)
    expect(await screen.findByRole('dialog', { name: 'Quick Look: Letter from Dunmere Pryce.pdf' })).toBeTruthy()
  })

  it('makes Edit Properties an icon at the top right of Properties', async () => {
    const user = userEvent.setup()
    await renderApp('/folders/7?sel=10388', routes())
    const properties = await propertiesOf(await details())
    const edit = within(properties).getByRole('button', { name: 'Edit Properties' })
    expect(edit.textContent).toBe('')
    expect(edit.querySelector('.tabler-icon-adjustments-horizontal')).toBeTruthy()
    await user.hover(edit.parentElement!)
    expect((await screen.findByRole('tooltip', {}, { timeout: 2000 })).textContent).toBe('Edit Properties')
  })

  it('adds the document to Favorites with the star by its name, which Tab reaches, and takes it out again', async () => {
    let favorites: S['FavoriteView'][] = []
    const sent: unknown[] = []
    const { api } = await renderApp(
      '/folders/7?sel=10388',
      routes({
        'GET /v1/me/favorites': () => page(favorites),
        'POST /v1/me/favorites': ({ body }: { body?: unknown }) => {
          sent.push(body)
          favorites = [favorite(letter, 960)]
          return favorites[0]
        },
        'DELETE /v1/me/favorites/*': () => {
          favorites = []
          return undefined
        },
      }),
    )
    const panel = await details()
    const add = await within(panel).findByRole('button', { name: 'Add Document to Favorites' })
    await waitFor(() => expect((add as HTMLButtonElement).disabled).toBe(false))
    // The star comes just before the group's Preview, the thumbnail being no Tab stop (web polish spec 6)
    within(panel).getByRole('button', { name: 'Preview' }).focus()
    await userEvent.tab({ shift: true })
    expect(globalThis.document.activeElement).toBe(add)

    await userEvent.keyboard('{Enter}')
    const remove = await within(panel).findByRole('button', { name: 'Remove Document from Favorites' })
    expect(sent).toEqual([{ docNumber: 10388 }])
    // My Favorites shows it too
    expect(await within(screen.getByRole('navigation', { name: 'Navigation' })).findByRole('link', { name: /Letter from Dunmere Pryce/ })).toBeTruthy()

    await userEvent.click(remove)
    expect(await within(panel).findByRole('button', { name: 'Add Document to Favorites' })).toBeTruthy()
    expect(api.callsTo('DELETE /v1/me/favorites/960')).toHaveLength(1)
  })

  it('keeps the star focusable while it works, as Chromium moves the focus off a disabled button, and takes no second press', async () => {
    let answer: (value: S['FavoriteView']) => void = () => {}
    const { api } = await renderApp(
      '/folders/7?sel=10388',
      routes({
        'GET /v1/me/favorites': page([]),
        'POST /v1/me/favorites': () => new Promise<S['FavoriteView']>((resolve) => (answer = resolve)),
      }),
    )
    const panel = await details()
    const add = (await within(panel).findByRole('button', { name: 'Add Document to Favorites' })) as HTMLButtonElement
    await waitFor(() => expect(add.disabled).toBe(false))
    add.focus()
    await userEvent.keyboard('{Enter}')

    await waitFor(() => expect(add.getAttribute('aria-disabled')).toBe('true'))
    expect(add.disabled).toBe(false)
    expect(globalThis.document.activeElement).toBe(add)
    await userEvent.keyboard('{Enter}')
    expect(api.callsTo('POST /v1/me/favorites')).toHaveLength(1)
    await act(async () => answer(favorite(letter, 960)))
  })

  it('lists the properties in order, without Location outside search results and without the email fields of a document', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()

    const list = await propertiesOf(panel)
    const labels = within(list).getAllByRole('term').map((term) => term.textContent)
    expect(labels).toEqual(['Client', 'Matter', 'Class', 'Subclass', 'Author', 'Typist', 'Date Filed'])
    const value = (label: string) => within(list).getByText(label).nextElementSibling?.textContent
    expect(value('Client')).toBe('1001 – Saltmarsh Shipping Ltd')
    expect(value('Matter')).toBe('1001.1 – Charter Dispute')
    expect(value('Class')).toBe('Letters')
    expect(value('Subclass')).toBe('Incoming')
    expect(value('Author')).toBe('Jamie Clarke')
    expect(value('Typist')).toBe('Priya Nair')
    expect(value('Date Filed')).toBe('Sep 29, 2026')
  })

  // User app gaps spec 6.3 (D10): a Links section at the foot of Properties, only when the document has a link
  it('puts the links at the foot of Properties, each opening the other document', async () => {
    const email = document({ docNumber: 10387, name: 'Re Charter Dispute.eml' })
    const { router } = await renderApp(
      '/folders/7?sel=10388',
      routes({ 'GET /v1/documents/10388/links': { ...page([{ id: 70, kind: 'attached-to', document: email }]), canRemove: false } }),
    )
    const panel = await details()
    const properties = await propertiesOf(panel)

    const links = await within(properties).findByRole('group', { name: 'Links (1)' })
    expect(within(links).getByRole('link').getAttribute('href')).toBe('/app/doc/10387')
    expect(properties.lastElementChild).toBe(links)
    expect(links.textContent).toContain('# 10387 · Attached to')
    expect(within(links).queryByRole('button')).toBeNull()
    await userEvent.click(within(links).getByRole('link', { name: 'Re Charter Dispute.eml' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/doc/10387'))
  })

  // With the last row gone, its Remove and the section go too: the focus stays in the tab rather than fall to the page
  it('gives the focus to Edit Properties once the last link is removed', async () => {
    const email = document({ docNumber: 10387, name: 'Re Charter Dispute.eml' })
    let listed: S['LinkView'][] = [{ id: 70, kind: 'attached-to', document: email }]
    await renderApp(
      '/folders/7?sel=10388',
      routes({
        'GET /v1/documents/10388/properties': page(fields().map((field) => ({ ...field, editable: true }))),
        'GET /v1/documents/10388/links': () => ({ ...page(listed), canRemove: true }),
        'DELETE /v1/documents/10388/links/70': () => {
          listed = []
        },
      }),
    )
    const properties = await propertiesOf(await details())
    const links = await within(properties).findByRole('group', { name: 'Links (1)' })

    await userEvent.click(within(links).getByRole('button', { name: 'Remove link to Re Charter Dispute.eml (# 10387)' }))
    await userEvent.click(within(await screen.findByRole('dialog', { name: 'Remove this link?' })).getByRole('button', { name: 'Remove Link' }))

    await waitFor(() => expect(within(properties).queryByRole('group', { name: /^Links/ })).toBeNull())
    await waitFor(() => expect(globalThis.document.activeElement).toBe(within(properties).getByRole('button', { name: 'Edit Properties' })))
  })

  it('gives the focus to the Properties tab once the last link is removed, while Edit Properties is greyed out', async () => {
    const email = document({ docNumber: 10387, name: 'Re Charter Dispute.eml' })
    let listed: S['LinkView'][] = [{ id: 70, kind: 'attached-to', document: email }]
    await renderApp(
      '/folders/7?sel=10388',
      routes({
        'GET /v1/documents/10388/links': () => ({ ...page(listed), canRemove: true }),
        'DELETE /v1/documents/10388/links/70': () => {
          listed = []
        },
      }),
    )
    const panel = await details()
    const properties = await propertiesOf(panel)
    const links = await within(properties).findByRole('group', { name: 'Links (1)' })
    expect((within(properties).getByRole('button', { name: 'Edit Properties' }) as HTMLButtonElement).disabled).toBe(true)

    await userEvent.click(within(links).getByRole('button', { name: 'Remove link to Re Charter Dispute.eml (# 10387)' }))
    await userEvent.click(within(await screen.findByRole('dialog', { name: 'Remove this link?' })).getByRole('button', { name: 'Remove Link' }))

    await waitFor(() => expect(within(properties).queryByRole('group', { name: /^Links/ })).toBeNull())
    await waitFor(() => expect(globalThis.document.activeElement).toBe(within(panel).getByRole('tab', { name: 'Properties' })))
  })

  it('has no Links section for a document with none, or whose links cannot be read', async () => {
    for (const answer of [{ ...page([]), canRemove: true }, problem(500, 'server-error')]) {
      const { api, view } = await renderApp('/folders/7?sel=10388', routes({ 'GET /v1/documents/10388/links': answer }))
      const properties = await propertiesOf(await details())
      await waitFor(() => expect(api.callsTo('GET /v1/documents/10388/links')).toHaveLength(1))
      await act(async () => {})

      expect(within(properties).queryByRole('group')).toBeNull()
      expect(within(properties).getAllByRole('term')).toHaveLength(7)
      view.unmount()
    }
  })

  it("shows an email's From, To, Sent and Received", async () => {
    const email = document({ docNumber: 10500, name: 'Re Laytime.eml', size: 4_000 })
    await renderApp(
      '/folders/7?sel=10500',
      routes({
        'GET /v1/folders/7/children': children([email]),
        ...detailsRoutes(email, {
          'GET /v1/documents/10500/properties': page(
            fields({
              emailfrom: 'Dunmere Pryce <dp@example.test>',
              emailto: 'priya@example.test',
              emailsent: '2026-10-01T08:15:00Z',
              emailreceived: '2026-10-01T08:16:00Z',
            }),
          ),
        }),
      }),
    )
    const panel = await details()

    const list = await propertiesOf(panel)
    expect(within(list).getAllByRole('term').map((term) => term.textContent)).toEqual([
      'Client',
      'Matter',
      'Class',
      'Subclass',
      'Author',
      'Typist',
      'Date Filed',
      'From',
      'To',
      'Sent',
      'Received',
    ])
    expect(within(list).getByText('Dunmere Pryce <dp@example.test>')).toBeTruthy()
  })

  it('lists the versions, newest first, each with its earlier rows folded under it', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()

    const list = await versionsOf(panel)
    const rows = within(list).getAllByRole('listitem')
    expect(rows.map((row) => within(row).getByText(/^Version /).textContent)).toEqual(['Version 2', 'Version 1'])
    expect(rows[0]!.textContent).toContain('Latest 2.1')
    expect(rows[0]!.textContent).toContain('Jamie Clarke')
    expect(rows[0]!.textContent).toContain('Fixed the date')
    expect(list.querySelector('[aria-current]')).toBeNull()

    await userEvent.click(within(list).getByRole('button', { name: '1 Earlier in Version 2' }))
    const earlier = within(rows[0]!).getByRole('list')
    expect(within(earlier).getByRole('listitem').textContent).toContain('Priya Nair')
  })

  // Spec 5.2: Restore is offered while the person may change the document and nobody holds it
  it('offers Restore on an earlier version, and asks first', async () => {
    const { api } = await renderApp('/folders/7?sel=10388', routes())
    const list = await versionsOf(await details())

    // Version 2's newest row, 2.1, is the current file
    expect(within(list).getAllByRole('button', { name: /^Restore/ }).map((button) => button.getAttribute('aria-label'))).toEqual(['Restore Version 1'])
    await userEvent.click(within(list).getByRole('button', { name: 'Restore Version 1' }))

    const asked = await screen.findByRole('dialog', { name: 'Restore Version 1?' })
    expect(asked.textContent).toContain('becomes Version 3.')
    expect(api.callsTo('POST /v1/documents/10388/versions/*/restore')).toHaveLength(0)
  })

  it("takes the current file from the document, not the newest row, which a restore's answer is ahead of", async () => {
    // The document is at 3.0 and its timeline, read before, still ends at 2.1, whose row now offers it
    const ahead = document({ ...letter, version: '3.0', fileVersion: '3.0' })
    await renderApp('/folders/7?sel=10388', routes({ 'GET /v1/folders/7/children': children([ahead]), ...detailsRoutes(ahead) }))
    const list = await versionsOf(await details())

    expect(within(list).getAllByRole('button', { name: /^Restore/ }).map((button) => button.getAttribute('aria-label'))).toEqual(['Restore Version 2.1', 'Restore Version 1'])
  })

  it('offers no Restore on a document the person may not change, or one anybody holds, themselves included', async () => {
    const readOnly = document({ ...letter, canEdit: false })
    const mine = document({ ...letter, hold: { kind: 'checkout', by: { id: 5, name: 'Priya Nair' }, since: '2026-11-07T10:14:00Z', device: null, heldOn: null } })
    for (const doc of [readOnly, mine]) {
      const { view } = await renderApp('/folders/7?sel=10388', routes({ 'GET /v1/folders/7/children': children([doc]), ...detailsRoutes(doc) }))
      const list = await versionsOf(await details())
      expect(within(list).getAllByRole('button', { name: /^Preview/ }).length).toBeGreaterThan(0)
      expect(within(list).queryByRole('button', { name: /^Restore/ })).toBeNull()
      view.unmount()
    }
  })

  it('shows a plain file icon, not a broken image, when the thumbnail is missing or the document cannot be opened', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    const img = await waitFor(() => {
      const found = panel.querySelector('img')
      expect(found).toBeTruthy()
      return found!
    })

    // A document with no thumbnail yet answers 404 and the browser fires error on the image
    fireEvent.error(img)

    await waitFor(() => expect(panel.querySelector('img')).toBeNull())
    // The icon of the file's kind, in its colour
    expect(panel.querySelector('.thumb svg')!.getAttribute('data-kind')).toBe('pdf')
  })

  it('asks for a thumbnail that was missing again a little later, as the server makes it after a filing', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    const img = await waitFor(() => {
      const found = panel.querySelector('img')
      expect(found).toBeTruthy()
      return found!
    })
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    try {
      fireEvent.error(img)
      await vi.waitFor(() => expect(panel.querySelector('img')).toBeNull())
      act(() => vi.advanceTimersByTime(THUMBNAIL_RETRY_MS))
      expect(panel.querySelector('img')?.getAttribute('src')).toBe('/api/v1/documents/10388/thumbnail?v=2.1')
    } finally {
      vi.useRealTimers()
    }
  })

  it('asks for the new thumbnail when a new version is saved', async () => {
    let doc = letter
    const { queryClient } = await renderApp('/folders/7?sel=10388', routes({ 'GET /v1/documents/10388': () => doc }))
    const panel = await details()
    await waitFor(() => expect(panel.querySelector('img')?.getAttribute('src')).toBe('/api/v1/documents/10388/thumbnail?v=2.1'))
    doc = { ...letter, version: '3.0', fileVersion: '3.0' }
    await act(() => queryClient.invalidateQueries({ queryKey: ['documents', 10388] }))
    await waitFor(() => expect(panel.querySelector('img')?.getAttribute('src')).toBe('/api/v1/documents/10388/thumbnail?v=3.0'))
  })

  it('asks for no thumbnail of a document the person cannot open', async () => {
    const locked = document({ docNumber: 10388, name: 'Letter.pdf', canOpen: false })
    await renderApp('/folders/7?sel=10388', routes({ 'GET /v1/folders/7/children': children([locked]), ...detailsRoutes(locked) }))
    const panel = await details()

    await within(panel).findByRole('heading', { level: 2, name: 'Letter.pdf' })
    expect(panel.querySelector('img')).toBeNull()
    expect(panel.querySelector('.thumb svg')).toBeTruthy()
  })

  it('says so when the document cannot be loaded, with Try Again', async () => {
    await renderApp('/folders/7?sel=10388', routes({ 'GET /v1/documents/10388': problem(404, 'not-found') }))
    const panel = await details()

    expect(await within(panel).findByText("Not found, or you can't see it.")).toBeTruthy()
    expect(within(panel).getByRole('button', { name: 'Try Again' })).toBeTruthy()
  })

  it('keeps the rest of the details when the properties or the versions cannot be loaded', async () => {
    await renderApp(
      '/folders/7?sel=10388',
      routes({ 'GET /v1/documents/10388/properties': problem(500, 'server-error'), 'GET /v1/documents/10388/versions': problem(500, 'server-error') }),
    )
    const panel = await details()

    expect(await within(panel).findByText("The properties aren't available right now.")).toBeTruthy()
    await userEvent.click(within(panel).getByRole('tab', { name: 'Versions' }))
    expect(await within(panel).findByText("The versions aren't available right now.")).toBeTruthy()
    expect(within(panel).getByRole('heading', { level: 2, name: 'Letter from Dunmere Pryce.pdf' })).toBeTruthy()
  })

  describe('Copy Link', () => {
    it('puts https://host/app/doc/10388 on the clipboard and says "Link copied"', async () => {
      const writeText = vi.fn().mockResolvedValue(undefined)
      await renderApp('/folders/7?sel=10388', routes())
      Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
      const panel = await details()

      await userEvent.click(within(panel).getByRole('button', { name: 'Copy Link' }))

      expect(writeText).toHaveBeenCalledWith(`${window.location.origin}/app/doc/10388`)
      expect(await screen.findByText('Link copied')).toBeTruthy()
    })

    it("says the link couldn't be copied when the clipboard is unavailable", async () => {
      await renderApp('/folders/7?sel=10388', routes())
      const panel = await details()

      await userEvent.click(within(panel).getByRole('button', { name: 'Copy Link' }))

      expect(await screen.findByText("The link couldn't be copied.")).toBeTruthy()
    })
  })

  it('passes axe, on either tab', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    await propertiesOf(panel)
    await expectNoAxeViolations(panel)
    await versionsOf(panel)
    await expectNoAxeViolations(panel)
  })
})

// The helper's Open window has a fixed header and two tabs, and so do the details (the owner's dogfooding punch list,
// 2026-11-14)
describe('the Properties, Versions and Access tabs', () => {
  const other = document({ docNumber: 10431, name: 'Letter to Dunmere Pryce.docx' })
  const both = (over: Routes = {}) => routes({ 'GET /v1/folders/7/children': children([letter, other]), ...detailsRoutes(other), ...over })
  const tab = (panel: HTMLElement, name: string | RegExp) => within(panel).getByRole('tab', { name })

  it('start on Properties, with the versions counted on the Versions tab', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    await propertiesOf(panel)

    expect(within(panel).getByRole('tablist', { name: 'Properties, Versions and Access' })).toBeTruthy()
    expect(tab(panel, 'Properties').getAttribute('aria-selected')).toBe('true')
    await waitFor(() => expect(tab(panel, 'Versions (3)').getAttribute('aria-selected')).toBe('false'))
    // Only the selected tab is drawn
    expect(within(panel).queryAllByRole('listitem')).toHaveLength(0)
  })

  it('say only "Versions" while the versions come', async () => {
    await renderApp('/folders/7?sel=10388', routes({ 'GET /v1/documents/10388/versions': () => new Promise(() => {}) }))
    const panel = await details()
    await propertiesOf(panel)
    expect(tab(panel, 'Versions')).toBeTruthy()
  })

  it('come after the header, whose actions show on both', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    const list = within(panel).getByRole('tablist')
    for (const name of ['Open', 'Download', 'Copy Link']) {
      const button = within(panel).getByRole('button', { name })
      expect(button.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    }
    await versionsOf(panel)
    expect(within(panel).getByRole('button', { name: 'Copy Link' })).toBeTruthy()
  })

  it('stay on the tab the person left while they select other documents', async () => {
    await renderApp('/folders/7?sel=10388', both())
    await versionsOf(await details())

    const row = await within(screen.getByRole('main')).findByRole('row', { name: /Letter to Dunmere/ })
    await userEvent.click(within(row).getByRole('rowheader'))
    const panel = await details()
    await within(panel).findByRole('heading', { level: 2, name: 'Letter to Dunmere Pryce.docx' })
    expect(tab(panel, /^Versions/).getAttribute('aria-selected')).toBe('true')
    // Its two versions, 2 (with 2.1 folded under it) and 1
    expect(await within(panel).findAllByRole('listitem')).toHaveLength(2)
  })
})

// While the document is held, a section of its own says who has it, since when, and where (the owner's dogfooding punch
// list, 2026-11-14). The person is Priya Nair (5), as the fake API's /me says.
describe('Check-Out Info', () => {
  const since = '2026-11-03T10:00:00Z'
  const onMac = { name: 'Healdan Helper on MacBook', app: 'Excel' }
  type Hold = NonNullable<S['DocumentView']['hold']>
  const held = (hold: Partial<Hold>) => document({ ...letter, hold: { kind: 'checkout', by: { id: 5, name: 'Priya Nair' }, since, device: null, heldOn: null, ...hold } })
  async function sectionOf(doc: S['DocumentView'], name = 'Check-Out Info') {
    await renderApp('/folders/7?sel=10388', routes({ 'GET /v1/folders/7/children': children([doc]), ...detailsRoutes(doc) }))
    return within(await details()).findByRole('group', { name })
  }
  const rows = (section: HTMLElement) =>
    Object.fromEntries(within(section).getAllByRole('term').map((term) => [term.textContent, term.nextElementSibling?.textContent]))

  it('is not there for a free document', async () => {
    await renderApp('/folders/7?sel=10388', routes())
    const panel = await details()
    await propertiesOf(panel)
    expect(within(panel).queryByRole('group', { name: /Info$/ })).toBeNull()
  })

  it('shows your own check-out on a computer with all four rows', async () => {
    const section = await sectionOf(held({ device: { id: 'mac-1', ...onMac }, heldOn: onMac }))
    expect(rows(section)).toEqual({
      User: 'Priya Nair (You)',
      'Check-Out Time': formatDateTime(since),
      Application: 'Excel',
      Computer: 'Healdan Helper on MacBook',
    })
  })

  it("shows only who has someone else's check-out and since when, as the API tells nobody else where it is", async () => {
    const section = await sectionOf(held({ by: { id: 9, name: 'Alex Marsh' } }))
    expect(rows(section)).toEqual({ User: 'Alex Marsh', 'Check-Out Time': formatDateTime(since) })
  })

  it("shows an administrator where someone else's check-out is held, from heldOn alone", async () => {
    const section = await sectionOf(held({ by: { id: 9, name: 'Alex Marsh' }, heldOn: onMac }))
    expect(rows(section)).toEqual({ User: 'Alex Marsh', 'Check-Out Time': formatDateTime(since), Application: 'Excel', Computer: 'Healdan Helper on MacBook' })
  })

  // Web polish spec 5.2: the group ends at Copy Link while it's held; the hold's own actions keep their words, inside the
  // card, as they act on what it shows (#345, as Lock Info's Unlock is)
  it('ends the group at Copy Link while the document is held, with Check-Out Info and its labelled actions inside it after it', async () => {
    const section = await sectionOf(held({}))
    const panel = await details()
    const group = within(panel).getByRole('group', { name: 'Document Actions' })
    expect(within(group).getAllByRole('button').map((button) => button.getAttribute('aria-label'))).toEqual(['Preview', 'Open', 'Download', 'Copy Link'])
    expect(group.compareDocumentPosition(section) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(within(section).getAllByRole('button').map((button) => button.textContent)).toEqual(['Check In', 'Release…'])
  })

  it('shows your own check-out from the web page with User and Check-Out Time, over Check In and Release…', async () => {
    const section = await sectionOf(held({}))
    expect(rows(section)).toEqual({ User: 'Priya Nair (You)', 'Check-Out Time': formatDateTime(since) })
    const checkIn = within(section).getByRole('button', { name: 'Check In' })
    expect(within(section).getAllByRole('term').at(-1)!.compareDocumentPosition(checkIn) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(within(section).getByRole('button', { name: 'Release…' })).toBeTruthy()
  })

  it("has no buttons in someone else's Check-Out Info", async () => {
    const section = await sectionOf(held({ by: { id: 9, name: 'Alex Marsh' } }))
    expect(within(section).queryByRole('button')).toBeNull()
  })

  it('is Lock Info for a lock, with its Lock Time', async () => {
    const section = await sectionOf(held({ kind: 'lock', by: { id: 9, name: 'Alex Marsh' } }), 'Lock Info')
    expect(rows(section)).toEqual({ User: 'Alex Marsh', 'Lock Time': formatDateTime(since) })
    expect(within(await details()).queryByRole('group', { name: 'Check-Out Info' })).toBeNull()
  })

  it('leaves out a time or computer the API gives no value for, and says "Someone" when it says no one', async () => {
    const section = await sectionOf(held({ by: null, since: null, heldOn: { name: 'Healdan Helper on MacBook', app: null } }))
    expect(rows(section)).toEqual({ User: 'Someone', Computer: 'Healdan Helper on MacBook' })
  })

  // As the list's marker says "Checked out by someone": never a box with nothing in it
  it('has the User row when the API says nothing else', async () => {
    const section = await sectionOf(held({ by: null, since: null }))
    expect(rows(section)).toEqual({ User: 'Someone' })
  })

  it('sits above the tabs, so it shows on both, and is boxed', async () => {
    const section = await sectionOf(held({ by: { id: 9, name: 'Alex Marsh' } }))
    const panel = await details()
    expect(section.compareDocumentPosition(within(panel).getByRole('tablist')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    await versionsOf(panel)
    expect(within(panel).getByRole('group', { name: 'Check-Out Info' })).toBe(section)
    expect(section.className).toContain('boxed')
    // jsdom draws no style, so the stylesheet is read: a border and the sidebar's shading, which every text colour of the
    // panel reaches AA on, in both themes (tokens.test.ts)
    const boxed = /\.boxed\s*\{([^}]*)\}/.exec(detailsCss)?.[1] ?? ''
    expect(boxed).toMatch(/border:\s*1px solid var\(--hd-line\)/)
    expect(boxed).toMatch(/border-radius:\s*var\(--hd-radius\)/)
    expect(boxed).toMatch(/background:\s*var\(--hd-sidebar\)/)
  })

  it('passes axe', async () => {
    await sectionOf(held({ device: { id: 'mac-1', ...onMac }, heldOn: onMac }))
    await expectNoAxeViolations(await details())
  })
})
