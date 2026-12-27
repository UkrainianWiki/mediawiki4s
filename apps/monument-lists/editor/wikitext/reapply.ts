// Reapplying changes made on one reading of a page to a newer one, which somebody else saved:
// every row of the old page is looked for in the new one, and a change is kept only where nothing
// it would undo or overwrite has happened there.
import { takesAt, trimmed, type Change } from './change.ts'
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
   * that an add or a set would give.
   *
   * Of the row of a set, a delete or a move: 'which-row', it must be chosen; 'row-broken', it is
   * there, or a row with its id is, or one with no id to tell it by stands where it did and has a
   * value of it that tells, but cannot be changed as it is written; 'row-gone', it was not found,
   * which includes a broken one without a usable id that could be another. It may still be among
   * `candidates`.
   *
   * Of the place of an add or of a move whose row is found: 'which-section', a table must be chosen,
   * as when the row to go after is gone or cannot be changed, or a table or a row to go after, as
   * when that row is in doubt; 'row-gone', no table of the page takes a row.
   */
  reason: 'value' | 'id-taken' | 'row-gone' | 'row-broken' | 'which-row' | 'which-section'
  /** The value that the field has on the new page, or the id that is taken. */
  now?: string
  /**
   * The row of the change on the new page, when it is known; for 'row-broken', the broken one. For
   * 'which-row', a broken row with the change's id, which is none of the candidates and may be the
   * row itself.
   */
  row?: number
  /**
   * For 'which-row', the rows of the new page that the changed row may be, the likeliest first. The
   * field of a set may hold another value there than the person saw, so the set made on the chosen
   * row takes `from` from that row.
   *
   * Beside `tables`, for an add or a move after a row that is in doubt: the rows that the one to go
   * after may be, the likeliest first, only those that a row can be put after; absent when there are
   * none. The person answers with one of these or with a table. The change made on one takes it as
   * `after`, and its table as `table`.
   *
   * For 'row-gone' of the row of a set, a delete or a move: the rows of the new page that it may be
   * though nothing tells that it is, none of which a row of the old page was followed to. They
   * stand where it did (between the same followed rows, or one of them and its table's start or
   * end) or have a value of it, of a field that is neither an id's nor common. Those with both come
   * first, then those with a value, the ones with more values before, then those in its place; in
   * page order otherwise. Left out is a row elsewhere that has one value of it only, when that
   * value is on more than COMMON_HOLDERS such rows. Absent when there are none. A candidate may be
   * broken (its row has a `problem`, or it stands in another): it is to be mended before the change
   * can be made.
   */
  candidates?: number[]
  /**
   * For 'which-section', and for an add with 'id-taken' whose place is not sure, the tables of the
   * new page to choose from, numbered as `table` of a change is, each of which takes a row. They are
   * those under the heading of the change's table, or all when none of those takes one. Where the
   * table of the row to go after is known and takes a row, it is the first. Where the section is
   * known but takes no row there, all that do are offered, none before another, and the known one is
   * not among them. The change made on a table takes that `table`, and as `after` its own where that
   * is 'start' or null, else one of the two that the table takes.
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

/**
 * A value that more of the rows that nothing was followed to have is a shared name or the like: by
 * itself it singles no row out, and such rows made most of the lists of candidates on long pages.
 */
