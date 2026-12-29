// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

/** A number as a person types one: digits, with at most one decimal point, and nothing else */
const TYPED_NUMBER = /^(\d+(\.\d*)?|\.\d+)$/

/**
 * A number as typed in a Settings page or Raise…: NaN for nothing, or for what isn't digits with at most one decimal
 * point, so a sign, an exponent, hex and a thousands comma, which `Number` would read, are no number here
 */
export function typedNumber(text: string): number {
  const trimmed = text.trim()
  return TYPED_NUMBER.test(trimmed) ? Number(trimmed) : NaN
}
