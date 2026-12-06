// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ServerInfo } from '../server'
import styles from './Form.module.css'

/** A button per sign-in provider, in the order the server gives, each a link to `/api/signin/<id>` */
export function Providers({ providers }: { providers: ServerInfo['providers'] }) {
  return (
    <div className={styles.providers}>
      {providers.map((provider) => (
        <a key={provider.id} className={styles.provider} href={`/api/signin/${encodeURIComponent(provider.id)}`}>
          {provider.label}
        </a>
      ))}
    </div>
  )
}
