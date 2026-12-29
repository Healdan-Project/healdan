// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { Link, useNavigate } from '@tanstack/react-router'
import { useId, useState } from 'react'
import { ApiError, type adminComponents } from '@healdan/api'
import { ErrorPanel, idFrom } from '@healdan/shell'
import { Button, formatCount, Icon, PageHead, SectionHeading } from '@healdan/ui'
import { Crumbs } from '../frame/Crumbs'
import { routes } from '../addresses'
import { DeleteTemplateDialog } from '../templates/DeleteTemplateDialog'
import { TemplateDialog } from '../templates/TemplateDialog'
import { t } from '../strings'
import { useTemplate, useTemplateProblems } from '../workspace/queries'
import { WorkspaceEditor } from '../workspace/WorkspaceEditor'
import styles from '../clients/Clients.module.css'
import page from '../matters/MatterPage.module.css'
import pageStyles from './views.module.css'

type A = adminComponents['schemas']

/**
 * A workspace template's page, at /admin/templates/{id} (spec 8.5): its name, Rename and Delete, its figures, that
 * changing it doesn't change matters already made from it, what New Matter would refuse in a matter made from it, as
 * warnings, and the Workspace Editor. An address that names no template says so in the app's words.
 */
export function TemplateView({ id }: { id: string }) {
  const templateId = idFrom(id)
  return templateId === undefined ? <TemplateNotFound /> : <TemplatePage id={templateId} />
}

function TemplatePage({ id }: { id: number }) {
  const asked = useTemplate(id)
  if (asked.isError) {
    if (asked.error instanceof ApiError && asked.error.status === 404) return <TemplateNotFound />
    return (
      <div className={page.page}>
        <ErrorPanel error={asked.error} onRetry={() => void asked.refetch()} />
      </div>
    )
  }
  if (asked.data === undefined) {
    return (
      <div className={page.page}>
        <p className={page.muted}>{t('common.loading')}</p>
      </div>
    )
  }
  // By its id, so another template's page, by Back or Forward too, starts afresh: no dialog or folder carried over
  return <Template key={asked.data.id} template={asked.data} />
}

function Template({ template }: { template: A['TemplateInfo'] }) {
  const navigate = useNavigate()
  const problemsId = useId()
  const problems = useTemplateProblems(template.id).data ?? []
  const [dialog, setDialog] = useState<'rename' | 'delete' | null>(null)

  return (
    <div className={page.page}>
      <Crumbs crumbs={[{ text: t('admin.templates.title'), to: routes.templates }, { text: template.name }]} />
      <PageHead
        title={template.name}
        actions={
          <>
            <Button onPress={() => setDialog('rename')}>
              <span className={page.withIcon}>
                <Icon name="pencil" size={14} />
                {t('admin.template.rename')}
              </span>
            </Button>
            <Button onPress={() => setDialog('delete')}>
              <span className={page.withIcon}>
                <Icon name="trash" size={14} />
                {t('admin.template.delete')}
              </span>
            </Button>
          </>
        }
      />
      <dl className={styles.facts}>
        <div className={styles.fact}>
          <dt>{t('admin.template.folders')}</dt>
          <dd>{formatCount(template.folders)}</dd>
        </div>
        <div className={styles.fact}>
          <dt>{t('admin.template.matters')}</dt>
          <dd>{formatCount(template.matters)}</dd>
        </div>
      </dl>
      <p className={page.summary}>{t('admin.template.unchanged')}</p>
      {problems.length > 0 && (
        <section aria-labelledby={problemsId} className={page.problems}>
          <SectionHeading id={problemsId}>
            <Icon name="alertTriangle" />
            {t('admin.template.problems')}
          </SectionHeading>
          <ul>
            {problems.map((problem, index) => (
              <li key={`${problem.code}-${problem.folderId}-${problem.storeId}-${problem.groupId}-${index}`}>{problem.message}</li>
            ))}
          </ul>
          <p>{t('admin.template.problemsLine')}</p>
        </section>
      )}
      <WorkspaceEditor rootFolderId={template.id} kind="template" />
      {dialog === 'rename' && <TemplateDialog template={template} onClose={() => setDialog(null)} />}
      {/* Off its page first, so nothing asks for it again; a change left in its workspace went with it, so without asking */}
      {dialog === 'delete' && (
        <DeleteTemplateDialog template={template} onDeleted={() => navigate({ to: routes.templates, ignoreBlocker: true })} onClose={() => setDialog(null)} />
      )}
    </div>
  )
}

/** No template at the address: in the app's words, with the way to the list */
function TemplateNotFound() {
  return (
    <div className={pageStyles.view}>
      <h1 className={pageStyles.title}>{t('admin.template.notFound.title')}</h1>
      <p className={pageStyles.line}>{t('admin.template.notFound.message')}</p>
      <Link to={routes.templates} className={pageStyles.link}>
        {t('admin.template.notFound.templates')}
      </Link>
    </div>
  )
}
