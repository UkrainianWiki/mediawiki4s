// What a change of many rows at once would do, told before it is done: one value for the ticked
// rows, or a pasted column. Nothing here changes anything; the writes of a plan are what is then
// done, and only while each row and value are still as the plan found them.
import type { Field, ListConfig } from '../../config/lists.ts'
import { shownText } from '../checks.ts'
import { parseCoordinates } from '../coordinates.ts'
import type { Msg } from '../i18n/messages.ts'
import type { RowView, Write } from '../state/useList.ts'
import { trimmed, valueProblem } from '../wikitext/change.ts'
import { labelIn, monumentOf } from '../fields.ts'
import { settled } from './drafting.ts'
import { plain } from '../links.ts'

/** Why a row takes no value: rows are hidden in it, its markup is broken, or it is being written. */
export type Out = 'locked' | 'broken' | 'text'

export interface Given {
  msg: Msg
  config: ListConfig
  /** Every row of the page. */
  rows: readonly RowView[]
  /** The keys of the rows shown as their wikitext, broken or not. */
  asText: ReadonlySet<number>
  numberOf: (key: number) => number
  language?: string
}

/** A row's value as it is and as it would be. */
export interface Pair {
  key: number
  number: number
  id: string
  name: string
  field: string
  from: string
  to: string
}

interface Told {
  number: number
  text: string
}

interface Counted {
  writes: Write[]
  /** How many rows change. */
  rows: number
  /** Rows that have the value already. */
  same: number
  out: Record<Out, number[]>
}

export interface SetPlan extends Counted {
  /** Those of the changing rows that had another value. */
  replaced: Pair[]
  /** Rows that have a value and are left, only the empty being filled. */
  filled: number
  /** What was taken off the value. */
  told?: string
  /** Why the value cannot be written; nothing is then. */
  problem?: string
}

export interface PastePlan extends Counted {
  pairs: Pair[]
  byId: boolean
  lines: number
  /** The rows the lines are for, where they are not matched by id. */
  targets: number
  /** Lines and rows that are not the same number; nothing is then changed. */
  mismatch: boolean
  /** Lines, or values beside an id, with nothing in them. */
  empty: number
  unknown: string[]
  twicePage: string[]
  twiceText: string[]
  refused: Told[]
  told: Told[]
  error?: { kind: 'columns'; count: number } | { kind: 'not-ids'; text: string }
}

interface Cleaned {
  values: [string, string][]
  told?: string
  /** Why it cannot be written, in words. */
  problem?: string
}

const fieldOf = (config: ListConfig, name: string): Field =>
  config.fields.find(field => field.name === name)!

const labelOf = ({ config, language = 'en' }: Given, name: string): string =>
  labelIn(fieldOf(config, name).label, language, name)

/**
 * A value as the input of its field would take it. A pair of coordinates fills both fields, as it
 * does where they are typed.
 */
function cleaned(given: Given, name: string, raw: string): Cleaned {
  const { msg, config } = given
  const field = fieldOf(config, name)
  const lat = config.fields.find(one => one.kind === 'lat')?.name
  const lon = config.fields.find(one => one.kind === 'lon')?.name
  const point =
    (field.kind === 'lat' || field.kind === 'lon') && lat && lon ? parseCoordinates(raw) : null
  let made: Cleaned
  if (point) {
    const told = point.centre
      ? msg('coordinates-centre')
      : msg('bulk-point', raw.trim(), point.lat, point.lon)
    made = { values: [[lat!, point.lat], [lon!, point.lon]], told }
  } else {
    const { value, told } = settled(msg, field, raw, config.filePrefixes)
    made = { values: [[name, trimmed(value)]], ...(told !== undefined && { told }) }
  }
  for (const [to, value] of made.values) {
    const problem = valueProblem(value, config.templates)
    if (!problem) continue
    const label = labelOf(given, to)
    const text =
      problem === 'pipe'
        ? msg('finding-value-pipe', '{{!}}', label)
        : msg(`finding-value-${problem}`, label)
    return { ...made, problem: text }
  }
  return made
}

/** Why a row cannot take a value of these fields. */
function outOf(row: RowView, fields: string[], asText: ReadonlySet<number>): Out | undefined {
  if (row.problem) return 'broken'
  if (asText.has(row.key)) return 'text'
  const { locked } = row
  if (locked && fields.some(field => locked.fields?.has(field) ?? true)) return 'locked'
  return undefined
}

const none = (): Record<Out, number[]> => ({ locked: [], broken: [], text: [] })

function pairOf(given: Given, row: RowView, field: string, from: string, to: string): Pair {
  const { config } = given
  const name = config.fields.find(one => one.kind === 'text' && !config.idFields.includes(one.name))
  return {
    key: row.key,
    number: given.numberOf(row.key),
    id: monumentOf(row.values, config),
    name: plain(row.values.get(name?.name ?? '') ?? '', config.filePrefixes).split('\n')[0]!,
    field,
    from,
    to
  }
}

