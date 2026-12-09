// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, type adminComponents } from '@healdan/api'
import { formatDateTime } from '@healdan/ui'
import { TYPING_DELAY_MS } from '../pickers/typing'
import { expectNoAxeViolations } from '../test/axe'
import { auditPage, auditRow, jobFieldProblem, problem, signInAuthentik, signInEntra, signInLinked, signInProviderOf, signInRoutes, signInRow, signInScreen, type Routes } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

type A = adminComponents['schemas']
type Sent = { body?: unknown }

// axe runs once for each state drawn. jsdom draws no colours, so the two themes' colours aren't checked here: every colour
// is a token, which test/colours.test.ts checks on each surface of both themes, and the phase's browser spec runs axe in
// the light theme and the dark one.

const main = () => screen.getByRole('main')
const action = (name: string) => within(main()).queryByRole('button', { name })
const textbox = (name: string) => within(main()).getByRole('textbox', { name }) as HTMLInputElement
const secret = () => within(main()).getByLabelText(/^Client Secret/) as HTMLInputElement
const isDisabled = (element: HTMLElement) => element.getAttribute('disabled') !== null || element.closest('fieldset[disabled]') !== null
/** Long enough for the typing to pause and the answer to come */
const pause = () => act(() => new Promise((resolve) => setTimeout(resolve, TYPING_DELAY_MS + 100)))
const PASSWORD = 'Tq7-mapLe-29'

async function openProvider(path = '/sign-in/provider?id=authentik', routes: Routes = {}) {
  const rendered = await renderApp(path, { ...signInRoutes(), ...routes })
  await within(main()).findByRole('heading', { level: 1 })
  return rendered
}

/** PUT of a provider answered with the page as sent, and what was sent */
function saving(page: A['SignInProvider'] = signInAuthentik) {
  const sent: A['SignInProviderChange'][] = []
  const route = ({ body }: Sent) => {
    const change = body as A['SignInProviderChange']
    sent.push(change)
    return {
      ...page,
      label: change.label,
      enabled: change.enabled,
      issuer: change.issuer,
      clientId: change.clientId,
      hasSecret: page.hasSecret || (change.secret ?? '') !== '',
      identityClaim: change.identityClaim,
      usernameClaim: change.usernameClaim,
      emailClaim: change.emailClaim,
      groupsClaim: change.groupsClaim,
      linkByEmail: change.linkByEmail,
      groups: change.groups.map((row) => ({ ...row, groupName: 'Group', deleted: false })),
    } satisfies A['SignInProvider']
  }
  return { sent, route }
}

/** POST of a provider's enabled answered with the page, on or off as sent, and what was sent */
function turning(page: A['SignInProvider'] = signInAuthentik) {
  const sent: A['SignInProviderEnabled'][] = []
  const route = ({ body }: Sent) => {
    const change = body as A['SignInProviderEnabled']
    sent.push(change)
    return { ...page, enabled: change.enabled } satisfies A['SignInProvider']
  }
  return { sent, route }
}

afterEach(() => vi.unstubAllGlobals())

