// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createCatalogue } from '@healdan/ui'
import { signinEnUS, signinPlurals } from './en-US'

const catalogue = createCatalogue(signinEnUS, signinPlurals)

/** The sign-in page's string for the key, or else the shared catalogue's, filled as @healdan/ui's t() fills it */
export const t = catalogue.t
