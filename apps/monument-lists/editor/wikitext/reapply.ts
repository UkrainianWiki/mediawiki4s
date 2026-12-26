// Reapplying changes made on one reading of a page to a newer one, which somebody else saved:
// every row of the old page is looked for in the new one, and a change is kept only where nothing
// it would undo or overwrite has happened there.
import { trimmed, type Change } from './change.ts'
import { valueOf, type Page, type Row } from './page.ts'

/** A change of the old page that the new one does not take; `now` is what stands there instead. */
export interface Conflict {
  change: Change
  now?: string
  reason: 'value' | 'row-gone' | 'which-row'
}

type Add = Extract<Change, { kind: 'add' }>
type Move = Extract<Change, { kind: 'move' }>
type SetChange = Extract<Change, { kind: 'set' }>

/**
 * Where a row of the old page stands in the new one: its index there, or that it is not found, or
 * that it cannot be told which row it is.
 */
type Found = number | 'gone' | 'unsure'

/** What a change becomes: the change of the new page, a conflict, or nothing left to do. */
type Outcome = Change | Conflict | undefined

/**
 * The changes of `old` that hold on `fresh`, speaking of its rows and tables, and the rest.
 * A doubt is a conflict: a needless question costs a click, a wrong row somebody's work.
 */
export function reapply(
  old: Page,
  fresh: Page,
  changes: Change[],
  idFields: string[]
): { changes: Change[]; conflicts: Conflict[] } {
  if (old.text === fresh.text) return { changes: [...changes], conflicts: [] }
  const unusable = unchangeable(fresh)
  const found = follow(old.rows, fresh.rows, unusable, idFields)
  const rowAt = (index: number): Found => found[index] ?? 'gone'
  const setKey = (row: number, field: string): string => JSON.stringify([row, field])
  // Of the sets of a field the last counts, so the earlier ones must not be judged by themselves.
  const lastSets = new Map<string, SetChange>()
  for (const change of changes) {
    if (change.kind === 'set') lastSets.set(setKey(change.row, change.field), change)
  }

  /** The ids that an add or a set of an id field gives a row, when it gives any. */
  const broughtIds = (change: Change): string[] | undefined => {
    let ids: string[]
    if (change.kind === 'add') {
      const values = new Map(change.values)
      ids = idFields.map(field => trimmed(values.get(field) ?? ''))
    } else if (change.kind === 'set' && idFields.includes(change.field)) {
      const row = old.rows[change.row]
      if (row === undefined) return undefined
      ids = idFields.map(field => {
        const to = lastSets.get(setKey(change.row, field))?.to
        return to === undefined ? valueOf(row, field) : trimmed(to)
      })
    } else return undefined
    return ids.some(id => id !== '') ? ids : undefined
  }

  /** The conflict of a change that gives an id which rows have now that did not have it. */
  const idTaken = (change: Change): Conflict | undefined => {
    const ids = broughtIds(change)
    if (ids === undefined) return undefined
    const holding = (page: Page): number =>
      page.rows.filter(row => idFields.every((field, i) => valueOf(row, field) === ids[i])).length
    if (holding(fresh) <= holding(old)) return undefined
    return { change, now: ids.filter(id => id !== '').join(' '), reason: 'value' }
  }

  const set = (change: SetChange): Outcome => {
    if (lastSets.get(setKey(change.row, change.field)) !== change) return undefined
    const row = rowAt(change.row)
    if (typeof row !== 'number') return lost(change, row)
    const now = valueOf(fresh.rows[row]!, change.field)
    if (now === trimmed(change.to)) return undefined
    if (now !== change.from) return { change, now, reason: 'value' }
    return idTaken(change) ?? { ...change, row, from: now }
  }

  const remove = (change: Extract<Change, { kind: 'delete' }>): Outcome => {
    const row = rowAt(change.row)
    if (typeof row !== 'number') return lost(change, row)
    if (!sameValues(old.rows[change.row]!, fresh.rows[row]!)) return { change, reason: 'value' }
    return { ...change, row }
  }

  /** The place of an added or moved row in the new page. */
  const place = <C extends Add | Move>(change: C): C | Conflict => {
    const gone: Conflict = { change, reason: 'row-gone' }
    if (change.after !== null) {
      const after = rowAt(change.after)
      if (typeof after !== 'number') return lost(change, after)
      // The table is that of the row, which somebody may have moved to another.
      return { ...change, after, table: tableOf(fresh, after) }
    }
    const table = tableIn(old, fresh, change.table, found)
    if (table === undefined) return gone
    const last = fresh.tables[table]!.rows.at(-1)
    return last !== undefined && unusable.has(last) ? gone : { ...change, table }
  }

  const move = (change: Move): Outcome => {
    const row = rowAt(change.row)
    if (typeof row !== 'number') return lost(change, row)
    const placed = place(change)
    return 'reason' in placed ? placed : { ...placed, row }
  }

  const outcomes = changes.map(change => {
    if (change.kind === 'set') return set(change)
    if (change.kind === 'delete') return remove(change)
    return change.kind === 'move' ? move(change) : (idTaken(change) ?? place(change))
  })
  const held = holdBack(old, changes, outcomes, broughtIds, idFields)
  return {
    changes: held.filter(o => o !== undefined && 'kind' in o),
    conflicts: held.filter(o => o !== undefined && 'reason' in o)
  }
}

