// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate } from '@tanstack/react-router'
import { useId, type ReactNode } from 'react'
import type { adminComponents } from '@healdan/api'
import { ErrorPanel, useApi } from '@healdan/shell'
import { Button, formatSize, Icon, Note, PageHead, PlainTable, SectionHeading, TableBox, Tabs } from '@healdan/ui'
import { routes, type AboutSearch, type AboutTab } from '../addresses'
import { useDownload } from '../download'
import { Refusal } from '../forms/Refusal'
import { StaleNote } from '../people/StaleNote'
import { NOTICES, useAbout, useNotices } from '../settings/queries'
import { plural, t } from '../strings'
import type { AdminStringKey } from '../strings/en-US'
import styles from '../settings/About.module.css'
import settingsStyles from '../settings/Settings.module.css'
import monitoringStyles from '../monitoring/Monitoring.module.css'

type A = adminComponents['schemas']

/** A card of facts under its heading, each term beside what it says */
function Card({ title, children }: { title: string; children: ReactNode }) {
  const id = useId()
  return (
    <section aria-labelledby={id} className={styles.card}>
      <SectionHeading look="panel" id={id} className={styles.cardTitle}>
        {title}
      </SectionHeading>
      <dl className={styles.facts}>{children}</dl>
    </section>
  )
}

function Fact({ term, children }: { term: AdminStringKey; children: ReactNode }) {
  return (
    <>
      <dt>{t(term)}</dt>
      <dd>{children}</dd>
    </>
  )
}

/** A link out of the app, to Healdan's licence or docs, in a new tab */
function OutLink({ href, children }: { href: string; children: ReactNode }) {
  return (
    <a href={href} target="_blank" rel="noopener noreferrer" className={styles.link}>
      {children}
    </a>
  )
}

/** The system's name, version and architecture, each where it's known, and the processors: "Linux 6.8.0 (amd64), 4 processors" */
function systemLine(system: A['AboutSystem']): string {
  const name = [system.name, system.version].filter((part) => part !== null && part !== '').join(' ')
  // The architecture in brackets after a name, alone without one
  const withArchitecture = system.architecture ? (name !== '' ? `${name} (${system.architecture})` : system.architecture) : name
  return [withArchitecture, plural('admin.about.processors', system.processors)].filter((part) => part !== '').join(', ')
}

function PartsTable({ parts }: { parts: A['AboutPart'][] }) {
  return (
    <TableBox>
      <PlainTable className={styles.table} aria-label={t('admin.about.partsList')} verticalAlign="top" wrap="anywhere">
        <thead>
          <tr>
            <th scope="col">{t('admin.about.part')}</th>
            <th scope="col">{t('admin.about.partVersion')}</th>
          </tr>
        </thead>
        <tbody>
          {parts.map((part) => (
            <tr key={part.id}>
              <td className={styles.code}>{part.id}</td>
              <td>{part.version}</td>
            </tr>
          ))}
        </tbody>
      </PlainTable>
    </TableBox>
  )
}

function EnvironmentTable({ rows }: { rows: A['AboutEnvironmentRow'][] }) {
  return (
    <>
      <p className={styles.about}>{t('admin.about.masked')}</p>
      <TableBox>
        <PlainTable className={styles.table} aria-label={t('admin.about.tab.environment')} verticalAlign="top" wrap="anywhere">
          <thead>
            <tr>
              <th scope="col">{t('admin.about.scope')}</th>
              <th scope="col">{t('admin.about.name')}</th>
              <th scope="col">{t('admin.about.value')}</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={`${row.scope} ${row.name}`}>
                <td className={styles.keep}>{t(`admin.about.scope.${row.scope}`)}</td>
                <td className={`${styles.code} ${styles.keep}`}>{row.name}</td>
                <td className={styles.code}>{row.value ?? ''}</td>
              </tr>
            ))}
          </tbody>
        </PlainTable>
      </TableBox>
    </>
  )
}

