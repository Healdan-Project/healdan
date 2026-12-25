// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useNavigate, useRouter, useSearch } from '@tanstack/react-router'
import { useMemo, useState } from 'react'
import { isDay, type PropertyColumn, type PropertyFilterValue } from '@healdan/shell'
import { scopeOf } from '../search/scopes'
import { offeredFilters, propertyParams, readPropertyFilters, replaceProperties } from './propertyFilters'

/** The file kinds the API's `type` takes (not `folder`, which lists subfolders alone). */
export const fileTypes = ['word', 'excel', 'powerpoint', 'pdf', 'email', 'opendocument', 'picture', 'other'] as const
export const datePresets = ['today', '7d', '30d', 'year'] as const
export type DatePreset = (typeof datePresets)[number]

/** The filters that take several values, which the address repeats: ?type=pdf&type=word. */
export const multiFilters = ['type', 'author', 'class', 'client', 'matter'] as const
export type MultiFilter = (typeof multiFilters)[number]

/** What can be dropped from the chips: each of the multi-valued filters, and the edit date as one. */
export type FilterKind = MultiFilter | 'edited'

export interface Filters {
  type: string[]
  author: string[]
  class: string[]
  client: string[]
  matter: string[]
  edited?: DatePreset
  /** A range of days, as 2026-11-02; the API reads them, and Today, in the zone `filterParams` sends */
  from?: string
  to?: string
  /** The filters by custom property, by column id (`p.supplier`): only those the folder or the search offers, as they are sent */
  properties: Record<string, PropertyFilterValue>
}

/** The filters the address holds under their own names; a property's are under its column id */
export type BuiltInFilters = Omit<Filters, 'properties'>

export const noFilters: Filters = { type: [], author: [], class: [], client: [], matter: [], properties: {} }

// Trimmed, as the API trims them, so a blank value (?author=%20), which it refuses, is left out like an empty one
function listOf(value: unknown): string[] {
  const all = Array.isArray(value) ? value : [value]
  return [...new Set(all.filter((one): one is string => typeof one === 'string').map((one) => one.trim()).filter((one) => one !== ''))]
}

// What the API would refuse with a 400 never goes to it: a pasted address with a client that isn't a number just
// leaves that filter out, rather than turning the list into an error.
const accepts: Record<MultiFilter, (value: string) => boolean> = {
  type: (value) => fileTypes.some((kind) => kind === value),
  author: () => true,
  class: () => true,
  client: (value) => /^\d{1,18}$/.test(value),
  matter: (value) => /^\d{1,18}\.\d{1,18}$/.test(value),
}

/**
 * The filters an address holds; whatever is no filter, or no value the API takes, is left out, as is a filter by a
 * property that isn't one of `columns`, those the folder or the search offers; there are none until it's known which.
 */
export function readFilters(search: Record<string, unknown>, columns: PropertyColumn[] = []): Filters {
  const filters: Filters = { ...noFilters, properties: offeredFilters(readPropertyFilters(search), columns) }
  for (const name of multiFilters) filters[name] = listOf(search[name]).filter(accepts[name])
  const from = isDay(search.from) ? search.from : undefined
  let to = isDay(search.to) ? search.to : undefined
  // The API refuses a range that ends before it starts
  if (from && to && from > to) to = undefined
  if (from || to) {
    filters.from = from
    filters.to = to
  } else {
    // A preset can't go with a range; the range wins in an address that holds both, so the API never sees both.
    const preset = datePresets.find((one) => one === search.edited)
    if (preset) filters.edited = preset
  }
  return filters
}

/**
 * How many filters are in use: each kind of filter once, however many values it has, the edit date once, and each
 * property of `columns` once.
 */
export function activeCount(filters: Filters, columns: PropertyColumn[]): number {
  const edited = filters.edited || filters.from || filters.to ? 1 : 0
  return multiFilters.filter((name) => filters[name].length > 0).length + edited + columns.filter(({ id }) => filters.properties[id]).length
}

/** The browser's time zone, as an IANA id such as Europe/London; undefined in a browser that can't say. */
export function browserZone(): string | undefined {
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone
  return zone ? zone : undefined
}

/**
 * The filters as the API's query takes them, with the browser's time zone, which the server cuts Today and the days of
 * a range in: the dates the list shows are in it too (spec section 5, R90).
 */
export function filterParams(filters: Filters): Record<string, string | string[]> {
  const params: Record<string, string | string[]> = {}
  for (const name of multiFilters) if (filters[name].length > 0) params[name] = filters[name]
  if (filters.edited) params.edited = filters.edited
  if (filters.from) params.from = filters.from
  if (filters.to) params.to = filters.to
  Object.assign(params, propertyParams(filters.properties))
  const zone = browserZone()
  if (zone) params.zone = zone
  return params
}

/**
 * The address's built-in filters, for what the route validates; empty ones are left out so the address stays short. The
 * properties' are kept with `propertySearch`.
 */
export function filterSearch(search: Record<string, unknown>): Partial<BuiltInFilters> {
  const filters = readFilters(search)
  const out: Partial<BuiltInFilters> = {}
  for (const name of multiFilters) if (filters[name].length > 0) out[name] = filters[name]
  if (filters.edited) out.edited = filters.edited
  if (filters.from) out.from = filters.from
  if (filters.to) out.to = filters.to
  return out
}

