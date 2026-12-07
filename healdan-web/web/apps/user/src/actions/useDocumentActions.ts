// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useIsMutating, useMutation } from '@tanstack/react-query'
import type { components } from '@healdan/api'
import { t, type IconName } from '@healdan/ui'
import { useAccess } from '../access/AccessProvider'
import { APP_BASE } from '../addresses'
import { useOrganising } from '../organising/OrganisingProvider'
import { useQuickLook } from '../preview/QuickLookState'
import { useMe } from '../queries'
import { useApi, useReportSignedOut } from '../services'
import { checkInAccept, holdState, mayUnlock } from './checkout'
import { anyCopyable } from './copy'
import { copyLink } from './copyLink'
import { downloadZip, zipRule, type ZipItems } from './download'
import type { Favorite } from './FavoriteStar'
import { anyDeletable, anyMovable, type MovingFolder } from './folders'
import { useOpenInApp } from './OpenInAppState'
import { pickFile } from './pickFile'
import { useReleasing } from './ReleaseProvider'
import { useCheckout, useHoldsBusy } from './useCheckout'

type DocumentView = components['schemas']['DocumentView']

/** One thing that can be done with the selection: what a toolbar's button, More's item and a right-click menu's item show and do */
export interface DocumentAction {
  id: string
  label: string
  /** Shown wherever the action is offered */
  icon?: IconName
  isDisabled: boolean
  /**
   * A change it makes is under way: a toolbar's button is pending, so it keeps the focus while it takes no press, and a
   * menu's item, which has no pending state, is disabled
   */
  isPending?: boolean
  perform: () => void
}

/** An action that a menu offers as a link */
export interface LinkAction {
  id: string
  label: string
  icon: IconName
  isDisabled: boolean
  href: string
}

export interface DocumentActions {
  open: DocumentAction
  preview: DocumentAction
  /** The one document's file; for several, or with a folder, Download as ZIP (user app gaps spec 8.4) */
  download: DocumentAction
  /** Disabled unless the document is free and the person may check it out */
  checkOut: DocumentAction
  /** Only for the person's own check-out from the web page (R14) */
  checkIn?: DocumentAction
  /** Only when every document is the person's own check-out: Release…, which warns first (ReleaseProvider) */
  release?: DocumentAction
  /**
   * Only when every document is a lock the person may take off (mayUnlock): Unlock for their own, and Unlock… for an
   * administrator when someone else locked any, which asks first
   */
  unlock?: DocumentAction
  rename: DocumentAction
  move: DocumentAction
  /** Copy To…, for any number of documents and the folders selected with them (user app gaps spec 7.4) */
  copy: DocumentAction
  delete: DocumentAction
  copyLink: DocumentAction
  /** Permissions…, for one document: who can use it, and its exceptions to change for someone who may (spec 9.6) */
  permissions: DocumentAction
}

export interface DocumentActionsOf {
  /** The one document Open, Download and Check Out act on: none with nothing or several selected (Download is then a ZIP's) */
  document: DocumentView | undefined
  /** The documents Release, Unlock, Move To…, Copy To… and Delete act on (the selection); Rename and Copy Link need exactly one */
  documents: DocumentView[]
  /** The folders selected with them, which Move To…, Copy To… and Delete take too (folders and Trash spec 7.5) */
  folders?: readonly MovingFolder[]
  /** The document Preview opens, when it isn't `document`'s: the toolbar's is the address's, whose row may not be drawn yet */
  preview?: number
}

/**
 * What can be done with the selected documents (spec 6.1, 6.7): the one source of the toolbar's buttons, its More (⋯) and
 * a row's right-click menu, so their icons, labels, the rules that disable them and what they do never differ. Actions on one
 * document are disabled with none or several; Release, Unlock, Move To…, Copy To… and Delete take any number, and Download
 * becomes Download as ZIP for several, or with a folder (useZipAction). While a check-out, a
 * release or an unlock runs, whichever control started it, each control that offers one is pending. Favorites and Open in New Tab
 * are only in the menus, which make them with favoriteAction and newTabAction, so a toolbar doesn't watch My Favorites
 * for an action it never shows.
 */