/**
 * A delete that conflicts keeps with it the other changes of its row, since applied without it they
 * would leave the list with the row half changed. And a delete or a set of an id that conflicts
 * leaves its row with its id, so what would bring that id to another row is held too, and so on
 * along a chain of such.
 */
function holdBack(
  old: Page,
  changes: Change[],
  outcomes: Outcome[],
  broughtIds: (change: Change) => string[] | undefined,
  idFields: string[]
): Outcome[] {
  const deletes = new Map<number, Conflict['reason']>()
  /** The ids that stay on their rows, by the conflict that keeps them there. */
  const kept = new Map<string, Conflict['reason']>()
  const keep = ({ change, reason }: Conflict): void => {
    if (change.kind === 'delete') deletes.set(change.row, reason)
    else if (change.kind !== 'set' || !idFields.includes(change.field)) return
    const row = old.rows[change.row]
    if (row === undefined) return
    const ids = idFields.map(field => valueOf(row, field))
    if (ids.some(id => id !== '')) kept.set(JSON.stringify(ids), reason)
  }
  const held = [...outcomes]
  for (const outcome of held) if (outcome && 'reason' in outcome) keep(outcome)
  let more = true
  while (more) {
    more = false
    held.forEach((outcome, i) => {
      if (outcome === undefined || 'reason' in outcome) return
      const change = changes[i]!
      const reason =
        (change.kind === 'add' ? undefined : deletes.get(change.row)) ??
        kept.get(JSON.stringify(broughtIds(change)))
      if (reason === undefined) return
      const conflict: Conflict = { change, reason }
      held[i] = conflict
      keep(conflict)
      more = true
    })
  }
  return held
}

function lost(change: Change, found: Exclude<Found, number>): Conflict {
  return { change, reason: found === 'unsure' ? 'which-row' : 'row-gone' }
}

function tableOf(page: Page, row: number): number {
  return page.tables.findIndex(table => table.rows.includes(row))
}

/**
 * The table of the new page that an old one is. While as many tables have its heading, it is the
 * same in order among them, unless its rows went, or may have gone, to another of them, or that
 * one holds rows of other tables, or may hold them, and none of its own; else the one table that
 * holds the rows that are found. Nothing when neither tells.
 */
function tableIn(old: Page, fresh: Page, table: number, found: Found[]): number | undefined {
  const source = old.tables[table]
  if (source === undefined) return undefined
  const named = (page: Page): number[] =>
    page.tables.flatMap((t, i) => (t.heading === source.heading ? [i] : []))
  const before = named(old)
  const after = named(fresh)
  const tablesWith = (rows: number[]): Set<number> =>
    new Set(
      rows.flatMap(row => {
        const at = found[row]
        return typeof at === 'number' ? [tableOf(fresh, at)] : []
      })
    )
  const holding = tablesWith(source.rows)
  if (before.length !== after.length) return holding.size === 1 ? [...holding][0] : undefined
  const same = after[before.indexOf(table)]!
  if (holding.has(same)) return same
  const elsewhere = old.tables.flatMap((t, i) => (i === table ? [] : t.rows))
  const unfound = (rows: number[]): boolean => rows.some(row => typeof found[row] !== 'number')
  const claimed = new Set(found)
  // Rows of another table that are not found may be the ones that stand there now, and rows of
  // this one that are not found may be those that no old row accounts for in another.
  const doubtful =
    (fresh.tables[same]!.rows.length > 0 && unfound(elsewhere)) ||
    (unfound(source.rows) &&
      after.some(t => t !== same && fresh.tables[t]!.rows.some(row => !claimed.has(row))))
  return doubtful || tablesWith(elsewhere).has(same) || after.some(t => holding.has(t))
    ? undefined
    : same
}

/** The rows that applyChanges refuses to change: with a problem, or standing one in another. */
function unchangeable(page: Page): Set<number> {
  const rows = new Set<number>()
  let outer: Row | undefined
  // In the order of their starts, so a row that ends within the last outer one stands in it.
  for (const row of page.rows) {
    if (row.problem) rows.add(row.index)
    if (outer !== undefined && row.span.end <= outer.span.end) {
      rows.add(row.index).add(outer.index)
    } else outer = row
  }
  return rows
}

function sameValues(a: Row, b: Row): boolean {
  return [...a.params, ...b.params].every(({ name }) => valueOf(a, name) === valueOf(b, name))
}

/** A row of the old page that may be one of the new, and how much speaks for it. */
interface Pair {
  from: number
  to: number
  score: number
}

/** What the matching compares of a row, worked out once. */
interface Seen {
  index: number
  /** The ids, or, without any, every value. */
  key: string
  /** Every value, an empty one as an absent one. */
  values: string
  /** The values that are filled, but the ids. */
  filled: Map<string, string>
}