const cleared: Record<FilterKind, Partial<Record<keyof BuiltInFilters, undefined>>> = {
  type: { type: undefined },
  author: { author: undefined },
  class: { class: undefined },
  client: { client: undefined },
  matter: { matter: undefined },
  edited: { edited: undefined, from: undefined, to: undefined },
}

const isFilterKind = (kind: string): kind is FilterKind => Object.hasOwn(cleared, kind)

// What tells one page from another: the path (the first change takes a slash off its end, and it's the same page still), and
// a search's words and scope, as the search route tells one search's view from the next by them
function pageOf({ pathname, search }: { pathname: string; search: Record<string, unknown> }): string {
  return JSON.stringify([pathname.replace(/\/+$/, ''), scopeOf(search.scope), search.q || undefined])
}

// One array for every render, so what is made from it is made once
const NO_COLUMNS: PropertyColumn[] = []

export interface UseFiltersOptions {
  /** While `columns` are asked for: the last ones, which are drawn until then */
  shown?: PropertyColumn[]
  /** `columns` couldn't be had, and are none: the address keeps its filters by property, whatever changes, for the next try */
  failed?: boolean
  /** The ticked Classes decide `columns`, as in a search: a change of Class can't tell which filters the next ones offer */
  byClass?: boolean
}

export interface UseFilters {
  /** The filters to send */
  filters: Filters
  /** The filters to draw: `filters`, but while the columns are asked for with those of the last ones (`shown`) too */
  drawn: Filters
  /** How many of `drawn` are in use */
  active: number
  /**
   * The address holds a filter by a property, and it isn't known yet which are offered: nothing that takes the filters is
   * asked for until it is, as the filters are not all known
   */
  waiting: boolean
  /**
   * Sets some of the filters (an empty list or undefined drops one) and keeps the rest of the address. `properties` is a
   * patch too: each property in it gets the whole filter given ({} drops it), and the others keep theirs. A value the API
   * would refuse, and a property that isn't offered, leave the address, once it's known what is offered.
   */
  change: (patch: Partial<Filters>) => void
  /** Drops one filter: a built-in one by its kind, a property's by its column id */
  remove: (kind: string) => void
  clear: () => void
  /** How many times `clear` was called, for the fields that hold what was typed and not yet sent */
  clears: number
}

/**
 * The filters in the address (?type=pdf&author=pnair&edited=7d), which Back, bookmarks and pasted links keep (spec section
 * 10.1). `columns` are the properties the folder, or a search with its ticked Classes, offers, and undefined until that is
 * known.
 */
export function useFilters(columns: PropertyColumn[] | undefined, { shown = NO_COLUMNS, failed = false, byClass = false }: UseFiltersOptions = {}): UseFilters {
  const search: Record<string, unknown> = useSearch({ strict: false })
  const navigate = useNavigate()
  const router = useRouter()
  // The page the filters are of. What was typed is sent as its panel closes, which may be because the page was left.
  const [page] = useState(() => pageOf(router.latestLocation))
  const filters = useMemo(() => readFilters(search, columns), [search, columns])
  const drawnColumns = columns ?? shown
  const drawn = useMemo(() => (columns ? filters : readFilters(search, drawnColumns)), [filters, search, columns, drawnColumns])
  const waiting = columns === undefined && Object.keys(readPropertyFilters(search)).length > 0
  const [clears, setClears] = useState(0)

  function change({ properties, ...patch }: Partial<Filters>) {
    // Another page's address never takes this one's filters
    if (pageOf(router.latestLocation) !== page) return
    const next: Record<string, unknown> = {}
    for (const [name, value] of Object.entries(patch)) next[name] = Array.isArray(value) && value.length === 0 ? undefined : value
    // A preset and a range are alternatives
    if (patch.edited) Object.assign(next, { from: undefined, to: undefined })
    if (patch.from || patch.to) Object.assign(next, { edited: undefined })
    // From the address as it is when it changes, so two changes at once both hold
    void navigate({
      to: '.',
      replace: true,
      search: (prev) => {
        const read = readPropertyFilters(prev)
        if (!columns || failed || (byClass && 'class' in patch)) return { ...prev, ...next, ...replaceProperties(prev, { ...read, ...properties }) }
        // Cut to those in use before the change too, so one past the tenth doesn't take the place of one that goes
        return { ...prev, ...next, ...replaceProperties(prev, offeredFilters({ ...offeredFilters(read, columns), ...properties }, columns)) }
      },
    })
  }

  function clear() {
    setClears((count) => count + 1)
    const none: Record<string, undefined> = Object.assign({}, ...Object.values(cleared))
    void navigate({ to: '.', replace: true, search: (prev) => ({ ...prev, ...none, ...replaceProperties(prev, {}) }) })
  }

  return {
    filters,
    drawn,
    active: activeCount(drawn, drawnColumns),
    waiting,
    change,
    remove: (kind) => change(isFilterKind(kind) ? cleared[kind] : { properties: { [kind]: {} } }),
    clear,
    clears,
  }
}
