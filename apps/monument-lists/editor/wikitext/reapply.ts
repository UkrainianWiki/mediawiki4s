// Reapplying changes made on one reading of a page to a newer one, which somebody else saved:
// every row of the old page is looked for in the new one, and a change is kept only where nothing
// it would undo or overwrite has happened there.
import { takesAt, trimmed, type Change, type Place } from './change.ts'
import {
  followThrough,
  placeholders,
  tableOf,
  unchangeable,
  type Found,
  type RowRules
} from './follow.ts'
import { valueOf, type Page, type Row } from './page.ts'

export type { RowRules }

/** A change of the old page that the new one does not take, and what it takes to settle it. */
export interface Conflict {
  /** As the person made it, on the old page. */
  change: Change
  /**
   * 'value': the field, or for a delete the row, was changed; 'id-taken': another row has the id
   * that an add or a set would give; 'row-gone': the row is not there, or, for a place in a
   * section, the page has no table that would take it; 'which-row' and 'which-section': the row, or
   * the table, must be chosen.
   */
  reason: 'value' | 'id-taken' | 'row-gone' | 'which-row' | 'which-section'
  /** The value that the field has on the new page, or the id that is taken. */
  now?: string
  /** The row of the change on the new page, when it is known. */
  row?: number
  /**
   * For 'which-row', the rows of the new page to choose from, the likeliest first: those the changed
   * row may be, or, for an add or a move with a `row`, those it may go after. The field of a set may
   * hold another value there than the person saw, so the set made on the chosen row takes `from`
   * from that row.
   */
  candidates?: number[]
  /**
   * For 'which-section', the tables of the new page to choose from, numbered as `table` of a change
   * is: those under the heading of the change's table, or all of them when none is. The change made
   * on one takes its `after`, 'start' or null, and that `table`.
   */
  tables?: number[]
  /** The change that this one waits for; the reason is that one's. */
  because?: Change
  /**
   * The change as it would be made on the new page, to make if the person insists; absent when a row
   * or a place must be chosen first.
   */
  mine?: Change
}

type Add = Extract<Change, { kind: 'add' }>
type Move = Extract<Change, { kind: 'move' }>
type SetChange = Extract<Change, { kind: 'set' }>

/** What a change becomes: the change of the new page, a conflict, or nothing left to do. */
type Outcome = Change | Conflict | undefined

/**
 * The changes of `old` that hold on `fresh`, speaking of its rows and tables, and the rest.
 * A doubt is a conflict: a needless question costs a click, a wrong row somebody's work.
 * `rules` says what tells the rows apart (see RowRules): a placeholder in place of an id tells
 * no row, and nobody's id is taken by giving a row one.
 *
 * `between` are the versions saved after `old` and before `fresh`, the oldest first. They serve to
 * follow the rows (see followThrough); values are compared between `old` and `fresh` alone. Where
 * they were too much to follow, they are left out and `versionsIgnored` is set.
 */