const COMMON_HOLDERS = 10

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
  /** The ids that tell no row, by the rule that the rows are followed by. */
  const tellsNone = placeholders(rules, [old, ...between, fresh])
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

  const idsOf = (row: Row): string[] => idFields.map(field => valueOf(row, field))
  const tells = (ids: string[]): boolean => ids.some(id => id !== '') && !tellsNone(ids)

  /** The first row that cannot be changed, has these ids and that no row was followed to. */
  const brokenWith = (ids: string[]): number | undefined =>
    tells(ids)
      ? [...unusable].find(
          other => !found.includes(other) && hasIds(fresh.rows[other]!, ids, idFields)
        )
      : undefined

  const common = new Set(rules.commonFields)
  const isFollowed = (row: number): boolean => typeof found[row] === 'number'
  /** The rows of the new page that rows of the old one were followed to. */
  const taken = new Set(found.filter(at => typeof at === 'number'))

  /**
   * Where an old row stood: the number of rows lost between the rows followed around it, or between
   * one of them and the start or the end of its table, and the rows of the new page there that none
   * was followed to. Nothing where no row of its table is followed, or those around it now stand in
   * two tables.
   */
  const placeOf = (index: number): { lost: number; rows: number[] } | undefined => {
    const table = old.tables.find(t => t.rows.includes(index))
    if (table === undefined) return undefined
    const at = table.rows.indexOf(index)
    const before = table.rows.slice(0, at).findLast(isFollowed)
    const next = table.rows.slice(at + 1).find(isFollowed)
    if (before === undefined && next === undefined) return undefined
    const lost = table.rows
      .slice(
        before === undefined ? 0 : table.rows.indexOf(before) + 1,
        next === undefined ? table.rows.length : table.rows.indexOf(next)
      )
      .filter(row => !isFollowed(row)).length
    const first = before === undefined ? undefined : (found[before] as number)
    const last = next === undefined ? undefined : (found[next] as number)
    const rows = fresh.tables[tableOf(fresh, first ?? last!)]?.rows ?? []
    if (last !== undefined && !rows.includes(last)) return undefined
    const there = rows
      .slice(
        first === undefined ? 0 : rows.indexOf(first) + 1,
        last === undefined ? rows.length : rows.indexOf(last)
      )
      .filter(row => !taken.has(row))
    return { lost, rows: there }
  }

  /**
   * The broken row without a telling id that stands where the old one did and shows that it is
   * that one. By its place: the old one is the only row lost there, the broken one is the only row
   * there that none was followed to, and no row of the new page has the old one's ids. And by a
   * value (see `sharesValue`), since another row may have been added where the old one went.
   */
  const brokenInPlace = (index: number): number | undefined => {
    const ids = idsOf(old.rows[index]!)
    if (tells(ids) && fresh.rows.some(row => hasIds(row, ids, idFields))) return undefined
    const place = placeOf(index)
    if (place?.lost !== 1 || place.rows.length !== 1) return undefined
    const only = place.rows[0]!
    if (!unusable.has(only)) return undefined
    const broken = fresh.rows[only]!
    return !tells(idsOf(broken)) && sharesValue(old.rows[index]!, broken) ? only : undefined
  }

  /**
   * Whether a row of the new page has a value of an old one that tells it: of a field that is no
   * id's and is not named as common, and one that no other row of either page has there.
   */
  const sharesValue = (was: Row, now: Row): boolean =>
    was.params.some(({ name }) => {
      if (idFields.includes(name) || common.has(name)) return false
      const value = valueOf(was, name)
      if (value === '' || valueOf(now, name) !== value) return false
      const alone = (page: Page): boolean =>
        page.rows.filter(row => valueOf(row, name) === value).length === 1
      return alone(old) && alone(fresh)
    })

  /** The rows that none was followed to, by each value that they have; made when first asked for. */
  let holding: Map<string, number[]> | undefined
  const holdingOf = (name: string, value: string): number[] => {
    if (holding === undefined) {
      holding = new Map()
      for (const row of fresh.rows) {
        if (taken.has(row.index)) continue
        for (const field of new Set(row.params.map(p => p.name))) {
          const key = JSON.stringify([field, valueOf(row, field)])
          const rows = holding.get(key)
          if (rows) rows.push(row.index)
          else holding.set(key, [row.index])
        }
      }
    }
    return holding.get(JSON.stringify([name, value])) ?? []
  }

  /** The rows that an old one that was not found may be, as `Conflict.candidates` says. */
  const mayBe = (index: number): number[] => {
    const row = old.rows[index]
    if (row === undefined) return []
    /** The number of values of the old row that a row of the new page has. */
    const equal = new Map<number, number>()
    /** The rows with a value of the old one that few of them have. */
    const rare = new Set<number>()
    for (const name of new Set(row.params.map(p => p.name))) {
      if (idFields.includes(name) || common.has(name)) continue
      const value = valueOf(row, name)
      if (value === '') continue
      const holders = holdingOf(name, value)
      for (const at of holders) equal.set(at, (equal.get(at) ?? 0) + 1)
      if (holders.length <= COMMON_HOLDERS) for (const at of holders) rare.add(at)
    }
    const there = new Set(placeOf(index)?.rows)
    const rank = (at: number): number => (equal.has(at) ? (there.has(at) ? 0 : 1) : 2)
    const worth = (at: number): boolean => there.has(at) || rare.has(at) || equal.get(at)! > 1
    return [...new Set([...there, ...equal.keys()])]
      .filter(worth)
      .sort((a, b) => rank(a) - rank(b) || (equal.get(b) ?? 0) - (equal.get(a) ?? 0) || a - b)
  }

  /**
   * The row of the new page that cannot be changed and is that of an old one: the one it was
   * followed to, else one with its ids, else one told by its place.
   */
  const brokenRow = (index: number): number | undefined => {
    const at = rowAt(index)
    if (typeof at === 'number') return unusable.has(at) ? at : undefined
    const row = old.rows[index]
    if (row === undefined) return undefined
    return brokenWith(idsOf(row)) ?? brokenInPlace(index)
  }
  /** The conflict of a change whose own row is not found for sure, or cannot be changed. */
  const lost = (change: Change, index: number): Conflict => {
    const state = ownRow(index)
    const may = state === 'unsure' ? likely(index).filter(at => !unusable.has(at)) : []
    if (may.length > 0) {
      const broken = brokenWith(idsOf(old.rows[index]!))
      const beside = broken === undefined ? {} : { row: broken }
      return { change, reason: 'which-row', candidates: may, ...beside }
    }
    const broken = brokenRow(index)
    if (broken !== undefined) return { change, reason: 'row-broken', row: broken }
    const others = mayBe(index)
    return { change, reason: 'row-gone', ...(others.length > 0 && { candidates: others }) }
  }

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
    if (typeof row !== 'number') return lost(change, change.row)
    const now = valueOf(fresh.rows[row]!, change.field)
    if (now === trimmed(change.to)) return undefined
    const mine = { ...change, row, from: now }
    if (now !== change.from) return { change, reason: 'value', now, row, mine }
    return idTaken(change, mine, row) ?? mine
  }

  const remove = (change: Extract<Change, { kind: 'delete' }>): Outcome => {
    const row = ownRow(change.row)
    if (typeof row !== 'number') return lost(change, change.row)
    const mine = { ...change, row }
    if (sameValues(old.rows[change.row]!, fresh.rows[row]!)) return mine
    return { change, reason: 'value', row, mine }
  }

  /**
   * The conflict of an add or a move whose place must be chosen: with the tables that take a row at
   * one of `places`, as `Conflict.tables` says. `section` is the table that the change's section is
   * now, when that is known, and `stood` that of the row it goes after.
   */
  const choose = <C extends Add | Move>(
    change: C,
    places: ('start' | null)[],
    { section, stood }: { section?: number; stood?: number },
    row?: number,
    candidates?: number[]
  ): Conflict => {
    const takes = (table: number): boolean => places.some(after => takesAt(fresh, table, after))
    const all = fresh.tables.map((_, i) => i).filter(takes)
    const heading = old.tables[change.table]?.heading
    const named = all.filter(i => fresh.tables[i]!.heading === heading)
    let tables = named.length > 0 ? named : all
    if (stood !== undefined && takes(stood)) tables = [stood, ...tables.filter(i => i !== stood)]
    // The one that is the section takes no row, so no other of its heading is likelier.
    else if (section !== undefined && !takes(section)) tables = all
    if (tables.length === 0) return { change, reason: 'row-gone', row }
    const offered = candidates?.length ? { candidates } : {}
    return { change, reason: 'which-section', tables, ...offered, row }
  }

  /** The place of an added or moved row in the new page; `row` is that of the moved one. */
  const place = <C extends Add | Move>(change: C, row?: number): C | Conflict => {
    if (typeof change.after !== 'number') return inSection(change, change.after, row)
    const at = rowAt(change.after)
    // The table is that of the row, which somebody may have moved to another.
    if (typeof at === 'number') {
      const table = tableOf(fresh, at)
      if (takesAt(fresh, table, at)) return { ...change, after: at, table }
    }
    const there = typeof at === 'number' ? at : brokenRow(change.after)
    const section = tableThrough(change.table)
    // A row that stands in another is in no table.
    const own = there === undefined ? -1 : tableOf(fresh, there)
    const stood = own < 0 ? section : own
    const after = change.after
    const candidates =
      at === 'unsure'
        ? likely(after).filter(
            other => other !== row && takesAt(fresh, tableOf(fresh, other), other)
          )
        : []
    return choose(change, ['start', null], { section: stood, stood }, row, candidates)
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
    return choose(change, [after], { section: table }, row)
  }

  const move = (change: Move): Outcome => {
    const row = ownRow(change.row)
    if (typeof row !== 'number') return lost(change, change.row)
    const placed = place(change, row)
    return 'reason' in placed ? placed : { ...placed, row }
  }

  const add = (change: Add): Outcome => {
    const placed = place(change)
    if (!('reason' in placed)) return idTaken(change, placed) ?? placed
    const taken = idTaken(change)
    if (taken === undefined) return placed
    const { tables, candidates } = placed
    return { ...taken, tables, ...(candidates && { candidates }) }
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
  return page.rows.filter(row => hasIds(row, ids, idFields)).length
}

function hasIds(row: Row, ids: string[], idFields: string[]): boolean {
  return idFields.every((field, i) => valueOf(row, field) === ids[i])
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
