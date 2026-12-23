// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useEffectEvent, useState } from 'react'
import { TYPING_DELAY_MS } from '@healdan/shell'
import { isFilterNumber, isReversedNumbers, offeredFilters, type PropertyColumn, type PropertyFilterValue } from './propertyFilters'

/** What a Text's or a Number's fields hold, as typed */
export interface TypedDraft {
  text?: string
  min?: string
  max?: string
}

export interface TypedProblems {
  min?: 'invalid'
  max?: 'invalid' | 'reversed'
}

const keyOf = ({ text, min, max }: TypedDraft) => JSON.stringify([text ?? '', min ?? '', max ?? ''])

// A number may be typed as the closed row shows it, 2,000, which the API doesn't take
const ungrouped = (number: string | undefined) => (number !== undefined && /^\s*-?\d{1,3}(?:,\d{3})+(?:\.\d*)?\s*$/.test(number) ? number.replaceAll(',', '') : number)

const plain = ({ text, min, max }: TypedDraft): TypedDraft => ({ text, min: ungrouped(min), max: ungrouped(max) })

function problemsOf(draft: TypedDraft): TypedProblems {
  const { min = '', max = '' } = plain(draft)
  const wrong = (number: string) => number.trim() !== '' && !isFilterNumber(number)
  return {
    min: wrong(min) ? 'invalid' : undefined,
    max: wrong(max) ? 'invalid' : isReversedNumbers(min, max) ? 'reversed' : undefined,
  }
}

/**
 * A property's filter that is typed. What is typed shows as typed, and is sent once the typing pauses or at `apply`
 * (Enter), or as the panel closes, as the API takes it; a number that is none, or a range that ends before it starts,
 * isn't sent, and is a problem once the typing has paused on it. When the filter changes from outside (a chip's ×, Clear
 * All) the fields follow it, and what was waiting to be sent goes. What was never sent isn't in the address to go from it,
 * so Clear All says so itself: `clears` is how many times it was pressed. While `locked` nothing is sent.
 */
export function useTypedFilter(column: PropertyColumn, value: PropertyFilterValue | undefined, locked: boolean, clears: number, send: (value: PropertyFilterValue) => void) {
  const [draft, setDraft] = useState<TypedDraft>(value ?? {})
  // The draft when the typing last paused
  const [judged, setJudged] = useState(draft)
  const key = keyOf(value ?? {})
  // What was last sent, and what the address was when last drawn
  const [sent, setSent] = useState(key)
  const [seen, setSeen] = useState(key)
  if (key !== seen) {
    setSeen(key)
    if (key !== sent) {
      setSent(key)
      setDraft(value ?? {})
      setJudged(value ?? {})
    }
  }
  const [cleared, setCleared] = useState(clears)
  if (clears !== cleared) {
    const none: TypedDraft = {}
    setCleared(clears)
    setSent(keyOf(none))
    setDraft(none)
    setJudged(none)
  }

  function apply() {
    if (locked) return
    setJudged(draft)
    const { min, max } = problemsOf(draft)
    if (min || max) return
    const next = offeredFilters({ [column.id]: plain(draft) }, [column])[column.id] ?? {}
    if (keyOf(next) === sent) return
    setSent(keyOf(next))
    send(next)
  }

  const paused = useEffectEvent(apply)
  useEffect(() => {
    if (draft === judged || locked) return
    const timer = setTimeout(() => paused(), TYPING_DELAY_MS)
    return () => clearTimeout(timer)
  }, [draft, judged, locked])

  // The panel may close before the typing has paused
  const closed = useEffectEvent(() => {
    if (draft !== judged) apply()
  })
  useEffect(() => () => closed(), [])

  // Shown only once the typing has paused on it, and gone as soon as it's put right
  const [now, then] = [problemsOf(draft), problemsOf(judged)]
  const problems: TypedProblems = { min: now.min && then.min, max: then.max && now.max }
  return { draft, type: setDraft, apply, problems }
}
