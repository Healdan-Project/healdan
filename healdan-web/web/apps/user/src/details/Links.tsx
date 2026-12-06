// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useMemo, useRef, useState } from 'react'
import { Link } from '@tanstack/react-router'
import type { components } from '@healdan/api'
import { Icon, IconButton, plural, t, type StringKey } from '@healdan/ui'
import { fileIcon } from '../kindIcons'
import { useLinks } from '../queries'
import { ConfirmRemoveLink } from './ConfirmRemoveLink'
import { Section } from './Section'
import styles from './details.module.css'

type S = components['schemas']

/** What the other document is to this one, by the link's kind */
const KINDS = {
  attachment: 'links.kind.attachment',
  'attached-to': 'links.kind.attached-to',
  'copied-from': 'links.kind.copied-from',
  copy: 'links.kind.copy',
  linked: 'links.kind.linked',
} as const satisfies Record<S['LinkView']['kind'], StringKey>

/**
 * A document's links to other documents (user app gaps spec 6.3, decision D10), at the foot of the Properties tab: a
 * **Links (n)** section, drawn only when the document has a link the person can see, and nothing while they come or if
 * they can't be read. Each row is the other document's icon and name, which opens it, with its # and what it is to this
 * one under it, and Remove, which asks first, for someone who may remove them (`canRemove`: Write on the document).
 * Nobody links two documents here (D6): filing an email with its attachments and Copy To… make them.
 */
export function Links({ document }: { document: S['DocumentView'] }) {
  const links = useLinks(document.docNumber)
  // The link whose Remove was pressed, while its question is open; drawn apart from the list, which can go first
  const [removing, setRemoving] = useState<S['LinkView']>()
  // The row a removed link held, whose place the focus takes once the list has lost it, as its Remove went with it
  const focusAt = useRef<number>(undefined)
  const list = useRef<HTMLUListElement>(null)
  const items = useMemo(() => links.data?.items ?? [], [links.data])
  useEffect(() => {
    if (focusAt.current === undefined) return
    const names = list.current?.querySelectorAll<HTMLAnchorElement>('a')
    if (names && names.length > 0) names[Math.min(focusAt.current, names.length - 1)]?.focus()
    focusAt.current = undefined
  }, [items])

  return (
    <>
      {items.length > 0 && (
        <Section title={plural('links.title', links.data?.total ?? items.length)}>
          <ul ref={list} className={styles.links}>
            {items.map((link) => (
              <li key={link.id} className={styles.link}>
                <Icon {...fileIcon(link.document.name)} size={18} />
                <div className={styles.linkText}>
                  <Link to="/doc/$ref" params={{ ref: String(link.document.docNumber) }}>
                    {link.document.name}
                  </Link>
                  <span className={styles.linkMeta}>{t('links.meta', { n: link.document.docNumber, kind: t(KINDS[link.kind]) })}</span>
                </div>
                {links.data?.canRemove && (
                  <IconButton size="small" variant="quiet" icon="close" label={t('links.remove', { name: link.document.name })} onPress={() => setRemoving(link)} />
                )}
              </li>
            ))}
          </ul>
        </Section>
      )}
      {removing && (
        <ConfirmRemoveLink
          document={document}
          link={removing}
          onClose={(removed) => {
            if (removed) focusAt.current = items.findIndex((one) => one.id === removing.id)
            setRemoving(undefined)
          }}
        />
      )}
    </>
  )
}
