// Settling the conflicts that reapplying left: the person's change is made after all, or dropped.
import { shownText } from '../checks.ts'
import {
  applyChanges,
  ChangeError,
  takesAt,
  trimmed,
  type Change,
  type Layout,
  type Place
} from '../wikitext/change.ts'
import { placeholders, unchangeable, type RowRules } from '../wikitext/follow.ts'
import { valueOf, type Page } from '../wikitext/page.ts'
import type { Conflict } from '../wikitext/reapply.ts'
import { isDeleted, keyOf, setValue, type Entry, type Sheet } from './rows.ts'

export interface ListConflict extends Conflict {
  /**
   * The values of the change's row as the person saw it, since `change` speaks of the rows of an
   * older page than `row`, `candidates` and `tables` do. For an add, the values it would write.
   */
  was: ReadonlyMap<string, string>
}

/** A conflict and the revision that its change speaks of. */
export interface Pending {
  revision: number
  /** What tells the rows of the list apart, to see whether a set gives a taken id. */
  rules: RowRules
  conflict: ListConflict
}

export type Choice = { row: number } | { after: Place; table: number }

export type Resolution =
  /**
   * `stayed` are the changes that were answered and not made: each is still a conflict, to be found
   * by its `change`. One is 'value' where the row holds what the person did not see, 'id-taken'
   * where it would give another row's id, and is as it was where the page would refuse it.
   */
  | { kind: 'done'; stayed?: Change[] }
  /**
   * 'mine' needs the row first, one of these rows of the page as it is now. A row that was not found
   * for sure may be broken: choosing it answers 'needs-mending'.
   */
  | { kind: 'needs-row'; candidates: number[] }
  /** The chosen row cannot be changed as it is written; the conflict stays until it is mended. */
  | { kind: 'needs-mending'; row: number }
  /**
   * 'mine' needs a place first: in one of these tables, or, where `candidates` are given, after one
   * of those rows. Either choice will do.
   */
  | { kind: 'needs-place'; tables: number[]; candidates?: number[]; stayed?: Change[] }
  /** The person has removed the row meanwhile: nothing was made, and the conflict is dropped. */
  | { kind: 'removed' }
  /** The change it waits for is to be settled first. */
  | { kind: 'waits'; for: Change }
  /** The page does not take the change; the conflict stays. */
  | { kind: 'refused'; reason: ChangeError['reason'] }
  /** There is nothing to insist on, as for a row that is gone: only 'theirs' settles it. */
  | { kind: 'impossible' }
  | { kind: 'busy' }

export interface State {
  entries: Entry[]
  pending: Pending[]
}

export function refusalOf(
  sheet: Sheet,
  changes: Change[],
  layout: Layout
): ChangeError | undefined {
  try {
    applyChanges(sheet.page, changes, layout)
    return undefined
  } catch (error) {
    if (error instanceof ChangeError) return error
    throw error
  }
}

/** The entries with a change of this page made, as a person's own action would make it. */
export function withChange(
  sheet: Sheet,
  entries: Entry[],
  change: Change,
  order: string[],
  newKey: () => number
): Entry[] {
  if (change.kind === 'add') return [...entries, { change, key: newKey() }]
  if (change.kind === 'set') {
    const key = keyOf(sheet, change.row)
    return setValue(sheet, entries, order, key, change.field, change.to, change.source)
  }
  // A delete takes the row's other changes with it, a move only an earlier move of it.
  const others = entries.filter(
    ({ change: other }) =>
      other.kind === 'add' ||
      other.row !== change.row ||
      (change.kind === 'move' && other.kind !== 'move')
  )
  return [...others, { change }]
}

/**
 * Whether the candidates of a conflict are what the changed row itself may be. The reason tells,
 * not the fields: `row` is then a broken row beside them.
 */
const asksRow = ({ reason, candidates }: Conflict): boolean =>
  candidates !== undefined && (reason === 'which-row' || reason === 'row-gone')

