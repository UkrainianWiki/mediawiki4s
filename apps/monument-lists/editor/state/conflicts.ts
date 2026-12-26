// Settling the conflicts that reapplying left: the person's change is made after all, or dropped.
import {
  applyChanges,
  ChangeError,
  takesAt,
  type Change,
  type Layout,
  type Place
} from '../wikitext/change.ts'
import { unchangeable } from '../wikitext/follow.ts'
import { valueOf } from '../wikitext/page.ts'
import type { Conflict } from '../wikitext/reapply.ts'
import { isDeleted, setValue, type Entry, type Sheet } from './rows.ts'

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
  conflict: ListConflict
}

export type Choice = { row: number } | { after: Place; table: number }

export type Resolution =
  | { kind: 'done' }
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
  | { kind: 'needs-place'; tables: number[]; candidates?: number[] }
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
    const key = sheet.first + change.row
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
  const places = page.tables
    .map((_, i) => i)
    .filter(i => takesAt(page, i, 'start') || takesAt(page, i, null))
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

/** The others that ask which row the same row of the same page is, and offer the chosen one. */
function sameQuestion(pending: Pending[], own: Pending, at: number): Pending[] {
  const { change } = own.conflict
  if (change.kind === 'add') return []
  return pending.filter(
    ({ revision, conflict }) =>
      conflict !== own.conflict &&
      revision === own.revision &&
      asksRow(conflict) &&
      conflict.change.kind !== 'add' &&
      conflict.change.row === change.row &&
      conflict.candidates!.includes(at)
  )
}

/**
 * Settles one conflict, and with it what waits because of it: 'mine' makes those changes too,
 * 'theirs' drops them. A row chosen for one change is chosen for every change of that row that
 * asks for it. The state comes back only when it changes.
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
  const dependents = waiting(pending, own.conflict)
  const without = (settled: Pending[]): Pending[] => pending.filter(p => !settled.includes(p))
  const done: Resolution = { kind: 'done' }
  if (side === 'theirs') {
    return { resolution: done, next: { entries, pending: without([own, ...dependents]) } }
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
  const siblings = at === undefined ? [] : sameQuestion(pending, own, at)
  // In the order the changes were made in.
  const answers = pending
    .filter(p => p === own || siblings.includes(p))
    .map(of => ({ of, made: of === own ? made : chosen(sheet, of, choice) }))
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
  const settled: Pending[] = []
  const freed: Change[] = []
  const answered: Change[] = []
  /** The moves whose row is now known and whose place is asked for next. */
  const asked = new Map<Pending, Pending>()
  for (const { of, made } of answers) {
    if ('conflict' in made) asked.set(of, made)
    else if (isChange(made)) {
      const waited = waiting(pending, of.conflict).filter(p => p.conflict.mine)
      settled.push(of, ...waited)
      freed.push(...waited.map(p => p.conflict.mine!))
      answered.push(made)
    }
  }
  // What they waited for comes last, a delete last of all, since it takes the other changes of its
  // row along.
  const isDelete = (change: Change): number => (change.kind === 'delete' ? 1 : 0)
  const changes = [...freed, ...answered.sort((a, b) => isDelete(a) - isDelete(b))]
  const after = changes.reduce(
    (list, change) => withChange(sheet, list, change, layout.order, newKey),
    entries
  )
  const all = (list: Entry[]): Change[] => list.map(entry => entry.change)
  // Its own changes by themselves, so that an earlier refusal elsewhere does not hide theirs.
  const refused =
    refusalOf(sheet, changes, layout) ??
    (refusalOf(sheet, all(entries), layout) ? undefined : refusalOf(sheet, all(after), layout))
  if (refused) return { resolution: { kind: 'refused', reason: refused.reason } }
  // What has nothing to insist on yet stays, by itself.
  const rest = release(settled).map(p => asked.get(p) ?? p)
  const resolution: Resolution =
    'conflict' in made ? { kind: 'needs-place', tables: made.conflict.tables! } : done
  return { resolution, next: { entries: after, pending: rest } }
}