describe("A provider's page", () => {
  it('shows its words, status, actions and tabs, with the way back to Sign-In', async () => {
    const { view } = await openProvider()
    expect(within(main()).getByRole('heading', { level: 1, name: 'Sign In with Authentik' })).toBeTruthy()
    const crumbs = within(main()).getByRole('navigation', { name: 'Breadcrumb' })
    expect(within(crumbs).getByRole('link', { name: 'Sign-In' }).getAttribute('href')).toBe('/admin/sign-in')
    expect(crumbs.textContent).toContain('Authentik')
    expect(within(main()).getByText('On')).toBeTruthy()
    expect(action('Check')).toBeTruthy()
    expect(action('Turn Off')).toBeTruthy()
    expect(within(main()).getByText(`Last checked ${formatDateTime('2026-11-19T10:30:00Z')}: no problem found.`)).toBeTruthy()
    const tabs = within(main()).getByRole('tablist', { name: 'Sections' })
    expect(within(tabs).getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['Details', 'Group Map (3)', 'Linked People (3)', 'Activity'])
    await expectNoAxeViolations(view.container)
  })

  it('offers no Remove while people are linked, and says why', async () => {
    await openProvider()
    expect(action('Remove')).toBeNull()
    expect(within(main()).getByText('To remove it, unlink the 3 people linked to it first, under Linked People.')).toBeTruthy()
  })

  it("opens a provider whose id is a word no segment of the app's addresses may be, with the id only in the query", async () => {
    for (const id of ['login', 'info-x']) {
      const page = signInProviderOf(signInRow({ id, label: `Sign In with ${id}` }))
      const { router, view } = await renderApp('/sign-in', {
        ...signInRoutes(),
        'GET /v1/admin/sign-in': signInScreen({ providers: [signInRow({ id, label: `Sign In with ${id}` })] }),
        [`GET /v1/admin/sign-in/providers/${id}`]: page,
      })
      const link = await within(main()).findByRole('link', { name: `Sign In with ${id}` })
      expect(link.getAttribute('href')).toBe(`/admin/sign-in/provider?id=${id}`)
      await userEvent.click(link)
      expect(await within(main()).findByRole('heading', { level: 1, name: `Sign In with ${id}` })).toBeTruthy()
      expect(router.state.location.pathname.split('/')).not.toContain(id)
      expect(router.state.location.search).toEqual({ id })
      view.unmount()
    }
  })

  it('says an address with no id, or one that is no id, names no provider', async () => {
    for (const path of ['/sign-in/provider', '/sign-in/provider?id=Not%20An%20Id']) {
      const { view } = await renderApp(path, signInRoutes())
      expect(await within(main()).findByRole('heading', { level: 1, name: 'No Such Provider' })).toBeTruthy()
      view.unmount()
    }
  })

  it('says an address that names no provider has none', async () => {
    await renderApp('/sign-in/provider?id=nobody', signInRoutes())
    expect(await within(main()).findByRole('heading', { level: 1, name: 'No Such Provider' })).toBeTruthy()
    expect(within(main()).getByRole('link', { name: 'Back to Sign-In' }).getAttribute('href')).toBe('/admin/sign-in')
  })
})