/** Whether the row that a change is made to was not found, with or without rows that it may be. */
const rowLost = ({ change, reason, row, because }: Conflict): boolean =>
  because === undefined &&
  (reason === 'which-row' ||
    (reason === 'row-gone' &&
      (change.kind === 'set' || change.kind === 'delete' ||
        (change.kind === 'move' && row === undefined))))

/** The tables of the page that take a row at their start or their end. */
const openTables = (page: Sheet['page']): number[] =>
  page.tables.map((_, i) => i).filter(i => takesAt(page, i, 'start') || takesAt(page, i, null))

/** The change of the chosen row, or the conflict that then asks for its place. */
function onRow(sheet: Sheet, pending: Pending, at: number): Change | Resolution | Pending {
  const { change, was } = pending.conflict
  const { page } = sheet
  if (unchangeable(page).has(at)) return { kind: 'needs-mending', row: at }
  if (change.kind === 'set') {
    return { ...change, row: at, from: valueOf(page.rows[at]!, change.field) }
  }
  if (change.kind === 'delete') return { ...change, row: at }
  // A moved row that was not known is chosen before its place.
  const places = openTables(page)
  if (places.length === 0) return { kind: 'impossible' }
  const next = { change, reason: 'which-section' as const, tables: places, row: at, was }
  return { ...pending, conflict: next }
}

/** The change that the choice makes of one that has none yet, or what is still needed. */
function chosen(sheet: Sheet, pending: Pending, choice?: Choice): Change | Resolution | Pending {
  const { conflict } = pending
  const { change, candidates, tables, row } = conflict
  const { page } = sheet
  const picked =
    choice && 'row' in choice && candidates?.includes(choice.row) ? choice.row : undefined
  if (asksRow(conflict)) {
    if (picked === undefined) return { kind: 'needs-row', candidates: candidates! }
    return onRow(sheet, pending, picked)
  }
  // Else the place of an add or a move is chosen: a row to go after, or a table.
  if (!tables || change.kind === 'set' || change.kind === 'delete') return { kind: 'impossible' }
  let place: { after: Place; table: number }
  if (picked !== undefined) {
    place = { after: picked, table: page.tables.findIndex(t => t.rows.includes(picked)) }
  } else if (choice && 'table' in choice && tables.includes(choice.table)) place = choice
  else return { kind: 'needs-place', tables, ...(candidates && { candidates }) }
  const placed = { ...change, after: place.after, table: place.table }
  return placed.kind === 'move' ? { ...placed, row: row! } : placed
}

/** Tells a change from what is still needed for one, whose kinds are others. */
const isChange = (made: Change | Resolution): made is Change =>
  ['set', 'add', 'delete', 'move'].includes(made.kind)

/** The conflicts that wait for this one, and for those, and so on. */
function waiting(pending: Pending[], conflict: ListConflict): Pending[] {
  return pending
    .filter(other => other.conflict.because === conflict.change)
    .flatMap(other => [other, ...waiting(pending, other.conflict)])
}

/** The other conflicts of the same row of the same page that `asks` holds for. */
function ofSameRow(pending: Pending[], own: Pending, asks: (c: Conflict) => boolean): Pending[] {
  const { change } = own.conflict
  if (change.kind === 'add') return []
  return pending.filter(
    ({ revision, conflict }) =>
      conflict !== own.conflict &&
      revision === own.revision &&
      asks(conflict) &&
      conflict.change.kind !== 'add' &&
      conflict.change.row === change.row
  )
}

/**
 * The other conflicts that one answer goes for: 'theirs' drops what waits for this one, and of a
 * row that was not found every change that waits for that row; choosing row `at` chooses it for
 * each change of the row that asks for it.
 */
function alongside(pending: Pending[], own: Pending, side: 'mine' | 'theirs', at?: number) {
  if (side === 'mine') {
    return at === undefined
      ? []
      : ofSameRow(pending, own, c => asksRow(c) && c.candidates!.includes(at))
  }
  const same = rowLost(own.conflict) ? ofSameRow(pending, own, rowLost) : []
  return [...same, ...[own, ...same].flatMap(p => waiting(pending, p.conflict))]
}

