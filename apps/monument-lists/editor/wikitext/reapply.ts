// Reapplying changes made on one reading of a page to a newer one, which somebody else saved:
// every row of the old page is looked for in the new one, and a change is kept only where nothing
// it would undo or overwrite has happened there.
import { takesAt, trimmed, type Change, type Place } from './change.ts'
import { valueOf, type Page, type Row } from './page.ts'

/** A change of the old page that the new one does not take, and what it takes to settle it. */
export interface Conflict {
  /** As the person made it, on the old page. */
  change: Change
  /**
   * 'value': the field, or for a delete the row, was changed; 'id-taken': another row has the id
   * that an add or a set would give.
   */
  reason: 'value' | 'id-taken' | 'row-gone' | 'which-row'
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
  const { found, likely } = follow(old.rows, fresh.rows, unusable, idFields)
  followUnchanged(old, fresh, found)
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
  const idTaken = (change: Change, mine?: Change, row?: number): Conflict | undefined => {
    const ids = broughtIds(change)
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

  /** The place of an added or moved row in the new page; `row` is that of the moved one. */
  const place = <C extends Add | Move>(change: C, row?: number): C | Conflict => {
    const gone: Conflict = { change, reason: 'row-gone', row }
    let after: Place
    let table: number | undefined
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
    } else {
      after = change.after
      table = tableIn(old, fresh, change.table, found)
      if (table === undefined) return gone
      const last = fresh.tables[table]!.rows.at(-1)
      // A row that cannot be changed is gone past only while it is as the person saw it.
      if (after === null && last !== undefined && unusable.has(last) && !found.includes(last)) {
        return gone
      }
    }
    return takesAt(fresh, table, after) ? { ...change, after, table } : gone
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
    conflicts: held.filter(o => o !== undefined && 'reason' in o)
  }
}

/** How many rows of a page have these ids. */
function holders(page: Page, ids: string[], idFields: string[]): number {
  return page.rows.filter(row => idFields.every((field, i) => valueOf(row, field) === ids[i])).length
}

/**
 * A row that cannot be changed for its parameters is still one to go after: it is followed where
 * its text stands once on both pages.
 */
function followUnchanged(old: Page, fresh: Page, found: Found[]): void {
  const textOf = (page: Page, row: Row): string => page.text.slice(row.span.start, row.span.end)
  const before = countBy(old.rows, row => textOf(old, row))
  const after = groupBy(fresh.rows, row => textOf(fresh, row))
  for (const row of old.rows) {
    if (typeof found[row.index] === 'number') continue
    const text = textOf(old, row)
    const same = after.get(text)
    if (before.get(text) !== 1 || same?.length !== 1) continue
    const { problem, index } = same[0]!
    if (problem === 'positional' || problem === 'duplicate-param') found[row.index] = index
  }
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
  hasId: boolean
  /** Every value, an empty one as an absent one. */
  values: string
  /** The values that are filled, but the ids. */
  filled: Map<string, string>
}

/** How many rows have a value in a field. */
function counter(rows: Seen[]): (name: string, value: string) => number {
  const counts = new Map<string, number>()
  for (const row of rows) {
    for (const field of row.filled) {
      const key = JSON.stringify(field)
      counts.set(key, (counts.get(key) ?? 0) + 1)
    }
  }
  return (name, value) => counts.get(JSON.stringify([name, value])) ?? 0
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
  const hasId = ids.some(id => id !== '')
  const key = hasId ? JSON.stringify(ids) : values
  const filled = new Map(all.filter(([name]) => !idFields.includes(name)))
  return { index: row.index, key, hasId, values, filled }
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
 *
 * A row whose ids stand nowhere on the new page may have had them corrected: it is looked for among
 * the rows whose ids stand nowhere on the old one, by the rest of its values, since a corrected row
 * usually keeps most of them.
 */
function follow(
  old: Row[],
  fresh: Row[],
  unusable: Set<number>,
  idFields: string[]
): { found: Found[]; likely: (from: number) => number[] } {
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
  const sure = found.map((at, from) => {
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

  const oldKeys = new Set(olds.map(row => row.key))
  const newKeys = new Set(news.map(row => row.key))
  /** The rows of the old page whose ids, or without any their values, the new one does not have. */
  const orphans = olds.filter(row => !newKeys.has(row.key))
  /** The rows of the new page with ids that the old one does not have. */
  const renamed = news.filter(row => row.hasId && !oldKeys.has(row.key))

  const inOld = counter(olds)
  const inNew = counter(news)
  /** Whether two rows agree in a value that no other row of either page has in that field. */
  const telling = (row: Seen, other: Seen): boolean =>
    [...row.filled].some(
      ([name, value]) =>
        other.filled.get(name) === value && inOld(name, value) === 1 && inNew(name, value) === 1
    )

  /** The rows with new ids that a row may be, the likeliest first. */
  const alike = (row: Seen): { at: number; agreed: number; telling: boolean }[] =>
    renamed
      .map(other => ({
        at: other.index,
        agreed: agreement(row, other),
        telling: telling(row, other)
      }))
      .filter(o => o.agreed > 0 && (o.telling || o.agreed * 2 >= row.filled.size))
      .sort((a, b) => b.agreed - a.agreed || Number(b.telling) - Number(a.telling) || a.at - b.at)

  // A corrected id is followed only to the one likest row, and only where much says it is the row.
  for (const row of orphans) {
    const like = alike(row)
    if (!like.some(o => !unusable.has(o.at))) continue
    const [best, next] = like
    const certain =
      best !== undefined &&
      best.agreed >= 3 &&
      best.agreed * 4 >= row.filled.size * 3 &&
      best.telling &&
      (next === undefined || next.agreed < best.agreed) &&
      !unusable.has(best.at) &&
      !orphans.some(other => other !== row && agreement(other, news[best.at]!) >= best.agreed) &&
      // Without an id the row may as well be one that was only edited.
      (row.hasId ||
        !news.some(o => o.index !== best.at && agreement(row, o) >= best.agreed))
    sure[row.index] = certain ? best.at : 'unsure'
  }

  /**
   * The rows of the new page that one of the old may be, the likeliest first: those with its ids,
   * and those of no other old row that are more like it than any of these, in half of what is
   * filled at least.
   */
  const likely = (from: number): number[] => {
    const row = olds[from]!
    const claimed = new Set(sure.filter((_, other) => other !== from))
    const gone = !newKeys.has(row.key)
    if (gone && row.hasId) {
      return alike(row).flatMap(o => (claimed.has(o.at) ? [] : [o.at]))
    }
    const given = new Set(gone ? alike(row).map(o => o.at) : [])
    const scored = news.map(other => ({
      at: other.index,
      same: other.key === row.key,
      agreed: agreement(row, other)
    }))
    const best = Math.max(0, ...scored.filter(o => o.same).map(o => o.agreed))
    return scored
      .filter(
        o =>
          o.same ||
          (!claimed.has(o.at) &&
            (given.has(o.at) || (o.agreed > best && o.agreed * 2 >= row.filled.size)))
      )
      .sort((a, b) => b.agreed - a.agreed || Number(b.same) - Number(a.same) || a.at - b.at)
      .map(o => o.at)
  }
  return { found: sure, likely }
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