describe("A provider's Details", () => {
  it("shows the secret only as set, and the identity claim and issuer locked with why while people are linked", async () => {
    const { view } = await openProvider()
    expect(textbox("Button's Words").value).toBe('Sign In with Authentik')
    expect(textbox('Client ID').value).toBe('healdan')
    expect(secret().value).toBe('')
    expect(secret().type).toBe('password')
    expect(main().textContent).toContain('Set. Leave empty to keep it.')
    expect(within(main()).queryByRole('textbox', { name: /^Issuer/ })).toBeNull()
    expect(within(main()).queryByRole('textbox', { name: /^Identity Claim/ })).toBeNull()
    const issuer = within(main()).getByRole('group', { name: 'Issuer' })
    expect(issuer.textContent).toContain('https://auth.ashcombe-reeve.example/application/o/healdan/')
    expect(issuer.textContent).toContain("Can't change while people are linked.")
    expect(within(main()).getByRole('group', { name: 'Identity Claim' }).textContent).toContain('sub')
    expect(textbox('Username Claim').value).toBe('preferred_username')
    const linkByEmail = within(main()).getByRole('checkbox', { name: 'Link to an Existing Account by Email' }) as HTMLInputElement
    expect(linkByEmail.checked).toBe(false)
    expect(main().textContent).toContain('Off: a new person gets a new account.')
    await expectNoAxeViolations(view.container)
  })

  it("says a secret that isn't set, lets the issuer and identity claim change with nobody linked, and says the redirect address is a guess", async () => {
    await openProvider('/sign-in/provider?id=entra')
    expect(main().textContent).toContain('Not set')
    expect(textbox('Issuer').value).toBe('')
    expect(textbox('Identity Claim').value).toBe('oid')
    const redirect = within(main()).getByRole('group', { name: 'Redirect Address' })
    expect(redirect.textContent).toContain('http://localhost:3000/api/signin/entra/callback')
    expect(redirect.textContent).toContain("Healdan has no public address set, so this address is a guess from this browser's address.")
  })

  it('copies the redirect address', async () => {
    const writeText = vi.fn(() => Promise.resolve())
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    await openProvider()
    const redirect = within(main()).getByRole('group', { name: 'Redirect Address' })
    expect(redirect.textContent).toContain('Give this to Authentik.')
    expect(redirect.textContent).not.toContain('guess')
    await userEvent.click(within(redirect).getByRole('button', { name: 'Copy the Redirect Address' }))
    expect(writeText).toHaveBeenCalledWith('https://dms.ashcombe-reeve.example/api/signin/authentik/callback')
    expect(await screen.findByText('Copied the redirect address.')).toBeTruthy()
  })

  it('says before Save what the server would refuse, and greys it', async () => {
    await openProvider('/sign-in/provider?id=entra')
    const save = () => action('Save')!
    expect(isDisabled(save())).toBe(true)
    await userEvent.type(textbox('Issuer'), 'ftp://login.example/realm')
    expect(main().textContent).toContain('The issuer address must start with https://.')
    // Nor plain http://, which this server doesn't take (httpAllowed false)
    await userEvent.clear(textbox('Issuer'))
    await userEvent.type(textbox('Issuer'), 'http://keycloak:8080/realms/healdan')
    expect(main().textContent).toContain('The issuer address must start with https://.')
    expect(main().textContent).toContain("The client ID can't be empty.")
    expect(main().textContent).toContain("The client secret can't be empty.")
    await userEvent.clear(textbox('Identity Claim'))
    await userEvent.type(textbox('Identity Claim'), 'email')
    expect(main().textContent).toContain("The identity claim can't be email: some providers let people change it")
    expect(isDisabled(save())).toBe(true)
  })

  it("takes a plain http:// issuer where the server says it does, as a test stack's sign-in overlay has it", async () => {
    const page: A['SignInProvider'] = { ...signInEntra, httpAllowed: true }
    const put = saving(page)
    await openProvider('/sign-in/provider?id=entra', { 'GET /v1/admin/sign-in/providers/entra': page, 'PUT /v1/admin/sign-in/providers/entra': put.route })
    await userEvent.type(textbox('Issuer'), 'http://keycloak:8080/realms/healdan')
    await userEvent.type(textbox('Client ID'), 'healdan')
    await userEvent.type(secret(), 'smoke-client-secret')
    expect(main().textContent).not.toContain('The issuer address must start with https://.')
    expect(isDisabled(action('Save')!)).toBe(false)
    await userEvent.click(action('Save')!)
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]?.issuer).toBe('http://keycloak:8080/realms/healdan')
  })

  it('saves the whole page, the secret only as typed, then reads the page and the list again', async () => {
    const put = saving()
    const { api } = await openProvider('/sign-in/provider?id=authentik', { 'PUT /v1/admin/sign-in/providers/authentik': put.route })
    await userEvent.clear(textbox('Client ID'))
    await userEvent.type(textbox('Client ID'), 'healdan-dms')
    await userEvent.type(secret(), 'n3w-s3cret')
    const pageReads = api.callsTo('GET /v1/admin/sign-in/providers/authentik').length
    await userEvent.click(action('Save')!)
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]).toEqual({
      label: 'Sign In with Authentik',
      enabled: true,
      issuer: 'https://auth.ashcombe-reeve.example/application/o/healdan/',
      clientId: 'healdan-dms',
      secret: 'n3w-s3cret',
      identityClaim: 'sub',
      usernameClaim: 'preferred_username',
      emailClaim: 'email',
      groupsClaim: 'groups',
      linkByEmail: false,
      // The deleted group's row goes at the save
      groups: [
        { value: 'dms-partners', groupId: 3 },
        { value: 'dms-fee-earners', groupId: 8 },
      ],
    })
    expect(await screen.findByText('Saved Sign In with Authentik.')).toBeTruthy()
    await waitFor(() => expect(secret().value).toBe(''))
    await waitFor(() => expect(api.callsTo('GET /v1/admin/sign-in/providers/authentik').length).toBeGreaterThan(pageReads))
    // Nothing the app asks for again carries the secret
    expect(JSON.stringify(api.calls.filter((call) => call.method === 'GET'))).not.toContain('n3w-s3cret')
  })

  it('saves with Enter in a field, as a form does, and not while Save is greyed', async () => {
    const put = saving()
    await openProvider('/sign-in/provider?id=authentik', { 'PUT /v1/admin/sign-in/providers/authentik': put.route })
    await userEvent.type(textbox('Client ID'), '{Enter}')
    expect(put.sent).toHaveLength(0)
    await userEvent.type(textbox('Client ID'), '-dms{Enter}')
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]!.clientId).toBe('healdan-dms')
  })

  it("says the server's refusal before Save, and a field's beside it", async () => {
    const { unmount } = (await openProvider('/sign-in/provider?id=authentik', { 'PUT /v1/admin/sign-in/providers/authentik': problem(409, 'refused', 'The client id is not what Authentik expects.') })).view
    await userEvent.type(textbox('Client ID'), '2')
    await userEvent.click(action('Save')!)
    expect((await within(main()).findByRole('alert')).textContent).toBe('The client id is not what Authentik expects.')
    unmount()

    await openProvider('/sign-in/provider?id=authentik', { 'PUT /v1/admin/sign-in/providers/authentik': jobFieldProblem('clientId', 'required') })
    await userEvent.type(textbox('Client ID'), '2')
    await userEvent.click(action('Save')!)
    expect(await within(main()).findByText('This needs a value.')).toBeTruthy()
  })

  it("asks whether to make a new secret key when the server's is missing, and a yes saves again with newKey", async () => {
    const put = saving()
    let first = true
    const { view } = await openProvider('/sign-in/provider?id=authentik', {
      'PUT /v1/admin/sign-in/providers/authentik': (request: Sent) => {
        if (first) {
          first = false
          const sentence = "Healdan's secret key file is missing, and 2 stored values are sealed with it."
          return new ApiError(409, 'secret-key-missing', sentence, { status: 409, code: 'secret-key-missing', detail: sentence, sealed: 2 })
        }
        return put.route(request)
      },
    })
    await userEvent.type(secret(), 'n3w-s3cret')
    await userEvent.click(action('Save')!)
    const question = await screen.findByRole('alertdialog', { name: 'Make a New Secret Key?' })
    expect(question.textContent).toContain("Healdan's secret key file is missing, and 2 stored values are sealed with it.")
    expect(question.textContent).toContain("A new key keeps the client secret you typed, and the 2 values sealed with the missing one can't be opened again")
    expect(question.textContent).toContain('If it went missing by mistake, restore it from a backup and save again: nothing needs restarting, and nothing is lost.')
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(within(question).getByRole('button', { name: 'Make a New Key' }))
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]).toMatchObject({ secret: 'n3w-s3cret', newKey: true })
  })

  it('asks before the page is left with a change unsaved', async () => {
    const { router } = await openProvider()
    await userEvent.type(textbox('Client ID'), '2')
    await userEvent.click(within(main()).getByRole('link', { name: 'Sign-In' }))
    const question = await screen.findByRole('alertdialog', { name: 'Leave the Changes to Sign In with Authentik?' })
    await userEvent.click(within(question).getByRole('button', { name: 'Cancel' }))
    expect(router.state.location.pathname).toBe('/sign-in/provider')
    expect(router.state.location.search).toEqual({ id: 'authentik' })
    // A tab is no other page, and the change stays
    await userEvent.click(within(main()).getByRole('tab', { name: 'Group Map (3)' }))
    expect(screen.queryByRole('alertdialog')).toBeNull()
    await userEvent.click(within(main()).getByRole('tab', { name: 'Details' }))
    expect(textbox('Client ID').value).toBe('healdan2')
    await userEvent.click(action('Discard Changes')!)
    expect(textbox('Client ID').value).toBe('healdan')
  })
})

