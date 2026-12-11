// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link, Navigate } from '@tanstack/react-router'
import { ErrorPanel } from '@healdan/shell'
import { routes } from '../addresses'
import { StaleNote } from '../people/StaleNote'
import { MessageEditor } from '../settings/MessageEditor'
import { useEmailMessage, useEmailMessages } from '../settings/messageQueries'
import { t } from '../strings'
import { EditsContext, useEditParts } from '../workspace/edits'
import { LeavePageQuestion } from '../workspace/LeavePageQuestion'
import clientStyles from '../clients/Clients.module.css'
import styles from '../settings/Messages.module.css'
import settings from '../settings/Settings.module.css'

/**
 * Settings > Email > Messages (issue #373), at /admin/settings/email/messages and, for a message, …/messages/<key>: the
 * emails Healdan sends from a template, listed on the left as links, each marked Edited once its text differs from what
 * it shipped with, and the chosen one's editor on the right (MessageEditor). The address without a key is replaced by
 * the first message's, so the message shown is always the one the address names. Choosing another message, or leaving,
 * over an unsaved change asks first, as the path changes.
 */
export function EmailMessagesView({ messageKey }: { messageKey?: string }) {
  const list = useEmailMessages()
  const { report, standing, changing } = useEditParts()
  const items = list.data?.items
  const chosen = messageKey ?? items?.[0]?.key
  const message = useEmailMessage(chosen)
  const title = message.data?.title ?? items?.find((item) => item.key === chosen)?.title ?? t('admin.settings.messages.title')

  return (
    <div className={settings.page}>
      <nav aria-label={t('admin.crumbs.label')} className={clientStyles.crumbs}>
        <ol>
          <li>{t('admin.nav.settings')}</li>
          <li>
            <Link to={routes.settingsEmail} className={clientStyles.crumbLink}>
              {t('admin.settings.email.title')}
            </Link>
          </li>
          <li aria-current="page">{t('admin.settings.messages.title')}</li>
        </ol>
      </nav>
      <div className={settings.head}>
        <h1 className={settings.title}>{t('admin.settings.messages.title')}</h1>
      </div>
      <p className={`${settings.note} ${styles.about}`}>{t('admin.settings.messages.about')}</p>
      {items === undefined ? (
        list.isError ? (
          <ErrorPanel error={list.error} onRetry={() => void list.refetch()} />
        ) : (
          <p className={settings.note}>{t('common.loading')}</p>
        )
      ) : (
        <>
          <StaleNote failed={list.isError} onRetry={() => void list.refetch()} />
          {messageKey === undefined && chosen !== undefined && <Navigate to={routes.settingsEmailMessage} params={{ key: chosen }} replace />}
          <div className={styles.split}>
            <nav aria-label={t('admin.settings.messages.list')} className={styles.list}>
              <ul>
                {items.map((item) => (
                  <li key={item.key}>
                    <Link to={routes.settingsEmailMessage} params={{ key: item.key }} aria-current={item.key === chosen ? 'page' : undefined} className={styles.item}>
                      <span>{item.title}</span>
                      {item.edited && <span className={styles.edited}>{t('admin.settings.messages.edited')}</span>}
                    </Link>
                  </li>
                ))}
              </ul>
            </nav>
            <div className={styles.editor}>
              {chosen === undefined ? (
                <p className={settings.note}>{t('admin.settings.messages.none')}</p>
              ) : message.data === undefined ? (
                message.isError ? (
                  <ErrorPanel error={message.error} onRetry={() => void message.refetch()} />
                ) : (
                  <p className={settings.note}>{t('common.loading')}</p>
                )
              ) : (
                <EditsContext.Provider value={report}>
                  <StaleNote failed={message.isError} onRetry={() => void message.refetch()} />
                  <MessageEditor key={message.data.key} message={message.data} />
                </EditsContext.Provider>
              )}
            </div>
          </div>
        </>
      )}
      <LeavePageQuestion standing={standing} name={t('admin.settings.messages.leaveName', { title })} changing={changing} />
    </div>
  )
}
