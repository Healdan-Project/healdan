// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useId, useRef, useState } from 'react'
import type { adminComponents } from '@healdan/api'
import { useApi, useMe } from '@healdan/shell'
import { Button, SandboxedHtml, Tooltip, VisuallyHidden, formatCount, toast } from '@healdan/ui'
import { Confirm } from '../dialogs/Confirm'
import { useFocusWhenGone } from '../focus'
import { Problems } from '../forms/Problems'
import { Refusal } from '../forms/Refusal'
import { t } from '../strings'
import { useEditState } from '../workspace/edits'
import page from '../matters/MatterPage.module.css'
import { fieldSentences, textProblem } from './checks'
import { ENGLISH, inLanguage, messageChanged, messagePath } from './messageQueries'
import { TestEmailAnswer, type Tested } from './TestEmailAnswer'
import styles from './Messages.module.css'
import settings from './Settings.module.css'

type A = adminComponents['schemas']

/** The longest a subject and a body may be, as the server takes them */
export const SUBJECT_MAX = 1000
export const BODY_MAX = 4000
/** How long after the typing stops the preview is asked for again */
export const PREVIEW_DELAY_MS = 500

/** A message's text, as its two fields hold it */
interface Text {
  subject: string
  body: string
}
type Field = keyof Text

/** A refusal, with the text it refused, so what it said of a field goes once that field changes */
interface Refused {
  failure: unknown
  sent: Text
}

/** Whether a `422` names the subject or the body, so it's said under them */
function namesFields(failure: unknown): boolean {
  const sentences = fieldSentences(failure)
  return sentences.has('subject') || sentences.has('body')
}

/**
 * An email message's editor (issue #373): its title and when it's sent; Subject, one line, and Body, HTML, each with its
 * count; the values its text can use, as buttons that put one where the cursor is in whichever of the two last had the
 * focus (the body's end until one has), the focus going back there; a preview with sample values, the stored one to begin
 * with, asked for again PREVIEW_DELAY_MS after the typing stops, an answer for text since changed dropped, drawn only in
 * `@healdan/ui`'s SandboxedHtml; Save, Send Me a Test (the text as it is here, saved or not) and, for an edited message,
 * Restore Default, which asks first.
 *
 * What's wrong with a field is said under it: what the page finds (blank, too long), else what a save's, a test's or a
 * preview's `422` said of it, in the server's sentence, while the field still holds what was sent, else why Healdan
 * wouldn't keep the stored text (`subjectProblems`, `bodyProblems`).
 *
 * Language (issue #404) chooses whose text is edited, and is held while something is unsaved: English, which everyone
 * whose language has none is sent, or another, saying which have text. One with none starts from the English text, and
 * can be saved as it is; one with some has Remove, which asks first, in place of Restore Default. Until the text of the
 * `language` chosen has come, or while it can't be read (`unread`), `message` is still the one before: its fields and
 * buttons are held, and only Language can be used. While a preview can't be made the last good one
 * stays, dimmed and said to be out of date. The fields hold what's stored with what's typed over it, as a Settings page's.
 */