export function reapply(
  old: Page,
  fresh: Page,
  changes: Change[],
  rules: RowRules,
  between: Page[] = []
): { changes: Change[]; conflicts: Conflict[]; versionsIgnored?: true } {
  if (old.text === fresh.text) return { changes: [...changes], conflicts: [] }
  const unusable = unchangeable(fresh)
  const { idFields } = rules
  const followed = followThrough(old, between, fresh, rules)
  const { found, likely, tableThrough, versionsIgnored } = followed
  // For an id that is given only what the person saw counts: two rows that somebody has just added
  // with it, or had for a while, do not make it one that many rows may have.
  const placeholder = placeholders(rules, [old])
  const rowAt = (index: number): Found => found[index] ?? 'gone'
  /** Where the row of a change stands, if it can be changed there. */
  const ownRow = (index: number): Found => {
    const row = rowAt(index)
    return typeof row === 'number' && unusable.has(row) ? 'gone' : row
  }
  const setKey = (row: number, field: string): string => JSON.stringify([row, field])
  // Of the sets of a field the last counts, so the earlier ones must not be judged by themselves.
  const lastSets = new Map<string, SetChange>()
  for (const change of changes) {
    if (change.kind === 'set') lastSets.set(setKey(change.row, change.field), change)
  }

  /** The conflict of a change whose row, or the one it goes after, is not found for sure. */
  const lost = (
    change: Change,
    state: Exclude<Found, number>,
    candidates: () => number[],
    row?: number
  ): Conflict => {
    const may = state === 'unsure' ? candidates() : []
    return may.length > 0
      ? { change, reason: 'which-row', candidates: may, row }
      : { change, reason: 'row-gone', row }
  }
  /** The rows of the new page that the row of a change may be and that can be changed. */
  const rowsFor = (row: number): number[] => likely(row).filter(at => !unusable.has(at))

  /**
   * The ids that an add or a set of an id field gives a row, when it gives any. The parts that a set
   * leaves as they are come from `from`, or else from the row as the person saw it.
   */
  const broughtIds = (change: Change, from?: Row): string[] | undefined => {
    let ids: string[]
    if (change.kind === 'add') {
      const values = new Map(change.values)
      ids = idFields.map(field => trimmed(values.get(field) ?? ''))
    } else if (change.kind === 'set' && idFields.includes(change.field)) {
      const row = from ?? old.rows[change.row]
      if (row === undefined) return undefined
      ids = idFields.map(field => {
        const to = lastSets.get(setKey(change.row, field))?.to
        return to === undefined ? valueOf(row, field) : trimmed(to)
      })
    } else return undefined
    return ids.some(id => id !== '') && !placeholder(ids) ? ids : undefined
  }

  /** The conflict of a change that gives an id which rows have now that did not have it. */
  const idTaken = (change: Change, mine?: Change, row?: number): Conflict | undefined => {
    // What is written is on the row as it is now, whose other ids may not be those the person saw.
    const ids = broughtIds(change, row === undefined ? undefined : fresh.rows[row])
    if (ids === undefined) return undefined
    if (holders(fresh, ids, idFields) <= holders(old, ids, idFields)) return undefined
    return { change, reason: 'id-taken', now: ids.filter(id => id !== '').join(' '), row, mine }
  }

  const set = (change: SetChange): Outcome => {
    if (lastSets.get(setKey(change.row, change.field)) !== change) return undefined
    const row = ownRow(change.row)
    if (typeof row !== 'number') return lost(change, row, () => rowsFor(change.row))
    const now = valueOf(fresh.rows[row]!, change.field)
    if (now === trimmed(change.to)) return undefined
    const mine = { ...change, row, from: now }
    if (now !== change.from) return { change, reason: 'value', now, row, mine }
    return idTaken(change, mine, row) ?? mine
  }

  const remove = (change: Extract<Change, { kind: 'delete' }>): Outcome => {
    const row = ownRow(change.row)
    if (typeof row !== 'number') return lost(change, row, () => rowsFor(change.row))
    const mine = { ...change, row }
    if (sameValues(old.rows[change.row]!, fresh.rows[row]!)) return mine
    return { change, reason: 'value', row, mine }
  }

  /** The tables that may be the section of an old one and would take a row at this place. */
  const sections = (table: number, after: 'start' | null): number[] => {
    const heading = old.tables[table]?.heading
    const all = fresh.tables.map((_, i) => i)
    const named = all.filter(i => fresh.tables[i]!.heading === heading)
    return (named.length > 0 ? named : all).filter(i => takesAt(fresh, i, after))
  }

  /** The place of an added or moved row in the new page; `row` is that of the moved one. */
  const place = <C extends Add | Move>(change: C, row?: number): C | Conflict => {
    const gone: Conflict = { change, reason: 'row-gone', row }
    let after: Place
    let table: number
    if (typeof change.after === 'number') {
      const at = rowAt(change.after)
      if (typeof at !== 'number') {
        const old = change.after
        const anchors = (): number[] =>
          likely(old).filter(
            other => other !== row && takesAt(fresh, tableOf(fresh, other), other)
          )
        return lost(change, at, anchors, row)
      }
      after = at
      // The table is that of the row, which somebody may have moved to another.
      table = tableOf(fresh, at)
    } else return inSection(change, change.after, row)
    return takesAt(fresh, table, after) ? { ...change, after, table } : gone
  }

  /** The place at the start or the end of a section, asked for when its table is not sure. */
  const inSection = <C extends Add | Move>(
    change: C,
    after: 'start' | null,
    row?: number
  ): C | Conflict => {
    const table = tableThrough(change.table)
    const last = table === undefined ? undefined : fresh.tables[table]!.rows.at(-1)
    // A row that cannot be changed is gone past only while it is as the person saw it.
    const past = after === null && last !== undefined && unusable.has(last) && !found.includes(last)
    if (table !== undefined && !past && takesAt(fresh, table, after)) {
      return { ...change, after, table }
    }
    const tables = sections(change.table, after)
    return tables.length > 0
      ? { change, reason: 'which-section', tables, row }
      : { change, reason: 'row-gone', row }
  }

  const move = (change: Move): Outcome => {
    const row = ownRow(change.row)
    if (typeof row !== 'number') return lost(change, row, () => rowsFor(change.row))
    const placed = place(change, row)
    return 'reason' in placed ? placed : { ...placed, row }
  }

  const add = (change: Add): Outcome => {
    const placed = place(change)
    return idTaken(change, 'reason' in placed ? undefined : placed) ?? placed
  }

  const outcomes = changes.map(change => {
    if (change.kind === 'set') return set(change)
    if (change.kind === 'delete') return remove(change)
    return change.kind === 'move' ? move(change) : add(change)
  })
  const held = holdBack(old, changes, outcomes, broughtIds, idFields)
  return {
    changes: held.filter(o => o !== undefined && 'kind' in o),
    conflicts: held.filter(o => o !== undefined && 'reason' in o),
    ...(versionsIgnored && { versionsIgnored })
  }
}