/** The changes that some answer to the conflict settles beside its own. */
export function changesAlong(pending: Pending[], conflict: Conflict): Change[] {
  const own = pending.find(p => p.conflict === conflict)
  if (!own) return []
  const rows = asksRow(own.conflict) ? own.conflict.candidates! : []
  const all = [
    ...alongside(pending, own, 'theirs'),
    ...rows.flatMap(at => alongside(pending, own, 'mine', at))
  ]
  return [...new Set(all)].map(p => p.conflict.change)
}

/** What the row has in the field, as the changes made already leave it. */
function current(sheet: Sheet, entries: Entry[], row: number, field: string): string {
  for (const { change } of entries) {
    if (change.kind === 'set' && change.row === row && change.field === field) return change.to
  }
  return valueOf(sheet.page.rows[row]!, field)
}

/** What one answer is about to do, by which it is judged whether an id is taken. */
interface Planned {
  /** The values that its sets give, by row and field. */
  values: Map<string, string>
  /** The rows that it removes. */
  removed: Set<number>
}

const cell = (row: number, field: string): string => JSON.stringify([row, field])

function plannedOf(changes: Change[]): Planned {
  const planned: Planned = { values: new Map(), removed: new Set() }
  for (const change of changes) {
    if (change.kind === 'set') planned.values.set(cell(change.row, change.field), change.to)
    else if (change.kind === 'delete') planned.removed.add(change.row)
  }
  return planned
}

/**
 * The conflict that a set becomes instead of being made: where the row holds a value that the person
 * has not seen, or where the set would give the id of another row. What the same answer does counts:
 * the parts of an id are judged together, and an id that it frees is not taken.
 */
function held(
  sheet: Sheet,
  entries: Entry[],
  pending: Pending,
  made: Change,
  planned: Planned
): Pending | undefined {
  if (made.kind !== 'set') return undefined
  const { conflict, rules } = pending
  const { change, mine, reason, now, was } = conflict
  if (change.kind !== 'set') return undefined
  const { row, field } = made
  const to = trimmed(made.to)
  const has = current(sheet, entries, row, field)
  if (has === to) return undefined
  // Over what the person saw: the value the question named, else that of the change.
  const named = reason === 'value' ? now : undefined
  const seen = named ?? (mine?.kind === 'set' ? mine.from : change.from)
  const again = { ...made, from: valueOf(sheet.page.rows[row]!, field) }
  const asked = (next: 'value' | 'id-taken', told: string): Pending => ({
    ...pending,
    conflict: { change, reason: next, now: told, row, mine: again, was }
  })
  if (has !== seen) return asked('value', has)
  // 'mine' of a taken id is made, the person having been told.
  if (reason === 'id-taken' || !rules.idFields.includes(field)) return undefined
  const idsOf = (at: number): string[] =>
    rules.idFields.map(f =>
      shownText(planned.values.get(cell(at, f)) ?? current(sheet, entries, at, f))
    )
  const ids = idsOf(row)
  if (ids.every(id => id === '') || placeholders(rules, [sheet.page])(ids)) return undefined
  const taken = sheet.page.rows.some(
    other =>
      other.index !== row &&
      !isDeleted(entries, other.index) &&
      !planned.removed.has(other.index) &&
      idsOf(other.index).every((id, i) => id === ids[i])
  )
  return taken ? asked('id-taken', ids.filter(id => id !== '').join(' ')) : undefined
}

/** What one answer makes, settles and leaves asked. */
interface Outcome {
  settled: Pending[]
  /** What those that waited for it make, to be made before it. */
  freed: Change[]
  answered?: Change
  /** The conflicts that are asked anew, by the ones they take the place of. */
  replaced: [Pending, Pending][]
}

/**
 * Settles one conflict, and with it what waits because of it: 'mine' makes those changes too,
 * 'theirs' drops them. A row chosen for one change is chosen for every change of that row that asks
 * for it, and 'theirs' of a row that was not found drops every change that waits for that row. No
 * value that the person has not seen is written over: see `held`. The state comes back only when it
 * changes.
 */