export function useDocumentActions({ document, documents, folders = [], preview = document?.docNumber }: DocumentActionsOf): DocumentActions {
  const app = useOpenInApp()
  const quickLook = useQuickLook()
  const organising = useOrganising()
  const access = useAccess()
  const releasing = useReleasing()
  const me = useMe()
  const checkout = useCheckout(document)
  const releaseBusy = useHoldsBusy(documents.map((one) => one.docNumber))
  const zip = useZipAction({ documents, folders })
  const one = documents.length === 1 && folders.length === 0 ? documents[0] : undefined
  const none = documents.length + folders.length === 0
  const may = document?.canOpen === true
  const yours = checkout.state.kind === 'yours'
  const states = documents.map((each) => holdState(each.hold, me.data?.id))
  const holds = states.map((state) => state.kind)
  // Everything selected is the person's own check-out: a folder selected with them isn't one
  const releasable = folders.length === 0 && holds.length > 0 && holds.every((kind) => kind === 'yours' || kind === 'yourDevice')
  // Everything selected is a lock the person may take off; an administrator's of someone else's asks first
  const unlockable = folders.length === 0 && states.length > 0 && states.every((state) => mayUnlock(state, me.data?.admin))
  const othersLock = states.some((state) => state.kind === 'locked' && !state.mine)

  return {
    open: { id: 'open', label: t('details.open'), icon: 'external', isDisabled: !may, perform: () => document && app.open(document) },
    preview: { id: 'preview', label: t('preview.button'), icon: 'eye', isDisabled: preview === undefined, perform: () => preview !== undefined && quickLook.open(preview) },
    // One document alone downloads its file, as it always has; several, or a folder, are one ZIP
    download:
      documents.length > 1 || folders.length > 0
        ? zip
        : { id: 'download', label: t('details.download'), icon: 'download', isDisabled: !may, perform: () => document && app.download(document) },
    // Check Out and Release share the toolbar's button, which turns from one to the other while it's pending
    checkOut: {
      id: 'checkOut',
      label: t('checkout.checkOut'),
      icon: 'pencil',
      isDisabled: !document || checkout.state.kind !== 'free' || !document.canEdit,
      isPending: checkout.busy,
      perform: () => void checkout.checkOut(),
    },
    checkIn:
      document && yours
        ? {
            id: 'checkIn',
            label: t('checkout.checkIn'),
            icon: 'pencilCheck',
            isDisabled: checkout.busy,
            perform: () =>
              void pickFile({ accept: checkInAccept(document.name), label: t('checkout.file') }).then((file) => file && checkout.checkIn(file)),
          }
        : undefined,
    release: releasable
      ? {
          id: 'release',
          label: t('checkout.release'),
          icon: 'lockOpen',
          isDisabled: false,
          isPending: releaseBusy,
          perform: () => releasing.askRelease(documents),
        }
      : undefined,
    unlock: unlockable
      ? {
          id: 'unlock',
          label: othersLock ? t('unlock.ask') : t('unlock.button'),
          icon: 'lockOpen',
          isDisabled: false,
          isPending: releaseBusy,
          perform: () => releasing.askUnlock(documents),
        }
      : undefined,
    rename: { id: 'rename', label: t('rename.menu'), icon: 'edit', isDisabled: !one, perform: () => one && organising.startRename(`d${one.docNumber}`) },
    // Move To… and Delete are there while anything selected can be moved or deleted: a folder of several that can't is said
    // in Refusals while the rest is moved or deleted (folders and Trash spec 7.5)
    move: { id: 'move', label: t('move.menu'), icon: 'folderSymlink', isDisabled: none || !anyMovable({ documents, folders }), perform: () => organising.askMove({ documents, folders }) },
    // Copy To… while anything selected can be copied: a search folder can't, and is said in Refusals with the rest copied
    copy: { id: 'copy', label: t('copy.to'), icon: 'copy', isDisabled: none || !anyCopyable({ documents, folders }), perform: () => organising.askCopy({ documents, folders }) },
    delete: { id: 'delete', label: t('delete.menu'), icon: 'trash', isDisabled: !anyDeletable({ documents, folders }), perform: () => organising.askDelete({ documents, folders }) },
    copyLink: { id: 'copyLink', label: t('details.copyLink'), icon: 'link', isDisabled: !one, perform: () => one && void copyLink(one.docNumber) },
    permissions: {
      id: 'permissions',
      label: t('access.menu'),
      icon: 'shieldLock',
      isDisabled: !one,
      perform: () => one && access.open({ kind: 'document', docNumber: one.docNumber, name: one.name }),
    },
  }
}

/** The ZIP's plan while it's asked for, whichever control asked */
const ZIP_KEY = ['zip'] as const

/**
 * Download as ZIP (user app gaps spec 8.4): the toolbar's Download for several items or a folder, and the menus' item for a
 * selection and a folder. Its name says why it's greyed out (zipRule). While a plan is asked for, every control that offers
 * one is pending, so a second press starts no second ZIP.
 */
export function useZipAction(items: ZipItems): DocumentAction {
  const api = useApi()
  const signedOut = useReportSignedOut()
  const zipping = useIsMutating({ mutationKey: ZIP_KEY }) > 0
  const mutation = useMutation({ mutationKey: ZIP_KEY, mutationFn: (asked: ZipItems) => downloadZip(api, asked, signedOut) })
  const { label, isDisabled } = zipRule(items)
  return {
    id: 'zip',
    label,
    icon: 'download',
    isDisabled,
    isPending: zipping,
    perform: () => {
      if (!zipping) mutation.mutate(items)
    },
  }
}

/**
 * Add to Favorites, or Remove from Favorites once it's there, as the star (useFavorite) says: every menu's item for it,
 * disabled while a change runs, as a menu item has no pending state
 */
export function favoriteAction(favorite: Favorite): DocumentAction {
  return {
    id: 'favorite',
    label: favorite.favorite ? t('favorites.remove') : t('favorites.add'),
    icon: favorite.favorite ? 'starFilled' : 'star',
    isDisabled: favorite.isUnknown || favorite.isBusy,
    perform: () => void favorite.toggle(),
  }
}

/** Open in New Tab: the item's own page (docHref, folderHref), disabled with none, as with several documents selected */
export function newTabAction(href: string | undefined): LinkAction {
  return { id: 'openInNewTab', label: t('menu.openInNewTab'), icon: 'arrowUpRight', isDisabled: href === undefined, href: href ?? `${APP_BASE}/` }
}