/** How many rows of a page have these ids. */
function holders(page: Page, ids: string[], idFields: string[]): number {
  return page.rows.filter(row => idFields.every((field, i) => valueOf(row, field) === ids[i])).length
}

/**
 * A delete that conflicts keeps with it the other changes of its row, since applied without it they
 * would leave the list with the row half changed. And a delete or a set of an id that conflicts
 * leaves its row with its id, so what would bring that id to another row is held too, and so on
 * along a chain of such. An id that several rows had is not one that waits to be freed.
 */
function holdBack(
  old: Page,
  changes: Change[],
  outcomes: Outcome[],
  broughtIds: (change: Change) => string[] | undefined,
  idFields: string[]
): Outcome[] {
  const deletes = new Map<number, Conflict>()
  /** The ids that stay on their rows, by the conflict that keeps them there. */
  const kept = new Map<string, Conflict>()
  const keep = (conflict: Conflict): void => {
    const { change } = conflict
    if (change.kind === 'delete') deletes.set(change.row, conflict)
    else if (change.kind !== 'set' || !idFields.includes(change.field)) return
    const row = old.rows[change.row]
    if (row === undefined) return
    const ids = idFields.map(field => valueOf(row, field))
    if (ids.some(id => id !== '') && holders(old, ids, idFields) === 1) {
      kept.set(JSON.stringify(ids), conflict)
    }
  }
  const held = [...outcomes]
  for (const outcome of held) if (outcome && 'reason' in outcome) keep(outcome)
  let more = true
  while (more) {
    more = false
    held.forEach((outcome, i) => {
      if (outcome === undefined || 'reason' in outcome) return
      const change = changes[i]!
      const blocker =
        (change.kind === 'add' ? undefined : deletes.get(change.row)) ??
        kept.get(JSON.stringify(broughtIds(change)))
      if (blocker === undefined) return
      const { reason } = blocker
      const row = 'row' in outcome ? outcome.row : undefined
      const conflict: Conflict = { change, reason, because: blocker.change, row, mine: outcome }
      held[i] = conflict
      keep(conflict)
      more = true
    })
  }
  return held
}

function sameValues(a: Row, b: Row): boolean {
  return [...a.params, ...b.params].every(({ name }) => valueOf(a, name) === valueOf(b, name))
}
