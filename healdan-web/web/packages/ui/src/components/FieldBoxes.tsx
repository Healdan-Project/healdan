// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { ComponentPropsWithRef } from 'react'
import styles from './Fields.module.css'

// The boxes of TextField and SelectField alone, for a control whose label, hint and problem a page lays out itself, as a
// setting's row does: named by the page's own label, and otherwise what the browser's own takes

const boxed = (own: string | undefined, className: string | undefined) => [own, className].filter(Boolean).join(' ')

/** A one-line text box */
export function InputBox({ className, ...props }: ComponentPropsWithRef<'input'>) {
  return <input {...props} className={boxed(styles.input, className)} />
}

/** A text box of several lines */
export function TextAreaBox({ className, ...props }: ComponentPropsWithRef<'textarea'>) {
  return <textarea {...props} className={boxed(`${styles.input} ${styles.multiline}`, className)} />
}

/** A pick from a list */
export function SelectBox({ className, ...props }: ComponentPropsWithRef<'select'>) {
  return <select {...props} className={boxed(styles.input, className)} />
}
