// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link, Navigate } from '@tanstack/react-router'
import { useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { ErrorPanel } from '@healdan/shell'
import { PageHead } from '@healdan/ui'
import { Crumbs } from '../frame/Crumbs'
import { routes } from '../addresses'
import { StaleNote } from '../people/StaleNote'
import { MessageEditor } from '../settings/MessageEditor'
import { ENGLISH, useEmailMessage, useEmailMessages } from '../settings/messageQueries'
import { t } from '../strings'
import { EditsContext, useEditParts } from '../workspace/edits'
import { LeavePageQuestion } from '../workspace/LeavePageQuestion'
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
      <Crumbs crumbs={[{ text: t('admin.nav.settings') }, { text: t('admin.settings.email.title'), to: routes.settingsEmail }, { text: t('admin.settings.messages.title') }]} />
      <PageHead title={t('admin.settings.messages.title')} below="large" />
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
                  <MessageInLanguage key={message.data.key} english={message.data} />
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

/**
 * A message's editor in the language chosen (issue #404), English to begin with, as `english` holds it. Another is read
 * when it's chosen, the one before staying until it has come, held, so nothing typed into it can be lost. The editor is
 * the same one whatever the language, so its menu keeps the focus.
 */
function MessageInLanguage({ english }: { english: adminComponents['schemas']['EmailMessage'] }) {
  const [language, setLanguage] = useState(ENGLISH)
  const other = useEmailMessage(language === ENGLISH ? undefined : english.key, language)
  const [shown, setShown] = useState(english)
  const wanted = language === ENGLISH ? english : other.data
  if (wanted !== undefined && wanted !== shown) setShown(wanted)
  return (
    <>
      {language !== ENGLISH && other.data === undefined && other.isError && <ErrorPanel error={other.error} onRetry={() => void other.refetch()} />}
      {language !== ENGLISH && <StaleNote failed={other.isError && other.data !== undefined} onRetry={() => void other.refetch()} />}
      <MessageEditor message={shown} language={language} unread={other.isError} onLanguage={setLanguage} />
    </>
  )
}