export function settle(
  sheet: Sheet,
  state: State,
  conflict: Conflict,
  side: 'mine' | 'theirs',
  choice: Choice | undefined,
  layout: Layout,
  newKey: () => number
): { resolution: Resolution; next?: State } {
  const { entries, pending } = state
  const own = pending.find(p => p.conflict === conflict)
  if (!own) return { resolution: { kind: 'impossible' } }
  const without = (settled: Pending[]): Pending[] => pending.filter(p => !settled.includes(p))
  const done: Resolution = { kind: 'done' }
  if (side === 'theirs') {
    const all = [own, ...alongside(pending, own, 'theirs')]
    return { resolution: done, next: { entries, pending: without(all) } }
  }
  const { because } = own.conflict
  if (because && pending.some(p => p.conflict.change === because)) {
    return { resolution: { kind: 'waits', for: because } }
  }
  const made = own.conflict.mine ?? chosen(sheet, own, choice)
  if (!('conflict' in made) && !isChange(made)) return { resolution: made }
  /** The row of the page that was chosen, when that was the question. */
  const at =
    asksRow(own.conflict) && choice && 'row' in choice ? choice.row : undefined
  const siblings = alongside(pending, own, 'mine', at)
  /** Those left, of which what waited for a settled one waits no more and is asked for by itself. */
  const release = (settled: Pending[]): Pending[] =>
    without(settled).map(p => {
      if (!settled.some(s => s.conflict.change === p.conflict.because)) return p
      const { because: _, ...free } = p.conflict
      return { ...p, conflict: free }
    })
  // A set or a move of a row that the person has removed since makes nothing.
  const changesRow = ({ conflict: { change } }: Pending): boolean =>
    change.kind === 'set' || change.kind === 'move'
  const target = at ?? ('row' in made ? made.row : undefined)
  if (changesRow(own) && target !== undefined && isDeleted(entries, target)) {
    const gone = [own, ...siblings.filter(changesRow)]
    return { resolution: { kind: 'removed' }, next: { entries, pending: release(gone) } }
  }

  // In the order the changes were made in.
  const answers = pending
    .filter(p => p === own || siblings.includes(p))
    .map(of => ({ of, made: of === own ? made : chosen(sheet, of, choice) }))
  const planned = plannedOf(
    answers.flatMap(({ of, made }) => [
      ...('conflict' in made || !isChange(made) ? [] : [made]),
      ...waiting(pending, of.conflict).flatMap(p => p.conflict.mine ?? [])
    ])
  )

  function outcomeOf(of: Pending, made: Change, list: Entry[]): Outcome {
    const asked = held(sheet, list, of, made, planned)
    if (asked) return { settled: [], freed: [], replaced: [[of, asked]] }
    const outcome: Outcome = { settled: [of], freed: [], answered: made, replaced: [] }
    // Those that wait come after what they wait for, so one held keeps its own waiting.
    for (const waiter of waiting(pending, of.conflict)) {
      const { mine, because } = waiter.conflict
      if (!mine || !outcome.settled.some(p => p.conflict.change === because)) continue
      const instead = held(sheet, list, waiter, mine, planned)
      if (instead) outcome.replaced.push([waiter, instead])
      else {
        outcome.settled.push(waiter)
        outcome.freed.push(mine)
      }
    }
    return outcome
  }

  // What they waited for comes last, a delete last of all, since it takes the other changes of its
  // row along.
  const isDelete = (change: Change): number => (change.kind === 'delete' ? 1 : 0)
  const changesOf = (outcomes: Outcome[]): Change[] => [
    ...outcomes.flatMap(o => o.freed),
    ...outcomes
      .flatMap(o => (o.answered ? [o.answered] : []))
      .sort((a, b) => isDelete(a) - isDelete(b))
  ]
  const apply = (changes: Change[]): Entry[] =>
    changes.reduce(
      (list, change) => withChange(sheet, list, change, layout.order, newKey),
      entries
    )
  const all = (list: Entry[]): Change[] => list.map(entry => entry.change)
  // Its own changes by themselves, so that an earlier refusal elsewhere does not hide theirs.
  const refusalWith = (changes: Change[]): ChangeError | undefined =>
    refusalOf(sheet, changes, layout) ??
    (refusalOf(sheet, all(entries), layout)
      ? undefined
      : refusalOf(sheet, all(apply(changes)), layout))

  const outcomes = new Map<Pending, Outcome>()
  const asked = new Map<Pending, Pending>()
  const stayed: Change[] = []
  // The one asked about goes first: what the page refuses of it is the answer.
  const ownFirst = [...answers].sort((a, b) => Number(b.of === own) - Number(a.of === own))
  for (const { of, made } of ownFirst) {
    // A moved row whose place is asked for next; or nothing to be made of it.
    if ('conflict' in made) asked.set(of, made)
    if ('conflict' in made || !isChange(made)) continue
    const so = [...outcomes.values()]
    const outcome = outcomeOf(of, made, apply(changesOf(so)))
    const refused = refusalWith(changesOf([...so, outcome]))
    if (refused) {
      if (of === own) return { resolution: { kind: 'refused', reason: refused.reason } }
      stayed.push(of.conflict.change)
      continue
    }
    outcomes.set(of, outcome)
    for (const [from, to] of outcome.replaced) {
      asked.set(from, to)
      stayed.push(from.conflict.change)
    }
  }
  const ordered = answers.flatMap(({ of }) => outcomes.get(of) ?? [])
  const after = apply(changesOf(ordered))
  const rest = release(ordered.flatMap(o => o.settled)).map(p => asked.get(p) ?? p)
  const told = stayed.length > 0 ? { stayed } : {}
  const resolution: Resolution =
    'conflict' in made
      ? { kind: 'needs-place', tables: made.conflict.tables!, ...told }
      : { kind: 'done', ...told }
  return { resolution, next: { entries: after, pending: rest } }
}

