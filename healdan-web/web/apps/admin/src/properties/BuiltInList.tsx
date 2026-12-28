// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { PlainTable, TableBox } from '@healdan/ui'
import { t } from '../strings'
import styles from './Properties.module.css'

type A = adminComponents['schemas']

/**
 * Built In (spec 7.7): the profile's own properties, Client, Matter, Class, Subclass, Author, Typist, Comments, the old
 * document number and the email fields, read-only, each with a sentence on where its value comes from,
 * and those only emails have marked. Nothing here can
 * change one, so it has no control.
 */
export function BuiltInList({ page }: { page: A['PropertiesPage'] }) {
  return (
    <div>
      <p className={styles.about}>{t('admin.settings.properties.builtIn.about')}</p>
      <TableBox>
        <PlainTable className={styles.table} aria-label={t('admin.settings.properties.tab.builtIn')} wrap="never">
          <thead>
            <tr>
              <th scope="col">{t('admin.settings.properties.builtIn.name')}</th>
              <th scope="col">{t('admin.settings.properties.builtIn.source')}</th>
            </tr>
          </thead>
          <tbody>
            {page.builtIn.map((one) => (
              <tr key={one.name}>
                {/* A built-in name is short and fixed, so it keeps its own width and the sentence takes the rest */}
                <td>
                  {one.label}
                  {one.emailsOnly && <span className={styles.emailsOnly}> {t('admin.settings.properties.builtIn.emailsOnly')}</span>}
                </td>
                <td className={styles.wrap}>{t(`admin.settings.properties.builtIn.source.${one.source}`)}</td>
              </tr>
            ))}
          </tbody>
        </PlainTable>
      </TableBox>
    </div>
  )
}
