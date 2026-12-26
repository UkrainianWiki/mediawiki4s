// Following the rows of a list page from one version of it to a later one: which row of the new
// text each row of the old one is, is gone, or may be one of several.
import { valueOf, type Page, type Row } from './page.ts'

/**
 * Where a row of the old page stands in the new one: its index there, or that it is not found, or
 * that it cannot be told which row it is.
 */
export type Found = number | 'gone' | 'unsure'

/** Where the rows of one page stand in another, and for one in doubt what it may be there. */
interface Following {
  found: Found[]
  likely: (from: number) => number[]
}

/** The same, with the table of the new page that one of the old is, when that can be told. */
interface Followed extends Following {
  tableThrough: (table: number) => number | undefined
}

function step(old: Page, fresh: Page, seen: (row: Row) => Seen): Following {
  const { found, likely } = follow(old.rows, fresh.rows, unchangeable(fresh), seen)
  followUnchanged(old, fresh, found)
  // Asked once for a row: many rows in doubt may have the same ones to go on from.
  const asked = new Map<number, number[]>()
  const once = (from: number): number[] => {
    let may = asked.get(from)
    if (!may) asked.set(from, (may = likely(from)))
    return may
  }
  return { found, likely: once }
}

/** What is known of an old row at a version: its row, those it may be, or the row it was last. */
type State = { at: number } | { may: number[] } | { lost: Seen }

/**
 * Where each row of `old` stands in `fresh`, followed through the versions saved in between, which
 * tell an id that left the page and came back on another monument.
 *
 * Rows are followed from each version to the next, and the steps composed: a row in doubt at one
 * step stays in doubt, a row gone at one stays gone. But a row that went returns where a later
 * version has it again as it was when it went (see asItWas), as after a page is emptied or cut
 * short and then restored. And a row that the steps leave gone or in doubt is followed after all
 * where the comparison of `old` with `fresh` alone is sure of it and it stands there as the person
 * saw it, in the same sense: a page that was broken in between and mended since tells nothing
 * against it.
 *
 * A table is told by comparing `old` with `fresh`, by the rows as they were followed. Where that
 * names one, it is also followed from each version to the next, and the steps win when they can
 * tell it all the way: so a section added under the heading of one that was dropped is not taken
 * for it.
 */
export function followThrough(
  old: Page,
  between: Page[],
  fresh: Page,
  idFields: string[]
): Followed {
  const cache = new Map<Row, Seen>()
  const seen = (row: Row): Seen => {
    let known = cache.get(row)
    if (!known) cache.set(row, (known = see(row, idFields)))
    return known
  }
  const pages = [old, ...between, fresh].filter((page, i, all) => page.text !== all[i - 1]?.text)
  if (pages.length <= 2) {
    const following = step(old, fresh, seen)
    return { ...following, tableThrough: table => tableIn(old, fresh, table, following.found) }
  }
  const steps: { before: Page; after: Page; found: Found[] }[] = []

  let states: State[] = old.rows.map(row => ({ at: row.index }))
  for (const [i, page] of pages.slice(1).entries()) {
    const before = pages[i]!
    const { found, likely } = step(before, page, seen)
    steps.push({ before, after: page, found })
    const onward = (row: number): number[] => {
      const at = found[row]
      if (typeof at === 'number') return [at]
      return at === 'unsure' ? likely(row) : []
    }
    states = states.map((state): State => {
      if ('lost' in state) return state
      if ('may' in state) return { may: [...new Set(state.may.flatMap(onward))] }
      const at = found[state.at]
      if (typeof at === 'number') return { at }
      return at === 'unsure'
        ? { may: likely(state.at) }
        : { lost: seen(before.rows[state.at]!) }
    })
    bringBack(states, page, seen)
  }

  const claimed = new Set(states.flatMap(state => ('at' in state ? [state.at] : [])))
  const direct = step(old, fresh, seen)
  states.forEach((state, row) => {
    const at = direct.found[row]
    if ('at' in state || typeof at !== 'number' || claimed.has(at)) return
    if (!asItWas(seen(old.rows[row]!), seen(fresh.rows[at]!))) return
    states[row] = { at }
    claimed.add(at)
  })

  const found: Found[] = states.map(state => {
    if ('at' in state) return state.at
    return 'may' in state ? 'unsure' : 'gone'
  })
  const tableThrough = (table: number): number | undefined => {
    const direct = tableIn(old, fresh, table, found)
    if (direct === undefined) return undefined
    let at: number | undefined = table
    for (const pair of steps) {
      at = tableIn(pair.before, pair.after, at, pair.found)
      if (at === undefined) return direct
    }
    return at
  }
  return {
    found,
    tableThrough,
    likely: from => {
      const state = states[from]!
      if ('at' in state) return [state.at]
      return 'may' in state ? state.may.filter(at => !claimed.has(at)) : []
    }
  }
}

