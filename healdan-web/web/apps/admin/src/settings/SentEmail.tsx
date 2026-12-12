// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link } from '@tanstack/react-router'
import { useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { Button, Dialog, DialogButtons, GroupChip } from '@healdan/ui'
import { routes } from '../addresses'
import { Problems } from '../forms/Problems'
import { FolderChoice } from '../index/ReindexChoices'
import { useMatterChoices, type MatterChoice } from '../index/reindexQueries'
import { matterLabel } from '../pickers/MatterPicker'
import { t } from '../strings'
import { useFolderAccess, useWorkspaceTree } from '../workspace/queries'
import { placed } from '../workspace/tree'
import formStyles from '../forms/Form.module.css'
import type { EmailPage } from './queries'
import { SettingRow, SettingSelect, SettingsSection } from './SettingRow'
import type { SettingsForm } from './SettingsPage'
import styles from './Settings.module.css'

type A = adminComponents['schemas']

export const FOLDERINGS: readonly A['SentFoldering'][] = ['none', 'year', 'month', 'day']

/** A folder picked here and not saved yet: what the page shows for it, and its matter, for the dialog to open on */
export interface ChosenFolder {
  id: number
  label: string
  matter: MatterChoice
}

/** The stored folder's matter, as the folder choice takes one */
function choiceOf(matter: A['SentEmailMatter']): MatterChoice {
  return { id: matter.id, number: matter.number, name: matter.name, client: matter.client, documents: null, folderId: matter.folderId }
}

/** The stored folder as the page names it: its matter and the folders down to it, or what became of it */
export function storedLabel(folder: A['SentEmailFolder']): string {
  if (folder.state === 'missing') return t('admin.settings.email.sentGone')
  if (folder.state === 'deleted') return t('admin.settings.email.sentInTrash', { name: folder.name })
  const path = folder.path || folder.name
  return folder.matter === null ? path : `${matterLabel(folder.matter)} › ${path}`
}

/** Why no copy is kept in the stored folder, said above the rows; none while copies are kept there */
function stateWarning(folder: A['SentEmailFolder']): string | undefined {
  switch (folder.state) {
    case 'deleted':
      return t('admin.settings.email.sentDeleted', { name: folder.name })
    case 'missing':
      return t('admin.settings.email.sentMissing')
    case 'misplaced':
      return t('admin.settings.email.sentMisplaced', { name: folder.name })
    default:
      return undefined
  }
}

/**
 * Copies of Sent Email (issue #373): the folder a copy of each email Healdan sends is kept in, as a document, with
 * Choose… and Stop Keeping; the subfolders they're filed into; and who can open them, as stored, or for a folder picked
 * here, read from its permissions before Save. A folder picked here changes only the page's draft, which Save sends. Why
 * no copy is kept in the stored folder (in the Trash, gone, or no longer inside a matter) is said above the rows while the
 * page still names it.
 */
export function SentEmailSection({ values, stored, change, error }: Pick<SettingsForm<EmailPage>, 'values' | 'stored' | 'change' | 'error'>) {
  // The folders picked here, by id, so a pick shows by its name until it's saved
  const [chosen, setChosen] = useState<ChosenFolder>()
  const [choosing, setChoosing] = useState(false)
  const folderId = values.sentFolderId
  const asStored = folderId !== null && folderId === stored.sentFolderId ? stored.sentFolder : null
  const picked = folderId !== null && chosen?.id === folderId ? chosen : undefined
  const label = folderId === null ? t('admin.settings.email.sentNone') : asStored !== null ? storedLabel(asStored) : (picked?.label ?? t('admin.settings.email.sentUnnamed'))
  const warning = asStored !== null ? stateWarning(asStored) : undefined
  // The dialog opens on the matter of the folder the page names, when it's known
  const openOn = picked?.matter ?? (asStored?.matter ? choiceOf(asStored.matter) : null)

  return (
    <SettingsSection title={t('admin.settings.email.sentSection')}>
      {warning !== undefined && <Problems problems={[warning]} />}
      <SettingRow label={t('admin.settings.email.sentFolder')} error={error('sentFolderId')} group>
        {(control) => (
          <div role="group" aria-labelledby={control.labelId} aria-describedby={control.describedBy} className={styles.shown}>
            <span data-sent-folder>{label}</span>
            <Button onPress={() => setChoosing(true)}>{t('admin.settings.email.sentChoose')}</Button>
            {folderId !== null && <Button onPress={() => change({ sentFolderId: null })}>{t('admin.settings.email.sentStop')}</Button>}
          </div>
        )}
      </SettingRow>
      {folderId !== null && (
        <>
          <SettingRow label={t('admin.settings.email.sentFoldering')} hint={t(`admin.settings.email.sentFolderingHint.${values.sentFoldering}`)} error={error('sentFoldering')}>
            {(control) => (
              <SettingSelect
                control={control}
                value={values.sentFoldering}
                onChange={(next) => change({ sentFoldering: FOLDERINGS.find((one) => one === next) ?? values.sentFoldering })}
                options={FOLDERINGS.map((one) => ({ value: one, label: t(`admin.settings.email.sentFoldering.${one}`) }))}
              />
            )}
          </SettingRow>
          {(asStored === null || asStored.state === 'ready') && (
            <SettingRow label={t('admin.settings.email.sentReaders')} group>
              {(control) => (
                <div role="group" aria-labelledby={control.labelId} className={styles.control}>
                  {asStored === null ? (
                    // A folder picked and not saved yet: who can open it is said before Save sends copies there
                    <PickedReaders folderId={folderId} />
                  ) : (
                    <>
                      {asStored.matter === null ? (
                        // The server reads who can open a folder only below a matter that has its record
                        <span className={styles.hint}>{t('admin.settings.email.sentReadersUnread')}</span>
                      ) : (
                        <ReaderChips readers={asStored.readers} />
                      )}
                      {asStored.matter !== null && (
                        <Link to={routes.matter} params={{ id: String(asStored.matter.id) }} search={{ tab: 'workspace' }} className={styles.link}>
                          {t('admin.settings.email.sentReadersChange')}
                        </Link>
                      )}
                    </>
                  )}
                </div>
              )}
            </SettingRow>
          )}
        </>
      )}
      <p className={`${styles.note} ${styles.sectionNote}`}>{t('admin.settings.email.sentNote')}</p>
      {choosing && (
        <SentFolderDialog
          matter={openOn}
          folderId={folderId ?? undefined}
          onChoose={(folder) => {
            setChosen(folder)
            change({ sentFolderId: folder.id })
          }}
          onClose={() => setChoosing(false)}
        />
      )}
    </SettingsSection>
  )
}

/** Who can open the copies, groups first, as the server lists them; keyed by place, as two people can share a name */
function ReaderChips({ readers }: { readers: readonly A['SentEmailReader'][] }) {
  if (readers.length === 0) return <span>{t('admin.settings.email.sentReadersNone')}</span>
  return (
    <ul className={styles.chips}>
      {readers.map((reader, index) => (
        <li key={index}>
          <GroupChip name={reader.name} />
        </li>
      ))}
    </ul>
  )
}

/** Who can open copies in a folder picked and not saved yet: those its permissions give Read, as the server reads them */
function PickedReaders({ folderId }: { folderId: number }) {
  const access = useFolderAccess(folderId)
  if (access.data === undefined)
    return <span className={styles.hint}>{t(access.isError ? 'admin.settings.email.sentReadersUnread' : 'admin.settings.email.sentReadersReading')}</span>
  return <ReaderChips readers={access.data.rows.filter((row) => row.permissions.includes('read')).map((row) => ({ name: row.name, person: row.person }))} />
}

export interface SentFolderDialogProps {
  /** The matter to open on, that of the folder the page names, or none to start from the search */
  matter: MatterChoice | null
  /** The folder the page names, chosen while it's in that matter's tree */
  folderId: number | undefined
  onChoose: (folder: ChosenFolder) => void
  onClose: () => void
}

/**
 * Choose a Folder for Sent Email: a matter found first, then one of its folders, as Reindex's Folder choice finds them
 * (the matter's own folder and search folders left out, as copies can't be filed there). Choose This Folder hands the
 * folder to the page, which keeps it until Save; nothing is sent from here.
 */
export function SentFolderDialog({ matter: opening, folderId: openingFolder, onChoose, onClose }: SentFolderDialogProps) {
  const choices = useMatterChoices()
  // The matter picked here, else the one the page's folder is in: undefined while nothing is picked here
  const [pickedMatter, setPickedMatter] = useState<MatterChoice | null>()
  const matter = pickedMatter !== undefined ? pickedMatter : opening
  const [pickedFolder, setPickedFolder] = useState<number>()
  const tree = useWorkspaceTree(matter?.folderId)
  const wanted = pickedFolder ?? (pickedMatter === undefined ? openingFolder : undefined)
  // The folder, while it's one of the matter's below its own
  const found = wanted !== undefined && tree.data !== undefined ? placed(tree.data).find((one) => one.node.id === wanted && one.node.kind === 'folder' && one.node.id !== tree.data!.id) : undefined

  return (
    <Dialog title={t('admin.settings.email.sentDialogTitle')} size="wide" isOpen onOpenChange={(open) => !open && onClose()}>
      {(close) => (
        <div className={formStyles.form}>
          <FolderChoice
            finder={{ initial: choices.initial, search: choices.search, onPick: (picked) => setPickedMatter(picked) }}
            matter={matter}
            onClearMatter={() => {
              setPickedMatter(null)
              setPickedFolder(undefined)
            }}
            tree={tree}
            folderId={found?.node.id}
            onPickFolder={setPickedFolder}
            hint={t('admin.settings.email.sentFolderHint')}
            noFolders={t('admin.settings.email.sentNoFolders')}
          />
          <DialogButtons>
            <Button onPress={close}>{t('common.cancel')}</Button>
            <Button
              variant="default"
              isDisabled={found === undefined || matter === null}
              onPress={() => {
                if (found === undefined || matter === null) return
                onChoose({ id: found.node.id, label: `${matterLabel(matter)} › ${found.path.slice(1).join(' › ')}`, matter })
                close()
              }}
            >
              {t('admin.settings.email.sentDialogChoose')}
            </Button>
          </DialogButtons>
        </div>
      )}
    </Dialog>
  )
}
