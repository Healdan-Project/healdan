// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { QueryClientProvider, type QueryClient } from '@tanstack/react-query'
import { ApiError, type Api } from '@healdan/api'
import { MessagesProvider, RouteError, ServicesProvider, type SignedOutState } from '@healdan/shell'
import { ToastRegion } from '@healdan/ui'
import type { Bridge } from './bridge'
import { SavePage } from './save/SavePage'
import { problemLookup } from './strings'

export interface AppProps {
  api: Api
  queryClient: QueryClient
  signedOut: SignedOutState
  /** The address's path, the browser's by default */
  path?: string
  /** The Save page's bridge, when main connected it before the first draw; else the page connects its own */
  bridge?: Bridge
}

/** The one address the helper opens; a trailing slash is the same page */
const SAVE = /^\/helper\/save\/?$/

/** Whether `path` is the Save page's address */
export const isSavePage = (path: string) => SAVE.test(path)

/** What an address no page has says: the shared catalogue's not-found problem */
const NOT_FOUND = new ApiError(404, 'not-found', '', null)

/**
 * The helper's pages. There is one route, /helper/save, so no router: the address picks the page once, as the helper
 * opens a window at one address and never moves it. Any other address is RouteError's not-found, whose Try Again loads
 * the address again.
 */
export function App({ api, queryClient, signedOut, path = window.location.pathname, bridge }: AppProps) {
  return (
    <ServicesProvider api={api} signedOut={signedOut}>
      <QueryClientProvider client={queryClient}>
        <MessagesProvider lookup={problemLookup}>
          {isSavePage(path) ? <SavePage bridge={bridge} /> : <RouteError error={NOT_FOUND} reset={() => window.location.reload()} />}
          {/* What a shared part says in passing, such as a star that couldn't be changed */}
          <ToastRegion />
        </MessagesProvider>
      </QueryClientProvider>
    </ServicesProvider>
  )
}
