// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link } from '@tanstack/react-router'
import { Breadcrumbs, type Crumb } from '@healdan/ui'
import { routes } from '../addresses'
import { t } from '../strings'

/** A page a crumb goes back to: one with no id in its address, as a list or a settings page */
type CrumbRoute = Exclude<(typeof routes)[keyof typeof routes], `${string}$${string}`>

/** A page's way back to its list, above its title, as 02-matters.html's B draws a matter's: the last crumb is the page */
export function Crumbs({ crumbs }: { crumbs: Crumb<CrumbRoute>[] }) {
  return <Breadcrumbs label={t('admin.crumbs.label')} crumbs={crumbs} link={(to, props) => <Link to={to} {...props} />} />
}
