// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
// The machinery is packages/api's, which every app's fake API shares; the fixtures and default routes are this app's.
import { fakeApiOf, type FakeApi, type Routes } from '../../../../packages/api/src/test/fakeApi'

export { problem, type Call, type FakeApi, type Routes } from '../../../../packages/api/src/test/fakeApi'

type S = components['schemas']

// Fixtures: each is a whole schema object, so a field the API adds shows up here as a type error. The names are
// invented.

/** The person the helper handed its session over for, as GET /v1/me answers */
export const me: S['UserView'] = {
  id: 7,
  username: 'clerk',
  name: 'Robin Clerk',
  email: 'clerk@example.test',
  language: 'en',
  admin: false,
  hasPassword: true,
}

/** What GET /v1/server answers: a firm that says Matter */
export const serverInfo: S['ServerInfo'] = {
  product: 'Healdan',
  version: '9.3.2',
  apiVersion: 'v1',
  labels: { matter: 'Matter', matters: 'Matters' },
  signIn: ['password'],
  providers: [],
  passwordLabel: 'Sign In with a Password',
  secureAddress: 'https://healdan.example',
  forgotPassword: true,
  restartNeeded: false,
}

function defaultRoutes(): Routes {
  return {
    'GET /v1/server': serverInfo,
    'GET /v1/me': me,
  }
}

/** An Api answering the app's default routes, with a test's own over them */
export function fakeApi(over: Routes = {}, onSignedOut?: () => void): FakeApi {
  return fakeApiOf({ ...defaultRoutes(), ...over }, onSignedOut)
}