export function MessageEditor({ message, language, unread, onLanguage }: { message: A['EmailMessage']; language: string; unread: boolean; onLanguage: (language: string) => void }) {
  const api = useApi()
  const queryClient = useQueryClient()
  const email = useMe().data?.email
  const id = useId()
  const [typed, setTyped] = useState<Partial<Text>>({})
  const [busy, setBusy] = useState<'save' | 'test'>()
  // What a save or a test refused of the fields; any other refusal of a test is in `tested`
  const [refused, setRefused] = useState<Refused & { from: 'save' | 'test' }>()
  // The last preview made of text typed here, and the last text none could be made of
  const [made, setMade] = useState<{ preview: A['EmailMessagePreview']; sent: Text }>()
  const [unmade, setUnmade] = useState<Refused>()
  const [tested, setTested] = useState<Tested>()
  const [restoring, setRestoring] = useState(false)
  // A language the server offers nobody went with its text, and the button that removed it too
  const [languageGone, setLanguageGone] = useState(false)
  const english = message.language === ENGLISH
  const languageName = message.languages.find((one) => one.code === message.language)?.name ?? message.language
  const waiting = message.language !== language

  const text: Text = { subject: typed.subject ?? message.subject, body: typed.body ?? message.body }
  const { subject, body } = text
  const dirty = subject !== message.subject || body !== message.body
  const saving = busy === 'save'
  useEditState('message', dirty, saving)

  const subjectField = useRef<HTMLInputElement>(null)
  const bodyField = useRef<HTMLTextAreaElement>(null)
  // The field that last had the focus, which a value goes into; none until one has, and then it's the body's end
  const last = useRef<Field>(undefined)
  // Where the cursor goes once a value put in has been drawn
  const caret = useRef<{ field: Field; at: number }>(undefined)
  const heading = useRef<HTMLHeadingElement>(null)
  // Restore Default goes once the message is no longer edited, and the focus with it once its question has closed
  useFocusWhenGone((languageGone || (english ? !message.edited : !message.stored)) && !restoring, heading)

  const local: Record<Field, string | undefined> = {
    subject: textProblem(subject, SUBJECT_MAX),
    // In UTF-16 units, as the server's String.length() counts
    body: body.trim() === '' ? t('admin.settings.required') : body.length > BODY_MAX ? t('admin.settings.tooLong', { max: formatCount(BODY_MAX) }) : undefined,
  }
  const wrong = local.subject !== undefined || local.body !== undefined
  const isFor = (one: { sent: Text } | undefined) => one !== undefined && one.sent.subject === subject && one.sent.body === body

  /** What a refusal said of a field, while the field still holds what it refused */
  const saidBy = (one: Refused | undefined, field: Field) => (one !== undefined && one.sent[field] === text[field] ? fieldSentences(one.failure).get(field) : undefined)

  /** What's wrong with a field, said under it */
  function problemsOf(field: Field): string[] {
    const found = local[field] ?? saidBy(refused, field) ?? saidBy(unmade, field)
    if (found !== undefined) return [found]
    return text[field] === message[field] ? message[field === 'subject' ? 'subjectProblems' : 'bodyProblems'] : []
  }

  // The preview, PREVIEW_DELAY_MS after the text last changed; an answer for text since changed is dropped
  useEffect(() => {
    if (!dirty || wrong || saving) return
    let live = true
    const sent = { subject, body }
    const timer = window.setTimeout(() => {
      api.send<A['EmailMessagePreview']>('POST', messagePath(message.key, 'preview'), { subject: subject.trim(), body }, inLanguage(message.language)).then(
        (preview) => {
          if (!live) return
          setMade({ preview, sent })
          setUnmade(undefined)
        },
        (failure: unknown) => {
          if (live) setUnmade({ failure, sent })
        },
      )
    }, PREVIEW_DELAY_MS)
    return () => {
      live = false
      window.clearTimeout(timer)
    }
  }, [api, message.key, message.language, subject, body, dirty, wrong, saving])

  // The cursor after a value put in, and the focus back in its field
  useEffect(() => {
    const to = caret.current
    if (to === undefined) return
    caret.current = undefined
    const element = to.field === 'subject' ? subjectField.current : bodyField.current
    element?.focus()
    element?.setSelectionRange(to.at, to.at)
  })

  /** A change over what's typed; a field typed back to what's stored shows what's stored again */
  function change(next: Partial<Text>) {
    setTyped((before) => {
      const after = { ...before, ...next }
      for (const field of Object.keys(next) as Field[]) if (after[field] === message[field]) delete after[field]
      return after
    })
  }

  /** Puts a value where the cursor is in the field that last had the focus, over what's selected there */
  function insert(value: string) {
    const field = last.current ?? 'body'
    const element = field === 'subject' ? subjectField.current : bodyField.current
    const before = text[field]
    const start = last.current === undefined ? before.length : (element?.selectionStart ?? before.length)
    const end = last.current === undefined ? before.length : (element?.selectionEnd ?? start)
    change({ [field]: before.slice(0, start) + value + before.slice(end) })
    last.current = field
    caret.current = { field, at: start + value.length }
  }

  /** The page shows the message as stored again: after a save, a restore or Discard */
  function forget() {
    setTyped({})
    setRefused(undefined)
    setMade(undefined)
    setUnmade(undefined)
  }

  /** Another language's text: what was said of the one before goes. Language is held while anything is unsaved */
  function choose(next: string) {
    forget()
    setTested(undefined)
    setLanguageGone(false)
    last.current = undefined
    onLanguage(next)
  }

  async function save() {
    setBusy('save')
    setRefused(undefined)
    try {
      const saved = await api.send<A['EmailMessage']>('PUT', messagePath(message.key), { subject: subject.trim(), body }, inLanguage(message.language))
      await messageChanged(queryClient, saved)
      forget()
      toast(t('admin.settings.messages.saved', { title: saved.title }))
    } catch (failure) {
      setRefused({ failure, sent: { subject, body }, from: 'save' })
    } finally {
      setBusy(undefined)
    }
  }

  async function test() {
    setBusy('test')
    setTested(undefined)
    setRefused(undefined)
    try {
      setTested({ answer: await api.send<A['TestEmail']>('POST', messagePath(message.key, 'test'), { subject: subject.trim(), body }, inLanguage(message.language)) })
    } catch (failure) {
      if (namesFields(failure)) setRefused({ failure, sent: { subject, body }, from: 'test' })
      else setTested({ failure })
    } finally {
      setBusy(undefined)
    }
  }

  async function restore() {
    const restored = english
      ? await api.send<A['EmailMessage']>('POST', messagePath(message.key, 'restore'))
      : await api.send<A['EmailMessage']>('DELETE', messagePath(message.key), undefined, inLanguage(message.language))
    await messageChanged(queryClient, restored)
    forget()
    setTested(undefined)
    // A language the server offers nobody goes from the list with its text
    if (!restored.languages.some((one) => one.code === restored.language)) {
      setLanguageGone(true)
      onLanguage(ENGLISH)
    }
    toast(english ? t('admin.settings.messages.restored', { title: restored.title }) : t('admin.settings.messages.languageRemoved', { title: restored.title, language: languageName }))
  }

  const subjectProblems = problemsOf('subject')
  const bodyProblems = problemsOf('body')
  const ids = {
    language: `${id}-language`,
    languageHint: `${id}-language-hint`,
    subject: `${id}-subject`,
    subjectCount: `${id}-subject-count`,
    subjectError: `${id}-subject-error`,
    body: `${id}-body`,
    bodyCount: `${id}-body-count`,
    bodyError: `${id}-body-error`,
    values: `${id}-values`,
    valuesHint: `${id}-values-hint`,
    preview: `${id}-preview`,
  }
  const describedBy = (count: string, error: string, problems: string[]) => (problems.length > 0 ? `${count} ${error}` : count)

  // A refusal of the fields that still stands, said in the live region; any other refusal of a save, above the buttons
  const fieldsRefused = refused !== undefined && (saidBy(refused, 'subject') !== undefined || saidBy(refused, 'body') !== undefined)
  const general = refused !== undefined && !namesFields(refused.failure) ? refused.failure : undefined

  // The stored text as it's sent now, which Healdan wouldn't keep: said until it's saved over or restored
  const storedRefused = message.stored && (message.subjectProblems.length > 0 || message.bodyProblems.length > 0)
  const preview = dirty ? (made?.preview ?? message.preview) : message.preview
  // A preview of other text than the fields hold: dimmed, and said to be out of date once none can be made of this text
  const stale = dirty && !isFor(made)
  const noNewPreview = dirty && (wrong || isFor(unmade))
  const previewFailure = isFor(unmade) && !namesFields(unmade!.failure) ? unmade!.failure : undefined

  return (
    <form
      noValidate
      className={styles.form}
      onSubmit={(event) => {
        event.preventDefault()
        if ((dirty || !message.stored) && !wrong && !waiting && busy === undefined) void save()
      }}
    >
      <div>
        <h2 ref={heading} tabIndex={-1} className={styles.messageTitle}>
          {message.title}
        </h2>
        <p className={settings.note}>{message.sentWhen}</p>
      </div>
      {storedRefused && <Problems problems={[t(english ? 'admin.settings.messages.storedRefused' : 'admin.settings.messages.storedRefusedLanguage')]} />}
      <div className={styles.field}>
        <label htmlFor={ids.language} className={settings.label}>
          {t('admin.settings.messages.language')}
        </label>
        <select id={ids.language} className={`${settings.input} ${settings.select}`} aria-describedby={ids.languageHint} disabled={dirty || busy !== undefined} value={language} onChange={(event) => choose(event.target.value)}>
          {message.languages.map((one) => (
            <option key={one.code} value={one.code}>
              {one.code === ENGLISH ? t('admin.settings.messages.languageEnglish') : one.stored ? one.name : t('admin.settings.messages.languageNone', { language: one.name })}
            </option>
          ))}
        </select>
        <span id={ids.languageHint} className={settings.hint}>
          {waiting
            ? unread
              ? t('admin.settings.messages.languageUnread', { language: languageName })
              : t('common.loading')
            : dirty
              ? t('admin.settings.messages.languageUnsaved')
              : english
                ? t('admin.settings.messages.languageEnglishHint')
                : t(message.stored ? 'admin.settings.messages.languageStoredHint' : 'admin.settings.messages.languageNoneHint', { language: languageName })}
        </span>
      </div>
      {/* Held while the save is on its way, so nothing changed meanwhile is dropped under its Saved, and while another language is */}
      <fieldset disabled={saving || waiting} className={styles.hold}>
        <div className={styles.field}>
          <label htmlFor={ids.subject} className={settings.label}>
            {t('admin.settings.messages.subject')}
          </label>
          <input
            ref={subjectField}
            id={ids.subject}
            type="text"
            autoComplete="off"
            spellCheck={false}
            className={`${settings.input} ${styles.mono}`}
            aria-describedby={describedBy(ids.subjectCount, ids.subjectError, subjectProblems)}
            aria-invalid={subjectProblems.length > 0 ? true : undefined}
            value={subject}
            onFocus={() => {
              last.current = 'subject'
            }}
            onChange={(event) => change({ subject: event.target.value })}
          />
          <span id={ids.subjectCount} className={styles.count}>
            {t('admin.settings.messages.count', { n: formatCount(subject.length), max: formatCount(SUBJECT_MAX) })}
          </span>
          <FieldProblems id={ids.subjectError} problems={subjectProblems} />
        </div>
        <div className={styles.field}>
          <label htmlFor={ids.body} className={settings.label}>
            {t('admin.settings.messages.body')}
          </label>
          <textarea
            ref={bodyField}
            id={ids.body}
            rows={14}
            spellCheck={false}
            className={`${settings.input} ${styles.mono} ${styles.body}`}
            aria-describedby={describedBy(ids.bodyCount, ids.bodyError, bodyProblems)}
            aria-invalid={bodyProblems.length > 0 ? true : undefined}
            value={body}
            onFocus={() => {
              last.current = 'body'
            }}
            onChange={(event) => change({ body: event.target.value })}
          />
          <span id={ids.bodyCount} className={styles.count}>
            {t('admin.settings.messages.count', { n: formatCount(body.length), max: formatCount(BODY_MAX) })}
          </span>
          <FieldProblems id={ids.bodyError} problems={bodyProblems} />
        </div>
        <div role="group" aria-labelledby={ids.values} aria-describedby={ids.valuesHint} className={styles.field}>
          <span id={ids.values} className={settings.label}>
            {t('admin.settings.messages.values')}
          </span>
          <span id={ids.valuesHint} className={settings.hint}>
            {t('admin.settings.messages.valuesHint')}
          </span>
          <ul className={styles.values}>
            {message.values.map((value, index) => (
              <li key={value.insert} className={styles.mono}>
                <Tooltip label={value.description}>
                  <Button aria-describedby={`${id}-value-${index}`} onPress={() => insert(value.insert)}>
                    {value.insert}
                  </Button>
                </Tooltip>
                <VisuallyHidden>
                  <span id={`${id}-value-${index}`}>{value.description}</span>
                </VisuallyHidden>
              </li>
            ))}
          </ul>
        </div>
      </fieldset>

      <section aria-labelledby={ids.preview} className={styles.preview}>
        <h3 id={ids.preview} className={settings.sectionTitle}>
          {t('admin.settings.messages.preview')}
        </h3>
        {preview === null ? (
          <p className={settings.note}>{t('admin.settings.messages.noPreview')}</p>
        ) : (
          <div className={styles.made} data-stale={stale ? true : undefined}>
            <p className={styles.previewSubject}>
              <span className={settings.hint}>{t('admin.settings.messages.previewSubject')}</span> <span data-preview-subject>{preview.subject}</span>
            </p>
            <SandboxedHtml html={preview.html} title={t('admin.settings.messages.previewFrame')} />
          </div>
        )}
        {/* A live region, there from the start, so a screen reader says the preview has fallen behind as it does */}
        <div role="status">{noNewPreview && preview !== null && <p className={settings.note}>{t('admin.settings.messages.previewStale')}</p>}</div>
        <Refusal failure={previewFailure} />
      </section>

      <div className={settings.saveBar}>
        <div role="status" className={settings.announced}>
          {fieldsRefused && <p className={settings.said}>{t(refused.from === 'save' ? 'admin.settings.messages.notSaved' : 'admin.settings.messages.notSent')}</p>}
        </div>
        <Refusal failure={general} />
        <div className={settings.buttons}>
          <Button type="submit" variant="default" isDisabled={(!dirty && message.stored) || wrong || waiting || busy === 'test'} isPending={saving}>
            {t('admin.settings.save')}
          </Button>
          <Button isDisabled={wrong || saving || waiting} isPending={busy === 'test'} onPress={() => void test()}>
            {t('admin.settings.messages.test')}
          </Button>
          {dirty && (
            <Button isDisabled={busy !== undefined} onPress={forget}>
              {t('admin.settings.discard')}
            </Button>
          )}
          {(english ? message.edited : message.stored) && (
            <span className={styles.atEnd}>
              <Button key={message.language} isDisabled={waiting || busy !== undefined} onPress={() => setRestoring(true)}>
                {english ? t('admin.settings.messages.restore') : t('admin.settings.messages.languageRemove', { language: languageName })}
              </Button>
            </span>
          )}
        </div>
        <p className={settings.recorded}>{t('admin.settings.recorded')}</p>
        <p className={settings.recorded}>{email ? t('admin.settings.messages.testTo', { email }) : t('admin.settings.messages.testToYou')}</p>
        <TestEmailAnswer tested={tested} />
      </div>
      {restoring && !english && (
        <Confirm title={t('admin.settings.messages.languageRemoveTitle', { title: message.title, language: languageName })} confirm={t('admin.settings.messages.languageRemoveConfirm')} run={restore} onClose={() => setRestoring(false)}>
          <p className={page.line}>{t('admin.settings.messages.languageRemoveLine', { language: languageName })}</p>
        </Confirm>
      )}
      {restoring && english && (
        <Confirm title={t('admin.settings.messages.restoreTitle', { title: message.title })} confirm={t('admin.settings.messages.restore')} run={restore} onClose={() => setRestoring(false)}>
          <p className={page.line}>{t('admin.settings.messages.restoreLine')}</p>
        </Confirm>
      )}
    </form>
  )
}

/** What's wrong with a field, each sentence on a line of its own, under the field that's described by it */
function FieldProblems({ id, problems }: { id: string; problems: string[] }) {
  if (problems.length === 0) return null
  return (
    <span id={id} className={`${settings.error} ${styles.problems}`}>
      {problems.map((problem, index) => (
        <span key={index}>{problem}</span>
      ))}
    </span>
  )
}
