// Settling the conflicts that reapplying left: the person's change is made after all, or dropped.
import {
  applyChanges,
  ChangeError,
  takesAt,
  type Change,
  type Layout,
  type Place
} from '../wikitext/change.ts'
import { valueOf } from '../wikitext/page.ts'
import type { Conflict } from '../wikitext/reapply.ts'
import { setValue, type Entry, type Sheet } from './rows.ts'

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
  /** 'mine' needs the row first, one of these rows of the page as it is now. */
  | { kind: 'needs-row'; candidates: number[] }
  /** 'mine' needs a place first, in one of these tables. */
  | { kind: 'needs-place'; tables: number[] }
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

/** The change that the choice makes of one that has none yet, or what is still needed. */
function chosen(sheet: Sheet, pending: Pending, choice?: Choice): Change | Resolution | Pending {
  const { conflict } = pending
  const { change, candidates, tables, row } = conflict
  const { page } = sheet
  // A moved row that is not known yet is chosen before its place.
  const unknownRow =
    change.kind === 'set' ||
    change.kind === 'delete' ||
    (change.kind === 'move' && row === undefined)
  if (candidates && choice && 'row' in choice && candidates.includes(choice.row)) {
    const at = choice.row
    if (change.kind === 'set') {
      return { ...change, row: at, from: valueOf(page.rows[at]!, change.field) }
    }
    if (change.kind === 'delete') return { ...change, row: at }
    if (unknownRow) {
      const places = page.tables
        .map((_, i) => i)
        .filter(i => takesAt(page, i, 'start') || takesAt(page, i, null))
      const next = { change, reason: 'which-section' as const, tables: places, row: at }
      return { ...pending, conflict: { ...next, was: conflict.was } }
    }
    const table = page.tables.findIndex(t => t.rows.includes(at))
    const placed = { ...change, after: at, table }
    return placed.kind === 'move' ? { ...placed, row: row! } : placed
  }
  if (candidates) return { kind: 'needs-row', candidates }
  if (!tables || change.kind === 'set' || change.kind === 'delete') return { kind: 'impossible' }
  if (!choice || !('table' in choice) || !tables.includes(choice.table)) {
    return { kind: 'needs-place', tables }
  }
  const placed = { ...change, after: choice.after, table: choice.table }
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

/**
 * Settles one conflict, and with it what waits because of it: 'mine' makes those changes too,
 * 'theirs' drops them. The state comes back only when it changes.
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
  // The row is now known and the place is asked for next.
  if ('conflict' in made) {
    const next = { entries, pending: pending.map(p => (p === own ? made : p)) }
    return { resolution: { kind: 'needs-place', tables: made.conflict.tables! }, next }
  }
  if (!isChange(made)) return { resolution: made }
  const settled = [own, ...dependents.filter(p => p.conflict.mine)]
  // The one they waited for comes last, since a delete takes the other changes of its row along.
  const changes = [...settled.slice(1).map(p => p.conflict.mine!), made]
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
  // What has nothing to insist on yet waits no more and is asked for by itself.
  const rest = without(settled).map(p => {
    if (!dependents.includes(p)) return p
    const { because: _, ...free } = p.conflict
    return { ...p, conflict: free }
  })
  return { resolution: done, next: { entries: after, pending: rest } }
}