/** The apps' notices, as the User app serves them, in a box of their own a keyboard can scroll */
function Notices() {
  const notices = useNotices()
  return (
    <>
      <p className={styles.about}>
        {t('admin.about.noticesAbout')}{' '}
        <a href={NOTICES} target="_blank" rel="noopener noreferrer" className={styles.link}>
          {t('admin.about.noticesOpen')}
        </a>
      </p>
      {notices.data !== undefined ? (
        <pre role="region" aria-label={t('admin.about.noticesText')} tabIndex={0} className={styles.notices}>
          {notices.data}
        </pre>
      ) : notices.isError ? (
        <div>
          <Note>{t('admin.about.noticesFailed')}</Note>
          <Button onPress={() => void notices.refetch()}>{t('common.tryAgain')}</Button>
        </div>
      ) : (
        <Note>{t('common.loading')}</Note>
      )}
    </>
  )
}

/**
 * Settings > About, at /admin/settings/about (spec 7.9), read-only: Healdan (its version, its build where the server
 * records one, its licence, the credit to LogicalDOC Community Edition and whose trademark it is, and the docs) and this server (its public address,
 * database, Java and memory, system and time zone), then three tabs, the tab in the address: Parts, Environment (as the
 * server lists and masks it) and Open-Source Notices (the apps' notices.txt). **Download as a Report** saves the page as
 * a text file, masked the same way, after asking for the page through the app, as the Server Log's Download does.
 */
export function AboutView({ search }: { search: AboutSearch }) {
  const navigate = useNavigate({ from: routes.settingsAbout })
  const api = useApi()
  const asked = useAbout()
  const download = useDownload(api.url('/v1/admin/about/report'))
  const tab: AboutTab = search.tab ?? 'parts'
  const about = asked.data
  return (
    <div className={settingsStyles.page}>
      <PageHead title={t('admin.about.title')} below="large">
        {about !== undefined && (
          <Button isPending={download.checking} onPress={() => void download.start(() => api.get('/v1/admin/about'))}>
            <span className={monitoringStyles.row}>
              <Icon name="download" size={14} />
              {t('admin.about.download')}
            </span>
          </Button>
        )}
      </PageHead>
      <Refusal failure={download.failure} />
      {about === undefined ? (
        asked.isError ? (
          <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} />
        ) : (
          <Note>{t('common.loading')}</Note>
        )
      ) : (
        <>
          <StaleNote failed={asked.isError} onRetry={() => void asked.refetch()} />
          <div className={styles.cards}>
            <Card title={t('admin.about.healdan')}>
              <Fact term="admin.about.version">{about.version ?? t('admin.about.notKnown')}</Fact>
              {about.build !== null && <Fact term="admin.about.build">{about.build}</Fact>}
              <Fact term="admin.about.license">
                <OutLink href={about.licence.url}>{about.licence.name}</OutLink>
              </Fact>
              <Fact term="admin.about.basedOn">{about.basedOn}</Fact>
              <Fact term="admin.about.trademark">{t('admin.about.trademarkLine')}</Fact>
              <Fact term="admin.about.docs">
                <OutLink href={about.docs}>{about.docs}</OutLink>
              </Fact>
            </Card>
            <Card title={t('admin.about.server')}>
              <Fact term="admin.about.publicAddress">{about.publicAddress ?? t('admin.about.notSet')}</Fact>
              <Fact term="admin.about.database">{`${about.database.product} ${about.database.version}`.trim()}</Fact>
              <Fact term="admin.about.java">{about.java.vendor ? t('admin.about.javaLine', { version: about.java.version, vendor: about.java.vendor }) : about.java.version}</Fact>
              <Fact term="admin.about.memory">
                {t('admin.about.memoryLine', { used: formatSize(about.memory.usedBytes), total: formatSize(about.memory.totalBytes), max: formatSize(about.memory.maxBytes) })}
              </Fact>
              <Fact term="admin.about.system">{systemLine(about.system)}</Fact>
              <Fact term="admin.about.timeZone">{about.timeZone}</Fact>
            </Card>
          </div>
          <Tabs
            label={t('admin.about.tabs')}
            selected={tab}
            // A tab isn't a step of its own
            onSelect={(next) => void navigate({ to: routes.settingsAbout, search: next === 'environment' || next === 'notices' ? { tab: next } : {}, replace: true })}
            tabs={[
              { id: 'parts', label: t('admin.about.tab.parts', { count: about.parts.length }), content: <PartsTable parts={about.parts} /> },
              { id: 'environment', label: t('admin.about.tab.environment'), content: <EnvironmentTable rows={about.environment} /> },
              { id: 'notices', label: t('admin.about.tab.notices'), content: <Notices /> },
            ]}
          />
        </>
      )}
    </div>
  )
}