describe("A provider's actions", () => {
  it('greys Check, Turn On and Turn Off while a change is unsaved, and says why', async () => {
    await openProvider()
    await userEvent.type(textbox('Client ID'), '2')
    expect(isDisabled(action('Check')!)).toBe(true)
    expect(isDisabled(action('Turn Off')!)).toBe(true)
    expect(main().textContent).toContain('Save or discard the changes first: Check, Turn On and Turn Off use the saved settings.')
  })

  it('shows what Check found: that it answered, or each problem', async () => {
    let found: A['SignInCheck'] = { ok: true, problems: [], checked: '2026-11-19T11:00:00Z' }
    const { view } = await openProvider('/sign-in/provider?id=authentik', { 'POST /v1/admin/sign-in/providers/authentik/check': () => found })
    await userEvent.click(action('Check')!)
    expect(await within(main()).findByText(`Checked at ${formatDateTime('2026-11-19T11:00:00Z')}. Authentik answered, and Check found no problem.`)).toBeTruthy()
    found = { ok: false, problems: ["Authentik didn't accept the client secret.", 'Authentik offers no groups claim.'], checked: '2026-11-19T11:01:00Z' }
    await userEvent.click(action('Check')!)
    expect(await within(main()).findByText(`Checked at ${formatDateTime('2026-11-19T11:01:00Z')}. Check found 2 problems:`)).toBeTruthy()
    expect(within(main()).getByText("Authentik didn't accept the client secret.")).toBeTruthy()
    expect(within(main()).getByText('Authentik offers no groups claim.')).toBeTruthy()
    await expectNoAxeViolations(view.container)
  })

  it('asks before Turn Off with people linked, saying nobody is unlinked, and sends only that it is off', async () => {
    const turned = turning()
    const { api } = await openProvider('/sign-in/provider?id=authentik', { 'POST /v1/admin/sign-in/providers/authentik/enabled': turned.route })
    await userEvent.click(action('Turn Off')!)
    const question = await screen.findByRole('alertdialog', { name: 'Turn Off Authentik?' })
    expect(question.textContent).toContain("The 3 people linked to it can't sign in through it until it's on again.")
    expect(question.textContent).toContain('Nobody is unlinked')
    await userEvent.click(within(question).getByRole('button', { name: 'Turn Off' }))
    await waitFor(() => expect(turned.sent).toHaveLength(1))
    expect(turned.sent[0]).toEqual({ enabled: false })
    // Nothing else of the page is sent again
    expect(api.callsTo('PUT /v1/admin/sign-in/providers/authentik')).toHaveLength(0)
    expect(await screen.findByText('Authentik is off.')).toBeTruthy()
  })

  it('turns off without asking with nobody linked, and turns on', async () => {
    let quiet: A['SignInProvider'] = { ...signInAuthentik, linked: 0 }
    const turned = turning(quiet)
    await openProvider('/sign-in/provider?id=authentik', {
      'GET /v1/admin/sign-in/providers/authentik': () => quiet,
      'POST /v1/admin/sign-in/providers/authentik/enabled': (request: Sent) => (quiet = turned.route(request)),
    })
    await userEvent.click(action('Turn Off')!)
    await waitFor(() => expect(turned.sent).toHaveLength(1))
    expect(screen.queryByRole('alertdialog', { name: /^Turn Off/ })).toBeNull()
    expect(turned.sent[0]).toEqual({ enabled: false })
    // Its answer is the page, now off, which offers Turn On, asking nothing
    await userEvent.click(await within(main()).findByRole('button', { name: 'Turn On' }))
    await waitFor(() => expect(turned.sent).toHaveLength(2))
    expect(turned.sent[1]).toEqual({ enabled: true })
    expect(await screen.findByText('Authentik is on.')).toBeTruthy()
  })

  it("says a refused Turn On in the rule's words", async () => {
    await openProvider('/sign-in/provider?id=entra', { 'POST /v1/admin/sign-in/providers/entra/enabled': problem(409, 'refused', 'The issuer address must start with https://.') })
    await userEvent.click(action('Turn On')!)
    expect((await within(main()).findByRole('alert')).textContent).toBe('The issuer address must start with https://.')
  })

  it('asks before Remove with nobody linked, then goes back to the list', async () => {
    let removed = 0
    const { router } = await openProvider('/sign-in/provider?id=entra', { 'DELETE /v1/admin/sign-in/providers/entra': () => void (removed += 1) })
    expect(action('Turn On')).toBeTruthy()
    await userEvent.click(action('Remove')!)
    const question = await screen.findByRole('alertdialog', { name: 'Remove Microsoft?' })
    expect(question.textContent).toContain('Its settings, its last Check and its group map go, and its button leaves the sign-in page.')
    await userEvent.click(within(question).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/sign-in'))
    expect(removed).toBe(1)
    expect(await screen.findByText('Removed Microsoft.')).toBeTruthy()
  })
})

describe("A provider's Group Map", () => {
  async function openMap(routes: Routes = {}) {
    const rendered = await openProvider('/sign-in/provider?id=authentik&tab=groups', routes)
    await within(main()).findByRole('button', { name: 'Add a Row' })
    return rendered
  }

  it('says the two rules, and a deleted group\'s row', async () => {
    const { view } = await openMap()
    expect(main().textContent).toContain("Someone in none of these Authentik groups can't sign in.")
    expect(main().textContent).toContain('At each sign-in a person joins the Healdan groups they qualify for and leaves the other mapped ones.')
    const third = within(main()).getByRole('group', { name: 'Row 3' })
    expect(third.textContent).toContain('Support Staff, deleted: this row goes at the next save.')
    expect((within(within(main()).getByRole('group', { name: 'Row 1' })).getByRole('textbox', { name: 'Provider Group' }) as HTMLInputElement).value).toBe('dms-partners')
    await expectNoAxeViolations(view.container)
  })

  it('adds a row whose Healdan group is found by a search, and saves the map with the page', async () => {
    const put = saving()
    const { api } = await openMap({ 'PUT /v1/admin/sign-in/providers/authentik': put.route })
    await userEvent.click(within(main()).getByRole('button', { name: 'Add a Row' }))
    const row = within(main()).getByRole('group', { name: 'Row 4' })
    expect(main().textContent).toContain('Row 4 of the group map needs the provider group.')
    await userEvent.type(within(row).getByRole('textbox', { name: 'Provider Group' }), 'dms-trainees')
    expect(main().textContent).toContain('Row 4 of the group map needs a Healdan group.')
    await userEvent.type(within(row).getByRole('combobox', { name: 'Healdan Group' }), 'trai')
    await pause()
    await userEvent.click(await screen.findByRole('option', { name: /Trainees/ }))
    expect(api.callsTo('GET /v1/admin/groups').some((call) => call.query?.q === 'trai')).toBe(true)
    await userEvent.click(within(main()).getByRole('button', { name: 'Remove Row 1' }))
    await userEvent.click(action('Save')!)
    await waitFor(() => expect(put.sent).toHaveLength(1))
    expect(put.sent[0]!.groups).toEqual([
      { value: 'dms-fee-earners', groupId: 8 },
      { value: 'dms-trainees', groupId: 4 },
    ])
  })
})

describe("A provider's Linked People", () => {
  async function openPeople(routes: Routes = {}) {
    const rendered = await openProvider('/sign-in/provider?id=authentik&tab=people', routes)
    await within(main()).findByRole('grid', { name: 'People Linked to Authentik' })
    await within(main()).findByRole('rowheader', { name: /Helen Ashcombe/ })
    return rendered
  }
  const grid = () => within(main()).getByRole('grid', { name: 'People Linked to Authentik' })
  const cellsOf = (row: HTMLElement) => Array.from(row.querySelectorAll('[role="rowheader"], [role="gridcell"]'), (cell) => cell.textContent)

  it('lists each, by username, with how and when they were linked and their last sign-in, their name opening their page', async () => {
    const { api, view } = await openPeople()
    expect(within(grid()).getAllByRole('columnheader').map((one) => one.textContent)).toEqual(['Name', 'Username', 'Linked By', 'Linked', 'Last Sign-In', 'Actions'])
    const rows = within(grid()).getAllByRole('row').slice(1)
    expect(rows.map((row) => cellsOf(row).slice(0, 5))).toEqual([
      ['Chris Doyle', 'cdoyle', 'New Account', formatDateTime('2026-10-14T08:55:00Z'), 'Never'],
      ['Helen Ashcombe', 'helen', 'Email', formatDateTime('2026-10-02T09:02:00Z'), formatDateTime('2026-11-19T08:30:00Z')],
      ['Tom Reeve', 'tom', 'Email', formatDateTime('2026-10-02T08:47:00Z'), formatDateTime('2026-11-18T17:05:00Z')],
    ])
    expect(within(grid()).getByRole('link', { name: 'Helen Ashcombe' }).getAttribute('href')).toBe('/admin/users/5')
    expect(api.callsTo('GET /v1/admin/sign-in/providers/authentik/linked').at(-1)?.query).toEqual({ offset: 0, limit: 100 })
    expect(main().textContent).toContain("Unlinking turns the account into a password account with a temporary password, emailed to the person, and signs their devices out.")
    await expectNoAxeViolations(view.container)
  })

  it('filters by name or username on the server', async () => {
    const { api } = await openPeople()
    await userEvent.type(textbox('Filter by Name or Username'), 'reeve')
    await pause()
    await waitFor(() => expect(api.callsTo('GET /v1/admin/sign-in/providers/authentik/linked').at(-1)?.query).toEqual({ q: 'reeve', offset: 0, limit: 100 }))
    await waitFor(() => expect(within(grid()).getAllByRole('row').slice(1).map((row) => cellsOf(row)[0])).toEqual(['Tom Reeve']))
  })

  it("asks before Unlink, naming the person and what happens, then shows a temporary password that wasn't emailed once", async () => {
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText: () => Promise.resolve() } })
    let unlinked = 0
    const { view } = await openPeople({
      'POST /v1/admin/users/5/unlink': () => {
        unlinked += 1
        return { userId: 5, username: 'helen', name: 'Helen Ashcombe', temporaryPassword: PASSWORD } satisfies A['UnlinkedPerson']
      },
    })
    await userEvent.click(within(grid()).getByRole('button', { name: 'Unlink Helen Ashcombe…' }))
    const question = await screen.findByRole('alertdialog', { name: 'Unlink Helen Ashcombe from Authentik?' })
    expect(question.textContent).toContain('Helen Ashcombe will sign in with a password from now on.')
    expect(question.textContent).toContain('Healdan emails a temporary password to their email address, signs out the devices they use and removes their API keys. Their documents and groups stay as they are.')
    await expectNoAxeViolations(view.baseElement)
    await userEvent.click(within(question).getByRole('button', { name: 'Unlink' }))
    const shown = await screen.findByRole('dialog', { name: 'Helen Ashcombe Is Unlinked' })
    expect(unlinked).toBe(1)
    expect(within(shown).getByRole('group', { name: 'Temporary Password' }).textContent).toBe(PASSWORD)
    expect(shown.textContent).toContain("The temporary password couldn't be emailed, so give it to Helen Ashcombe yourself.")
    await userEvent.keyboard('{Escape}')
    expect(screen.getByRole('dialog', { name: 'Helen Ashcombe Is Unlinked' })).toBeTruthy()
    await userEvent.click(within(shown).getByRole('button', { name: 'Done' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(document.body.textContent).not.toContain(PASSWORD)
  })

  it('says when the temporary password was emailed', async () => {
    await openPeople({ 'POST /v1/admin/users/6/unlink': { userId: 6, username: 'tom', name: 'Tom Reeve', temporaryPassword: null } satisfies A['UnlinkedPerson'] })
    await userEvent.click(within(grid()).getByRole('button', { name: 'Unlink Tom Reeve…' }))
    await userEvent.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Unlink' }))
    expect(await screen.findByText('Unlinked Tom Reeve. Their temporary password was emailed to them.')).toBeTruthy()
    await waitFor(() => expect(screen.queryByRole('alertdialog', { name: /^Unlink Tom Reeve from/ })).toBeNull())
  })

  it('asks before Unlink Everyone, saying how many, then lists those whose password had to be shown', async () => {
    let sent = 0
    await openPeople({
      'POST /v1/admin/sign-in/providers/authentik/unlink-all': () => {
        sent += 1
        return {
          unlinked: signInLinked.map((person) => ({ userId: person.userId, username: person.username, name: person.name, temporaryPassword: person.username === 'cdoyle' ? PASSWORD : null })),
        } satisfies A['UnlinkedEveryone']
      },
    })
    await userEvent.click(within(main()).getByRole('button', { name: 'Unlink Everyone…' }))
    const question = await screen.findByRole('alertdialog', { name: 'Unlink Everyone from Authentik?' })
    expect(question.textContent).toContain('3 people will sign in with a password from now on.')
    await userEvent.click(within(question).getByRole('button', { name: 'Unlink Everyone' }))
    const shown = await screen.findByRole('dialog', { name: 'Unlinked from Authentik' })
    expect(sent).toBe(1)
    expect(shown.textContent).toContain("1 temporary password couldn't be emailed")
    expect(shown.textContent).toContain('Chris Doyle')
    expect(within(shown).getByRole('group', { name: 'Temporary Password of Chris Doyle' }).textContent).toBe(PASSWORD)
    expect(shown.textContent).toContain('The other 2 were emailed theirs.')
    await userEvent.click(within(shown).getByRole('button', { name: 'Done' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })
})

describe("A provider's Activity", () => {
  it("lists the provider's Administration events, through the Activity tab's list, by the provider's id", async () => {
    const { api, view } = await openProvider('/sign-in/provider?id=authentik&tab=activity', {
      'GET /v1/admin/audit': ({ query }: { query?: Record<string, unknown> }) =>
        query?.provider === 'authentik'
          ? auditPage([auditRow({ id: 'a50', kind: 'administration', event: 'sign-in-provider.checked', what: 'Checked a sign-in provider', detail: 'authentik', docNumber: null, folderId: null })])
          : auditPage([]),
    })
    expect(await within(main()).findByText('Checked a sign-in provider')).toBeTruthy()
    const asked = api.callsTo('GET /v1/admin/audit')
    expect(asked.length).toBeGreaterThan(0)
    expect(asked.every((call) => call.query?.provider === 'authentik' && call.query?.userId === undefined)).toBe(true)
    await expectNoAxeViolations(view.container)
  })
})

describe("A new provider's page", () => {
  const fresh: A['SignInProvider'] = {
    ...signInEntra,
    id: 'okta',
    preset: 'other',
    label: 'Sign In',
    identityClaim: 'sub',
    linkByEmail: false,
    redirect: 'https://dms.example/api/signin/okta/callback',
    redirectGuessed: false,
  }

  it('starts from the kind, offers only Details and Group Map, and saves it with its kind, then becomes its page', async () => {
    const put = saving(fresh)
    let stored = false
    const { api, router } = await openProvider('/sign-in/provider?id=okta&new=other', {
      'POST /v1/admin/sign-in/providers': fresh,
      'PUT /v1/admin/sign-in/providers/okta': (request: Sent) => {
        stored = true
        return put.route(request)
      },
      'GET /v1/admin/sign-in/providers/okta': () => (stored ? { ...fresh, clientId: 'dms', hasSecret: true, issuer: 'https://login.okta.example' } : problem(404, 'not-found')),
    })
    expect(within(main()).getByText('Not Saved Yet')).toBeTruthy()
    expect(action('Check')).toBeNull()
    expect(action('Remove')).toBeNull()
    expect(within(within(main()).getByRole('tablist')).getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['Details', 'Group Map (0)'])
    expect(api.callsTo('POST /v1/admin/sign-in/providers')[0]?.body).toEqual({ id: 'okta', preset: 'other' })
    await userEvent.type(textbox('Issuer'), 'https://login.okta.example')
    await userEvent.type(textbox('Client ID'), 'dms')
    await userEvent.type(secret(), 's3cret')
    await userEvent.click(action('Save')!)
    await waitFor(() => expect(put.sent).toHaveLength(1))
    // Its first save says it adds the provider, so it can't change one added meanwhile under the id
    expect(put.sent[0]).toMatchObject({ preset: 'other', enabled: false, issuer: 'https://login.okta.example', clientId: 'dms', secret: 's3cret', adding: true })
    expect(await screen.findByText("Added Sign In. It's off until you turn it on.")).toBeTruthy()
    await waitFor(() => expect(router.state.location.search).toEqual({ id: 'okta' }))
    expect(router.state.location.pathname).toBe('/sign-in/provider')
    expect(await within(main()).findByText('Off')).toBeTruthy()
    expect(action('Turn On')).toBeTruthy()
  })

  it("says, as Add Provider says it, when its first save finds the id taken since", async () => {
    await openProvider('/sign-in/provider?id=okta&new=other', {
      'POST /v1/admin/sign-in/providers': fresh,
      'PUT /v1/admin/sign-in/providers/okta': jobFieldProblem('id', 'id-taken'),
    })
    await userEvent.type(textbox('Issuer'), 'https://login.okta.example')
    await userEvent.type(textbox('Client ID'), 'dms')
    await userEvent.type(secret(), 's3cret')
    await userEvent.click(action('Save')!)
    expect(await within(main()).findByText('A provider has this ID already. Choose another.')).toBeTruthy()
    expect(within(main()).queryByText('Some details need fixing.')).toBeNull()
  })

  it('says when the id has been taken since, with the way back', async () => {
    await renderApp('/sign-in/provider?id=entra&new=entra', { ...signInRoutes(), 'POST /v1/admin/sign-in/providers': jobFieldProblem('id', 'id-taken') })
    expect(await within(main()).findByText('A provider has this ID already. Choose another.')).toBeTruthy()
    expect(within(main()).getByRole('link', { name: 'Back to Sign-In' })).toBeTruthy()
  })
})