/**
 * The conflicts of a row once the person has mended it, `before` the page as it was. Those of a row
 * that could not be changed are asked anew: reapplying left them without a change to insist on. One
 * over a value of the row tells what the row holds now. Nothing is made here, so that the person
 * still answers each; the rest are as they were.
 */
export function mendedRow(sheet: Sheet, pending: Pending[], row: number, before: Page): Pending[] {
  const { page } = sheet
  if (unchangeable(page).has(row)) return pending
  return pending.map(p => {
    const { change, reason, mine, because, was, candidates } = p.conflict
    if (p.conflict.row !== row) return p
    // A row with the change's id that could not be chosen can be now. The person still says which.
    if (reason === 'which-row' && candidates) {
      const { row: _, ...rest } = p.conflict
      return { ...p, conflict: { ...rest, candidates: [row, ...candidates] } }
    }
    // A value in the way that the row did not hold is another of the person's changes: it stays.
    if (reason === 'value' && change.kind === 'set') {
      if (p.conflict.now !== valueOf(before.rows[row]!, change.field)) return p
      const now = valueOf(page.rows[row]!, change.field)
      const made = mine?.kind === 'set' ? { mine: { ...mine, from: now } } : {}
      return { ...p, conflict: { ...p.conflict, now, ...made } }
    }
    if (reason !== 'row-broken' || mine || because) return p
    const asked = (conflict: Omit<ListConflict, 'change' | 'row' | 'was'>): Pending => ({
      ...p,
      conflict: { ...conflict, change, row, was }
    })
    if (change.kind === 'set') {
      const now = valueOf(page.rows[row]!, change.field)
      return asked({ reason: 'value', now, mine: { ...change, row, from: now } })
    }
    if (change.kind === 'delete') return asked({ reason: 'value', mine: { ...change, row } })
    const tables = openTables(page)
    return change.kind === 'move' && tables.length > 0
      ? asked({ reason: 'which-section', tables })
      : p
  })
}
