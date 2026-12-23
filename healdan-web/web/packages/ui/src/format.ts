// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

// Dates come from the server as ISO instants and show in the browser's locale and time zone.
function sameDay(a: Date, b: Date): boolean {
  return a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate()
}

// A value that isn't a date shows as nothing rather than breaking the list around it.
// Today's dates show the time ("9:42 AM"), any other day the date ("Sep 29, 2026").
export function formatDate(iso: string): string {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  if (sameDay(date, new Date())) {
    return new Intl.DateTimeFormat(undefined, { hour: 'numeric', minute: '2-digit' }).format(date)
  }
  return new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', year: 'numeric' }).format(date)
}

/** A day with no time, as 2026-11-02, shown in the person's style ("Nov 2, 2026") whichever day it is today and in whatever time zone. */
export function formatDay(day: string): string {
  const parts = /^(\d{4})-(\d{2})-(\d{2})$/.exec(day)
  if (!parts) return ''
  // Built from its parts in the local zone, so the zone can't move it to the day before or after
  const date = new Date(Number(parts[1]), Number(parts[2]) - 1, Number(parts[3]))
  return new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', year: 'numeric' }).format(date)
}

export function formatDateTime(iso: string): string {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  return new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(date)
}

/**
 * A date and its time apart, as formatDateTime writes them, for a sentence that puts words between: "locked it on Nov 7,
 * 2026 at 10:14 AM". Nothing for a value that isn't a date.
 */
export function formatDateAndTime(iso: string): { date: string; time: string } | undefined {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return undefined
  return {
    date: new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' }).format(date),
    time: new Intl.DateTimeFormat(undefined, { timeStyle: 'short' }).format(date),
  }
}

/** Healdan's numbering: 2.0 is version 2, and 2.1 a snapshot on its timeline. */
export function formatVersion(version: string): string {
  return version.endsWith('.0') ? version.slice(0, -2) : version
}

const lists = new Intl.ListFormat('en-US', { type: 'conjunction', style: 'narrow' })

/** Values in a line, as US English lists them narrowly: "Word, PDF, Excel". */
export function formatList(values: string[]): string {
  return lists.format(values)
}

const counts = new Intl.NumberFormat('en-US')

/** A count as US English groups it, as every count the apps show is: "1,234". A doc # is never one. */
export function formatCount(count: number): string {
  return counts.format(count)
}

const numbers = new Intl.NumberFormat('en-US', { maximumFractionDigits: 20 })

/** A decimal number written as text, grouped as a count is ("1,250.5"). It keeps digits that a JavaScript number would lose, up to 20 decimal places, and rounds to those. */
export function formatNumber(number: string): string {
  // Intl reads a number's text exactly; its type takes only what the compiler can see is one
  return numbers.format(number as `${number}`)
}

const sizeUnits = ['B', 'KB', 'MB', 'GB', 'TB']

/** A file's size in the units people read: "512 B", "209 KB", "1.4 MB" (1,024-based: KB, MB and GB, in en-US like the app's counts). */
export function formatSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) return ''
  let value = bytes
  let unit = 0
  while (value >= 1024 && unit < sizeUnits.length - 1) {
    value /= 1024
    unit++
  }
  // Bytes are whole; the others keep a decimal under 10 ("1.4 MB") and are whole above ("209 KB")
  const digits = unit === 0 || value >= 10 ? 0 : 1
  return `${new Intl.NumberFormat('en-US', { maximumFractionDigits: digits }).format(value)} ${sizeUnits[unit]}`
}

/** A person's initials, as their avatar shows them: the first letters of their name's first and last words ("HA") */
export function initials(name: string): string {
  const letters = name.split(/\s+/).filter(Boolean).map((part) => [...part][0] ?? '')
  return (letters.length > 1 ? (letters[0] ?? '') + (letters[letters.length - 1] ?? '') : (letters[0] ?? '')).toUpperCase()
}