/**
 * Whether a row is one that was, come back: every value the same, or the same ids and no value of
 * the old one replaced by another, three of them at least still there and three quarters. Values
 * left out or added, as when a row is typed in anew, do not matter; a monument that was given the
 * id of one that went has a name or a place of its own.
 */
function asItWas(was: Seen, now: Seen): boolean {
  if (was.values === now.values) return true
  if (!was.hasId || was.key !== now.key) return false
  let kept = 0
  for (const [name, value] of was.filled) {
    const there = now.filled.get(name)
    if (there === value) kept += 1
    else if (there !== undefined) return false
  }
  return kept >= 3 && kept * 4 >= was.filled.size * 3
}

/**
 * The rows that went are found again among those of a page that stand in no old row's place: those
 * with every value the same, when as many are so as went, in their order, and then those that are
 * as they were and can be no other, either way.
 */
function bringBack(states: State[], page: Page, seen: (row: Row) => Seen): void {
  const lost = states.flatMap((state, row) => ('lost' in state ? [{ row, was: state.lost }] : []))
  if (lost.length === 0) return
  const claimed = new Set(states.flatMap(state => ('at' in state ? [state.at] : [])))
  const free = page.rows.filter(row => !claimed.has(row.index)).map(seen)
  const there = groupBy(free, row => row.values)
  const returned = new Set<number>()
  const take = (row: number, at: number): void => {
    states[row] = { at }
    returned.add(at)
  }
  for (const [values, rows] of groupBy(lost, ({ was }) => was.values)) {
    const back = there.get(values)
    if (back?.length === rows.length) rows.forEach(({ row }, i) => take(row, back[i]!.index))
  }
  const left = groupBy(
    lost.filter(({ row }) => !('at' in states[row]!)),
    ({ was }) => was.key
  )
  const withKey = groupBy(
    free.filter(row => !returned.has(row.index)),
    row => row.key
  )
  for (const [key, rows] of left) {
    const back = withKey.get(key)
    if (rows.length === 1 && back?.length === 1 && asItWas(rows[0]!.was, back[0]!)) {
      take(rows[0]!.row, back[0]!.index)
    }
  }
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

/** The rows that applyChanges refuses to change: with a problem, or standing one in another. */
export function unchangeable(page: Page): Set<number> {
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

/**
 * The rows that have each value of each field, so that a row is compared only with those that may
 * be like it: a page of many rows, followed through many versions, is too much to compare in full.
 */
class Index {
  private readonly rows = new Map<string, Seen[]>()

  constructor(rows: Seen[]) {
    for (const row of rows) {
      for (const [name, value] of row.filled) {
        const key = `${name}=${value}`
        const having = this.rows.get(key)
        if (having) having.push(row)
        else this.rows.set(key, [row])
      }
    }
  }

  having(name: string, value: string): Seen[] {
    return this.rows.get(`${name}=${value}`) ?? []
  }

  /**
   * The rows that may agree with a row in `least` values or more, one at least, and maybe some that
   * do not. A row that does lacks fewer than are asked, so it has one of them; the rarest are asked.
   */
  atLeast(row: Seen, least: number): Set<Seen> {
    const ask = row.filled.size - least + 1
    if (ask <= 0) return new Set()
    const lists = [...row.filled].map(([name, value]) => this.having(name, value))
    return new Set(lists.sort((a, b) => a.length - b.length).slice(0, ask).flat())
  }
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
  seen: (row: Row) => Seen
): Following {
  const olds = old.map(seen)
  const news = fresh.map(seen)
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
  // A pair with a row that its twin has taken is never looked at.
  const pairs: Pair[] = olds
    .filter(row => !placed.has(row.index))
    .flatMap(row =>
      (byKey.get(row.key) ?? [])
        .filter(other => !taken.has(other.index))
        .map(other => {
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

  const inOld = new Index(olds)
  const inNew = new Index(news)
  /** Whether a row of an index, but of another key, agrees with a row in more than `agreed`. */
  const likerElsewhere = (index: Index, row: Seen, key: string, agreed: number): boolean =>
    [...index.atLeast(row, agreed + 1)].some(
      other => other.key !== key && agreement(row, other) > agreed
    )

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
      (agreed < row.filled.size && likerElsewhere(inNew, row, row.key, agreed)) ||
      (agreed < match.filled.size && likerElsewhere(inOld, match, row.key, agreed))
    return doubtful ? 'unsure' : at
  })

  const byKeyAll = groupBy(news, row => row.key)
  const oldKeys = new Set(olds.map(row => row.key))
  const newKeys = new Set(news.map(row => row.key))
  /** The rows of the old page whose ids, or without any their values, the new one does not have. */
  const orphans = olds.filter(row => !newKeys.has(row.key))
  /** The rows of the new page with ids that the old one does not have. */
  const renamed = news.filter(row => row.hasId && !oldKeys.has(row.key))

  const amongOrphans = new Index(orphans)
  const amongRenamed = new Index(renamed)
  /** Whether no other row of either page has this value in that field. */
  const alone = (name: string, value: string): boolean =>
    inOld.having(name, value).length === 1 && inNew.having(name, value).length === 1
  /** Whether two rows agree in such a value. */
  const telling = (row: Seen, other: Seen): boolean =>
    [...row.filled].some(
      ([name, value]) => other.filled.get(name) === value && alone(name, value)
    )
  /** The rows with new ids that may have half of a row's values, or one that tells. */
  const mayBe = (row: Seen): Set<Seen> => {
    const rows = amongRenamed.atLeast(row, Math.max(1, Math.ceil(row.filled.size / 2)))
    for (const [name, value] of row.filled) {
      if (alone(name, value)) for (const other of amongRenamed.having(name, value)) rows.add(other)
    }
    return rows
  }

  /** The rows with new ids that a row may be, the likeliest first. */
  const alike = (row: Seen): { at: number; agreed: number; telling: boolean }[] =>
    [...mayBe(row)]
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
      ![...amongOrphans.atLeast(news[best.at]!, best.agreed)].some(
        other => other !== row && agreement(other, news[best.at]!) >= best.agreed
      ) &&
      // Without an id the row may as well be one that was only edited.
      (row.hasId ||
        ![...inNew.atLeast(row, best.agreed)].some(
          o => o.index !== best.at && agreement(row, o) >= best.agreed
        ))
    sure[row.index] = certain ? best.at : 'unsure'
  }

  /**
   * The rows of the new page that one of the old may be, the likeliest first: those with its ids,
   * and those of no other old row that are more like it than any of these, in half of what is
   * filled at least.
   */
  let taking: Set<Found> | undefined
  const likely = (from: number): number[] => {
    const row = olds[from]!
    taking ??= new Set(sure)
    /** Whether another old row is surely the one there. */
    const claimed = (at: number): boolean => taking!.has(at) && sure[from] !== at
    const gone = !newKeys.has(row.key)
    if (gone && row.hasId) {
      return alike(row).flatMap(o => (claimed(o.at) ? [] : [o.at]))
    }
    const given = new Set(gone ? alike(row).map(o => o.at) : [])
    const withKey = byKeyAll.get(row.key) ?? []
    const best = Math.max(0, ...withKey.map(other => agreement(row, other)))
    // Beside those with its key and those given, only rows liker than these, in half at least.
    const liker = inNew.atLeast(row, Math.max(best + 1, Math.ceil(row.filled.size / 2)))
    const scored = [...new Set([...withKey, ...liker, ...[...given].map(at => news[at]!)])].map(
      other => ({
        at: other.index,
        same: other.key === row.key,
        agreed: agreement(row, other)
      })
    )
    return scored
      .filter(
        o =>
          o.same ||
          (!claimed(o.at) &&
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

const tablesOfRows = new WeakMap<Page, Map<number, number>>()

export function tableOf(page: Page, row: number): number {
  let tables = tablesOfRows.get(page)
  if (!tables) {
    tables = new Map(page.tables.flatMap((table, i) => table.rows.map(r => [r, i] as const)))
    tablesOfRows.set(page, tables)
  }
  return tables.get(row) ?? -1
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
