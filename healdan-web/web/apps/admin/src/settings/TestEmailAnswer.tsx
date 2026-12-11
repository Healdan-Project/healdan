// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { Refusal } from '../forms/Refusal'
import { t } from '../strings'
import styles from './Settings.module.css'

type A = adminComponents['schemas']

/** What a test email found: what the server answered, or that it couldn't be asked */
export type Tested = { answer: A['TestEmail'] } | { failure: unknown }

/**
 * What came of a test email, Send Test Email's and a message's Send Me a Test alike: sent, or what the mail server
 * answered, as text, its own lines kept, in a live region that is there from the start; a refusal (outgoing email not
 * set up, an account with no address) as an alert.
 */
export function TestEmailAnswer({ tested }: { tested: Tested | undefined }) {
  const answer = tested !== undefined && 'answer' in tested ? tested.answer : undefined
  return (
    <>
      <div role="status">
        {answer?.sent === true && <p className={styles.said}>{t('admin.settings.email.testSent', { to: answer.to })}</p>}
        {answer?.sent === false && (
          <>
            <p className={styles.said}>{t('admin.settings.email.testNotSent', { to: answer.to })}</p>
            <pre className={styles.answer}>{answer.answer}</pre>
          </>
        )}
      </div>
      {tested !== undefined && 'failure' in tested && <Refusal failure={tested.failure} />}
    </>
  )
}