export function planSet(
  given: Given,
  {
    targets,
    field,
    value,
    onlyEmpty
  }: { targets: readonly RowView[]; field: string; value: string; onlyEmpty: boolean }
): SetPlan {
  const made = cleaned(given, field, value)
  const plan: SetPlan = {
    writes: [],
    rows: 0,
    same: 0,
    filled: 0,
    replaced: [],
    out: none(),
    ...(made.told !== undefined && { told: made.told }),
    ...(made.problem !== undefined && { problem: made.problem })
  }
  const fields = made.values.map(([name]) => name)
  for (const row of targets) {
    const out = outOf(row, fields, given.asText)
    if (out) {
      plan.out[out].push(given.numberOf(row.key))
      continue
    }
    if (made.problem !== undefined) continue
    const changes = made.values
      .map(([name, to]) => ({ key: row.key, field: name, from: row.values.get(name) ?? '', to }))
      .filter(change => change.from !== change.to)
    if (changes.length === 0) plan.same += 1
    else if (onlyEmpty && fields.some(name => (row.values.get(name) ?? '') !== '')) plan.filled += 1
    else {
      plan.rows += 1
      plan.writes.push(...changes)
      for (const { field: name, from, to } of changes) {
        if (from !== '') plan.replaced.push(pairOf(given, row, name, from, to))
      }
    }
  }
  return plan
}

/** What one cell has and would have, filled or not: the whole of a pasted text as its value. */
export function planCell(
  given: Given,
  { row, field, value }: { row: RowView; field: string; value: string }
): SetPlan {
  const plan = planSet(given, { targets: [row], field, value, onlyEmpty: false })
  const replaced = plan.writes.map(write =>
    pairOf(given, row, write.field, write.from, write.to)
  )
  return { ...plan, replaced }
}

/** Each value that stands more than once. */
function repeated(values: string[]): Set<string> {
  const seen = new Set<string>()
  const twice = new Set<string>()
  for (const value of values) (seen.has(value) ? twice : seen).add(value)
  return twice
}

export function planPaste(
  given: Given,
  { targets, field, lines }: { targets: readonly RowView[]; field: string; lines: string[][] }
): PastePlan {
  const { config } = given
  const plan: PastePlan = {
    writes: [],
    rows: 0,
    same: 0,
    out: none(),
    pairs: [],
    byId: false,
    lines: lines.length,
    targets: targets.length,
    mismatch: false,
    empty: 0,
    unknown: [],
    twicePage: [],
    twiceText: [],
    refused: [],
    told: []
  }
  const count = Math.max(0, ...lines.map(line => line.length))
  if (count > 2) return { ...plan, error: { kind: 'columns', count } }

  /** A value's turn with its row: it is cleaned, and written where it can be. */
  const give = (row: RowView, raw: string): void => {
    const number = given.numberOf(row.key)
    const made = cleaned(given, field, raw)
    const fields = made.values.map(([name]) => name)
    const out = outOf(row, fields, given.asText)
    if (out) return void plan.out[out].push(number)
    if (made.problem !== undefined) return void plan.refused.push({ number, text: made.problem })
    if (made.told !== undefined) plan.told.push({ number, text: made.told })
    let changed = false
    for (const [name, to] of made.values) {
      const from = row.values.get(name) ?? ''
      if (from === to) continue
      changed = true
      plan.writes.push({ key: row.key, field: name, from, to })
      plan.pairs.push(pairOf(given, row, name, from, to))
    }
    if (changed) plan.rows += 1
    else plan.same += 1
  }

  if (count === 2) {
    const byId = new Map<string, RowView[]>()
    for (const row of given.rows) {
      const id = monumentOf(row.values, config)
      if (id !== '') byId.set(id, [...(byId.get(id) ?? []), row])
    }
    const pattern = config.idPattern === undefined ? undefined : new RegExp(config.idPattern)
    const filled = lines.filter(line => line.some(cell => cell.trim() !== ''))
    const not = filled.find(line => {
      const id = shownText(line[0]!)
      return !byId.has(id) && !pattern?.test(id)
    })
    if (not) return { ...plan, error: { kind: 'not-ids', text: not[0]!.trim() } }
    plan.byId = true
    plan.empty = lines.length - filled.length
    const ids = filled.map(line => shownText(line[0]!))
    const inText = repeated(ids)
    plan.twiceText = [...inText]
    const told = new Set<string>()
    for (const [at, id] of ids.entries()) {
      const found = byId.get(id)
      if (!found) {
        if (!told.has(id)) plan.unknown.push(id)
        told.add(id)
      } else if (found.length > 1) {
        if (!plan.twicePage.includes(id)) plan.twicePage.push(id)
      } else if (!inText.has(id)) {
        const value = filled[at]![1] ?? ''
        if (value.trim() === '') plan.empty += 1
        else give(found[0]!, value)
      }
    }
    return plan
  }

  plan.mismatch = lines.length !== targets.length
  for (const [at, row] of targets.entries()) {
    const value = lines[at]?.[0]
    if (value === undefined) break
    if (value.trim() === '') plan.empty += 1
    else give(row, value)
  }
  // The pairs there are stay shown, for the person to see where the lines went astray.
  if (plan.mismatch) return { ...plan, writes: [], rows: 0 }
  return plan
}
