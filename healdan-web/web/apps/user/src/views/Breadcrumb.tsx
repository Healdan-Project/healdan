// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link } from '@tanstack/react-router'
import type { components } from '@healdan/api'
import { Breadcrumbs } from '@healdan/ui'

type S = components['schemas']

// Where a folder is: its client, then its matter as client.matter – name, then each folder down to this one (spec
// section 6.1). The Store isn't shown: people find matters, not Stores. Healdan has no page of a client's, so the client
// is text; the folder you're in is text too, marked as the current page.
export function Breadcrumb({ folder }: { folder: S['FolderView'] }) {
  const top = folder.path.findIndex((step) => step.kind === 'matter')
  const matter = folder.matter
  // A Store is in no matter, so it has no breadcrumb
  if (top < 0 || !matter) return null
  const crumbs = [
    { key: 'client', text: matter.client.name, to: undefined },
    ...folder.path.slice(top).map((step) => ({ key: String(step.id), text: step.kind === 'matter' ? matter.display : step.name, to: step.id })),
  ]
  return <Breadcrumbs kind="path" crumbs={crumbs} link={(id, props) => <Link to="/folders/$id" params={{ id: String(id) }} {...props} />} />
}
