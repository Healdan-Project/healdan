// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Button, ComboBox, Dialog, DialogButtons, Icon, t, type ComboBoxSection } from '@healdan/ui'
import type { Grant } from './grants'
import { permissionsOf } from './levels'
import { typed, useDebounced } from './typing'
import styles from './Access.module.css'

/** A group or a person a search found */
export interface Found {
  id: number
  name: string
  /** A person's, said beside their name */
  username?: string
}

/**
 * A search for groups or for people by what's typed, which the app makes against its own route, passing `signal` on to
 * the request, so one nobody waits for any more (the text changed, the dialog closed) is called off
 */
export type Search = (q: string, signal?: AbortSignal) => Promise<Found[]>

export interface AddPersonOrGroupProps {
  /** Groups by name: the Admin app's `GET /v1/admin/groups`, the User app's `GET /v1/groups` */
  searchGroups: Search
  /** People who can sign in, by name or username (`GET /v1/users`) */
  searchPeople: Search
  /** The groups and people the rows hold already, which aren't offered again (`takenBy`) */
  exclude: { groups: ReadonlySet<number>; people: ReadonlySet<number> }
  /** Why one found can't be added, which greys it out and says so; undefined for one that can */
  disabledReason?: (found: Found & { kind: 'group' | 'person' }) => string | undefined
  /** One was picked: a new row, at Read Only */
  onAdd: (grant: Grant) => void
  onClose: () => void
  /** Where the answers are kept, so the app's own changes to groups and people can make them stale */
  queryKey?: readonly unknown[]
}

/**
 * Add Person or Group (Admin app spec 8.4, User app gaps spec 9.6): one search of both, as it is typed, through the two
 * searches the app gives it (spec 7.2: anything that can grow long is a search), each asked once the typing pauses. A
 * person's row is their own group, which LogicalDOC keeps for each person; a save names them by their id (P2-R15). The
 * new row starts at Read Only, the narrowest level, on a folder and a document alike.
 */
export function AddPersonOrGroup({ searchGroups, searchPeople, exclude, disabledReason, onAdd, onClose, queryKey = ['access-find'] }: AddPersonOrGroupProps) {
  const [text, setText] = useState('')
  const q = typed(text)
  const settled = useDebounced(q)
  const asked = { enabled: settled !== '', staleTime: 30_000, placeholderData: keepPreviousData }
  const groups = useQuery({ queryKey: [...queryKey, 'groups', settled], queryFn: ({ signal }) => searchGroups(settled, signal), ...asked })
  const people = useQuery({ queryKey: [...queryKey, 'people', settled], queryFn: ({ signal }) => searchPeople(settled, signal), ...asked })

  const foundGroups = q === '' ? [] : (groups.data ?? []).filter((group) => !exclude.groups.has(group.id))
  const foundPeople = q === '' ? [] : (people.data ?? []).filter((person) => !exclude.people.has(person.id))
  const why = (found: Found, kind: 'group' | 'person') => disabledReason?.({ ...found, kind })
  const sections: ComboBoxSection[] = [
    {
      id: 'groups',
      title: t('access.groups'),
      options: foundGroups.map((group) => {
        const reason = why(group, 'group')
        return { id: `g${group.id}`, textValue: group.name, icon: <Icon name="usersGroup" />, label: group.name, meta: reason, isDisabled: reason !== undefined }
      }),
    },
    {
      id: 'people',
      title: t('access.people'),
      options: foundPeople.map((person) => {
        const reason = why(person, 'person')
        return { id: `u${person.id}`, textValue: person.name, icon: <Icon name="user" />, label: person.name, meta: reason ?? person.username, isDisabled: reason !== undefined }
      }),
    },
  ].filter((section) => section.options.length > 0)

  function pick(id: string, close: () => void) {
    const group = foundGroups.find((one) => `g${one.id}` === id)
    const person = foundPeople.find((one) => `u${one.id}` === id)
    const permissions = permissionsOf('read-only', 'folder')
    if (group && why(group, 'group') === undefined) onAdd({ key: id, groupId: group.id, userId: null, person: false, name: group.name, owner: false, permissions })
    else if (person && why(person, 'person') === undefined) onAdd({ key: id, groupId: null, userId: person.id, person: true, name: person.name, owner: false, permissions })
    else return
    close()
  }

  return (
    <Dialog title={t('access.add')} isOpen onOpenChange={(open) => !open && onClose()}>
      {(close) => (
        <div className={styles.form}>
          <ComboBox
            aria-label={t('access.find')}
            placeholder={t('access.findPlaceholder')}
            value={text}
            onValueChange={setText}
            sections={sections}
            inputClassName={styles.search}
            onSelect={(id) => pick(id, close)}
            // Enter with nothing picked adds nothing: a row is a group or a person found
            onSubmit={() => {}}
          />
          <p className={styles.note}>{t('access.findHint')}</p>
          <DialogButtons>
            <Button onPress={close}>{t('common.cancel')}</Button>
          </DialogButtons>
        </div>
      )}
    </Dialog>
  )
}
