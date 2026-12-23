// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { t, type Choice } from '@healdan/ui'

// The options of one group: what the server counted, then any ticked value it didn't (a filter from the address that
// nothing offers now), so every filter in use can be unticked here and none hides. Counts over only the most relevant
// matches (`partial`) can leave out a value that has matches further down, so one of those is shown with no count
// rather than a 0 that would be untrue.
export function choicesFor(
  offered: { value: string; label: string; count: number }[] | undefined,
  ticked: string[],
  label: (value: string) => string,
  partial: boolean,
): Choice[] {
  const choices: Choice[] = (offered ?? []).map(({ value, label, count }) => ({ value, label, count, name: t('filters.optionName', { label, count }) }))
  for (const value of ticked) {
    if (choices.some((choice) => choice.value === value)) continue
    // With counts known, an option they don't offer would leave none
    choices.push(offered && !partial ? { value, label: label(value), count: 0, name: t('filters.optionName', { label: label(value), count: 0 }) } : { value, label: label(value) })
  }
  return choices
}