function see(row: Row, idFields: string[]): Seen {
  const all = [...new Set(row.params.map(p => p.name))]
    .sort()
    .flatMap((name): [string, string][] => {
      const value = valueOf(row, name)
      return value === '' ? [] : [[name, value]]
    })
  const values = JSON.stringify(all)
  const ids = idFields.map(field => valueOf(row, field))
  const key = ids.some(id => id !== '') ? JSON.stringify(ids) : values
  const filled = new Map(all.filter(([name]) => !idFields.includes(name)))
  return { index: row.index, key, values, filled }
}

/** How many of the filled values of a row, beside the ids, another has too. */
function agreement(row: Seen, other: Seen): number {
  let agreed = 0
  for (const [name, value] of row.filled) if (other.filled.get(name) === value) agreed += 1
  return agreed
}

/**
 * Where each row of the old page stands in the new one. A row may be one that has the same ids, or,
 * without any id, the same values. Rows equal in every value are taken in order when both pages
 * have as many of them. Then the pairs with more equal values are taken first, and a pair is taken
 * only when neither row has another that is as good, so no two rows land on one. A pair that is
 * taken may still be in doubt.
 */
function follow(old: Row[], fresh: Row[], unusable: Set<number>, idFields: string[]): Found[] {
  const olds = old.map(row => see(row, idFields))
  const news = fresh.map(row => see(row, idFields))
  const sound = news.filter(row => !unusable.has(row.index))
  const found: Found[] = old.map(() => 'gone')
  const taken = new Set<number>()
  const placed = new Set<number>()
  const take = (from: number, to: number): void => {
    found[from] = to
    placed.add(from)
    taken.add(to)
  }

  const twins = groupBy(sound, row => row.values)
  const changeable = olds.filter(row => !old[row.index]!.problem)
  for (const [values, rows] of groupBy(changeable, row => row.values)) {
    const same = twins.get(values)
    if (same?.length === rows.length) rows.forEach((row, i) => take(row.index, same[i]!.index))
  }

  const byKey = groupBy(sound, row => row.key)
  const pairs: Pair[] = olds.flatMap(row =>
    (byKey.get(row.key) ?? []).map(other => {
      const score = row.values === other.values ? Infinity : agreement(row, other)
      return { from: row.index, to: other.index, score }
    })
  )
  const contested = new Set<number>()
  for (const level of [...new Set(pairs.map(p => p.score))].sort((a, b) => b - a)) {
    let open = pairs.filter(p => p.score === level && !placed.has(p.from) && !taken.has(p.to))
    while (open.length > 0) {
      const froms = countBy(open, p => p.from)
      const tos = countBy(open, p => p.to)
      const sure = open.filter(p => froms.get(p.from) === 1 && tos.get(p.to) === 1)
      if (sure.length === 0) break
      for (const { from, to } of sure) take(from, to)
      open = open.filter(p => !placed.has(p.from) && !taken.has(p.to))
    }
    // What is left cannot be told apart, and no lesser pair may take one of these rows.
    for (const { from, to } of open) {
      found[from] = 'unsure'
      placed.add(from)
      contested.add(to)
      taken.add(to)
    }
  }
  // A row whose only likeness went to a doubt is in doubt too.
  for (const { from, to } of pairs) {
    if (!placed.has(from) && contested.has(to)) found[from] = 'unsure'
  }

  const held = [countBy(olds, row => row.key), countBy(news, row => row.key)]
  const broken = new Set([...unusable].map(index => news[index]!.key))
  return found.map((at, from) => {
    if (typeof at !== 'number') return at
    const row = olds[from]!
    const match = news[at]!
    const agreed = agreement(row, match)
    const doubtful =
      // Nothing but the id says that it is the row.
      (row.filled.size > 0 && agreed === 0) ||
      // Too little of a row with much in it is left.
      (row.filled.size >= 4 && agreed * 3 <= row.filled.size) ||
      // Many rows have the id, and most of this one is not there.
      (held.some(counts => (counts.get(row.key) ?? 0) > 1) && agreed * 2 < row.filled.size) ||
      // A row that may not be taken has the id too.
      broken.has(row.key) ||
      // A row with another id is more like it, or the one taken is more like another row of the
      // old page: the ids may have changed hands. No row can agree in more than is filled.
      (agreed < row.filled.size &&
        news.some(other => other.key !== row.key && agreement(row, other) > agreed)) ||
      (agreed < match.filled.size &&
        olds.some(other => other.key !== row.key && agreement(other, match) > agreed))
    return doubtful ? 'unsure' : at
  })
}

function groupBy<T, K>(items: T[], key: (item: T) => K): Map<K, T[]> {
  const groups = new Map<K, T[]>()
  for (const item of items) {
    const group = groups.get(key(item))
    if (group) group.push(item)
    else groups.set(key(item), [item])
  }
  return groups
}

function countBy<T, K>(items: T[], key: (item: T) => K): Map<K, number> {
  const counts = new Map<K, number>()
  for (const item of items) counts.set(key(item), (counts.get(key(item)) ?? 0) + 1)
  return counts
}
