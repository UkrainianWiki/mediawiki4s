// Following the rows of a list page from one version of it to a later one: which row of the new
// text each row of the old one is, is gone, or may be one of several.
import { valueOf, type Page, type Row } from './page.ts'

/**
 * Where a row of the old page stands in the new one: its index there, or that it is not found, or
 * that it cannot be told which row it is.
 */
export type Found = number | 'gone' | 'unsure'

/** What tells the rows of a list apart, as its configuration says. */
export interface RowRules {
  /** The fields that together are a row's id. */
  idFields: string[]
  /** The form of an id, the fields of one joined with a hyphen. */
  idPattern?: string
  /** The fields whose values many monuments share, which tell no row by itself. */
  commonFields: string[]
}

/** Where the rows of one page stand in another, and for one in doubt what it may be there. */
interface Following {
  found: Found[]
  likely: (from: number) => number[]
}

/** The same, with the table of the new page that one of the old is, when that can be told. */
interface Followed extends Following {
  tableThrough: (table: number) => number | undefined
  /** Whether ids are a placeholder, which tells no row: see placeholders. */
  placeholder: (ids: string[]) => boolean
  /** Set when the versions in between were left out, since following them would take too long. */
  versionsIgnored?: true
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

/**
 * What is known of an old row at a version: its row, those it may be, or that it is not there, with
 * the row it was last and whether it still stands on the page spoilt, so that it cannot be followed.
 */
type State = { at: number } | { may: number[] } | { lost: Seen; spoilt: boolean }

/**
 * Where each row of `old` stands in `fresh`, followed through the versions saved in between, which
 * tell an id that left the page and came back on another monument.
 *
 * Rows are followed from each version to the next, and the steps composed: a row in doubt at one
 * step stays in doubt, a row gone at one stays gone, but in two cases.
 * - A row that went comes back in a row that can be changed, that no row of the version before was
 *   followed to and under whose ids no other row stood there, with no value of the row as the
 *   person saw it replaced by another: every value as it was last seen or
 *   as the person saw it, or as it was last seen but for values left out or added, one of them
 *   telling: a value no other row of either page has, of a field whose values are not common by
 *   nature (`commonFields`: towns, choices and the like, which on a short page one row may hold
 *   alone). A corrected id is followed by such a value too.
 * - A row spoilt (not changeable, as with a stray parameter) is followed again once it is mended.
 *
 * Where the steps and the comparison of `old` with `fresh` alone disagree, the person is asked, with
 * the rows of both: the steps are sure of a row and the comparison of another, or the steps leave a
 * row gone or in doubt and the comparison has rows for it. The one exception is a row that stood
 * spoilt in every version since it was lost: where the comparison is sure of it and no value of it
 * is replaced, it is that row.
 *
 * A table is known where the comparison of `old` with `fresh` and the steps name the same one.
 *
 * Where following through the versions would take too long (see WORK_LIMIT), as on a long page
 * renumbered in every version, they are ignored, and `versionsIgnored` says so.
 */
export function followThrough(
  old: Page,
  between: Page[],
  fresh: Page,
  rules: RowRules
): Followed {
  const common = new Set(rules.commonFields)
  const placeholder = placeholders(rules, [old, ...between, fresh])
  const cache = new Map<Row, Seen>()
  const seen = (row: Row): Seen => {
    let known = cache.get(row)
    if (!known) cache.set(row, (known = see(row, rules.idFields, common, placeholder)))
    return known
  }
  const pages = [old, ...between, fresh].filter((page, i, all) => page.text !== all[i - 1]?.text)
  /** What the two ends alone tell, as with no versions in between. */
  const ends = (): Followed => {
    const following = step(old, fresh, seen)
    const tableThrough = (table: number): number | undefined =>
      tableIn(old, fresh, table, following.found)
    return { ...following, tableThrough, placeholder }
  }
  if (pages.length <= 2) return ends()
  const persons = old.rows.map(seen)
  const followed = within(WORK_LIMIT, () => {
    const steps: { before: Page; after: Page; found: Found[] }[] = []
    let states: State[] = old.rows.map(row => ({ at: row.index }))
    for (const [i, page] of pages.slice(1).entries()) {
      const before = pages[i]!
      const held = claimedBy(states)
      const { found, likely } = step(before, page, seen)
      steps.push({ before, after: page, found })
      const onward = (row: number): number[] => {
        const at = found[row]
        if (typeof at === 'number') return [at]
        return at === 'unsure' ? likely(row) : []
      }
      const stays = spoiltOn(page, seen)
      const last = page === fresh
      states = states.map((state, row): State => {
        if ('lost' in state) return state
        if ('may' in state) return { may: [...new Set(state.may.flatMap(onward))] }
        const at = found[state.at]
        if (typeof at === 'number') return { at }
        if (at === 'unsure') return { may: likely(state.at) }
        return { lost: seen(before.rows[state.at]!), spoilt: stays(persons[row]!) }
      })
      // On the last page it is for the comparison of the two ends to say.
      if (!last) {
        mend(states, page, persons, seen)
        // Only now: what is mended is looked for by the flag that it was spoilt.
        states = states.map((state, row): State =>
          'lost' in state && state.spoilt && !stays(persons[row]!)
            ? { lost: state.lost, spoilt: false }
            : state
        )
      }
      bringBack(states, { old: persons, before, held, page, found, seen })
    }
    return { states, steps }
  })
  if (followed === undefined) return { ...ends(), versionsIgnored: true }
  const { states, steps } = followed

  const direct = step(old, fresh, seen)
  merge(states, direct, persons, fresh.rows.map(seen))

  const claimed = claimedBy(states)
  const found: Found[] = states.map(state => {
    if ('at' in state) return state.at
    return 'may' in state && state.may.length > 0 ? 'unsure' : 'gone'
  })
  const tableThrough = (table: number): number | undefined => {
    const named = tableIn(old, fresh, table, direct.found)
    let at: number | undefined = table
    for (const pair of steps) {
      at = tableIn(pair.before, pair.after, at, pair.found)
      if (at === undefined) return undefined
    }
    return at === named ? at : undefined
  }
  return {
    found,
    tableThrough,
    placeholder,
    likely: from => {
      const state = states[from]!
      if ('at' in state) return [state.at]
      return 'may' in state ? state.may.filter(at => !claimed.has(at)) : []
    }
  }
}

/**
 * Which ids are written in place of one, as `S/N` on many rows, and tell no row by themselves:
 * those not of the pattern, or, without one, those that stand on two rows of a page or more.
 */
function placeholders({ idFields, idPattern }: RowRules, pages: Page[]): (ids: string[]) => boolean {
  if (idPattern !== undefined) {
    const pattern = new RegExp(idPattern)
    return ids => !pattern.test(ids.join('-'))
  }
  const doubled = new Set<string>()
  for (const page of pages) {
    const held = new Set<string>()
    for (const row of page.rows) {
      const key = JSON.stringify(idFields.map(field => valueOf(row, field)))
      if (held.has(key)) doubled.add(key)
      else held.add(key)
    }
  }
  return ids => doubled.has(JSON.stringify(ids))
}

/** The rows of the newer page that old rows are surely in. */
function claimedBy(states: State[]): Set<number> {
  return new Set(states.flatMap(state => ('at' in state ? [state.at] : [])))
}

/** Whether a row stands on a page among those that cannot be changed, half of it at least. */
function spoiltOn(page: Page, seen: (row: Row) => Seen): (person: Seen) => boolean {
  const spoilt = [...unchangeable(page)].map(index => seen(page.rows[index]!))
  const byKey = groupBy(spoilt, row => row.key)
  return person =>
    (byKey.get(person.key) ?? []).some(row => agreement(person, row) * 2 >= person.filled.size)
}

/** Whether a value of a row as the person saw it has another in its place. */
function replaced(person: Seen, now: Seen): boolean {
  return [...person.filled].some(([name, value]) => (now.filled.get(name) ?? value) !== value)
}

/**
 * Whether a row is one that was, come back: every value the same, or the same ids and no value of
 * the old one replaced by another, three of them at least still there and three quarters.
 */
function asItWas(was: Seen, now: Seen): boolean {
  if (was.values === now.values) return true
  if (!was.hasId || was.key !== now.key || replaced(was, now)) return false
  let kept = 0
  for (const [name, value] of was.filled) if (now.filled.get(name) === value) kept += 1
  return kept >= 3 && kept * 4 >= was.filled.size * 3
}

/**
 * Whether a row that is not the same in every value may be taken for one that was: a monument given
 * the id of one that went has, in a list of like monuments, much of it, so a value must still be
 * there that only one row of either page has.
 */
function cameBack(person: Seen, now: Seen, olds: Index, news: Index): boolean {
  return person.own.some(
    ([name, value]) =>
      now.filled.get(name) === value &&
      olds.having(name, value).length === 1 &&
      news.having(name, value).length === 1
  )
}

/** A row that stood spoilt and is mended is followed again, where only one row can be it. */
function mend(states: State[], page: Page, persons: Seen[], seen: (row: Row) => Seen): void {
  const claimed = claimedBy(states)
  const unusable = unchangeable(page)
  const news = page.rows.map(seen)
  const byKey = groupBy(
    news.filter(row => !unusable.has(row.index) && !claimed.has(row.index)),
    row => row.key
  )
  const stays = spoiltOn(page, seen)
  const [inOld, inNew] = [new Index(persons), new Index(news)]
  states.forEach((state, row) => {
    const person = persons[row]!
    if (!('lost' in state) || !state.spoilt || stays(person)) return
    const [back, ...others] = byKey.get(person.key) ?? []
    if (back === undefined || others.length > 0 || claimed.has(back.index)) return
    if (!asItWas(person, back) || !cameBack(person, back, inOld, inNew)) return
    states[row] = { at: back.index }
    claimed.add(back.index)
  })
}

/**
 * The rows that went are found again among those of a page that no row of the version before was
 * followed to, that can be changed, whose ids no row of that version had but those the old rows
 * were in (another monument may stand under an id before it is like the one that went), and that
 * replace no value of the row as the person saw it (one that cannot be changed comes back only with
 * every value as the person saw it): those with every value as last seen, when as many are so as
 * went, in their order, and then those that are as they were, or as the person saw them, and can be
 * no other, either way.
 */
function bringBack(
  states: State[],
  at: {
    old: Seen[]
    before: Page
    /** The rows of the version before that old rows were in. */
    held: Set<number>
    page: Page
    found: Found[]
    seen: (row: Row) => Seen
  }
): void {
  const lost = states.flatMap((state, row) =>
    'lost' in state ? [{ row, was: state.lost, person: at.old[row]! }] : []
  )
  if (lost.length === 0) return
  const claimed = claimedBy(states)
  const followed = new Set(at.found)
  const news = at.page.rows.map(at.seen)
  const others = new Set(
    at.before.rows.filter(row => !at.held.has(row.index)).map(row => at.seen(row).key)
  )
  const unusable = unchangeable(at.page)
  const seenByPerson = new Set(lost.map(({ person }) => person.values))
  const free = news.filter(
    row =>
      !claimed.has(row.index) &&
      !followed.has(row.index) &&
      (!unusable.has(row.index) || seenByPerson.has(row.values)) &&
      !others.has(row.key)
  )
  /** Whether a row may be the person's: one that cannot be changed only just as it was seen. */
  const may = (person: Seen, now: Seen): boolean =>
    !unusable.has(now.index) || now.values === person.values
  const there = groupBy(free, row => row.values)
  const returned = new Set<number>()
  const take = (row: number, to: number): void => {
    states[row] = { at: to }
    returned.add(to)
  }
  for (const [values, rows] of groupBy(lost, ({ was }) => was.values)) {
    const back = there.get(values)
    if (back?.length !== rows.length) continue
    rows.forEach(({ row, person }, i) => {
      if (!replaced(person, back[i]!) && may(person, back[i]!)) take(row, back[i]!.index)
    })
  }
  const left = groupBy(
    lost.filter(({ row }) => !('at' in states[row]!)),
    ({ was }) => was.key
  )
  const withKey = groupBy(
    free.filter(row => !returned.has(row.index)),
    row => row.key
  )
  const [inOld, inNew] = [new Index(at.old), new Index(news)]
  for (const [key, rows] of left) {
    const back = withKey.get(key)
    if (rows.length !== 1 || back?.length !== 1) continue
    const [{ row, was, person }] = rows as [(typeof rows)[number]]
    const now = back[0]!
    const same = now.values === person.values
    const changed =
      may(person, now) &&
      asItWas(was, now) &&
      !replaced(person, now) &&
      cameBack(person, now, inOld, inNew)
    if (same || changed) {
      take(row, now.index)
    }
  }
}

/** Sets the comparison of the two ends against the steps: where they disagree, both are offered. */
function merge(states: State[], direct: Following, persons: Seen[], news: Seen[]): void {
  const directly = new Set(direct.found)
  states.forEach((state, row) => {
    if (!('at' in state)) return
    const to = direct.found[row]
    if (to === state.at) return
    if (typeof to === 'number' || directly.has(state.at)) states[row] = { may: [state.at] }
  })
  const claimed = claimedBy(states)
  const [inOld, inNew] = [new Index(persons), new Index(news)]
  states.forEach((state, row) => {
    const to = direct.found[row]
    const person = persons[row]!
    if (!('lost' in state) || !state.spoilt || typeof to !== 'number' || claimed.has(to)) return
    if (!asItWas(person, news[to]!) || !cameBack(person, news[to]!, inOld, inNew)) return
    states[row] = { at: to }
    claimed.add(to)
  })
  states.forEach((state, row) => {
    if ('at' in state) return
    const person = persons[row]!
    const to = direct.found[row]
    const theirs = typeof to === 'number' ? [to] : to === 'unsure' ? direct.likely(row) : []
    const ours = 'may' in state ? state.may : []
    // The likest to the row the person saw first.
    const may = [...new Set([...ours, ...theirs])]
      .filter(at => !claimed.has(at))
      .sort((a, b) => agreement(person, news[b]!) - agreement(person, news[a]!))
    if (may.length > 0) states[row] = { may }
  })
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
  /** Whether its ids are a placeholder, which other rows may have just as well. */
  placeholder: boolean
  /** Every value, an empty one as an absent one. */
  values: string
  /** The values that are filled, but the ids. */
  filled: Map<string, string>
  /** Those of them that may tell the row from others: not of a field whose values are common. */
  own: [string, string][]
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
    const asked = lists.sort((a, b) => a.length - b.length).slice(0, ask)
    return new Set(asked.flat())
  }
}

function see(
  row: Row,
  idFields: string[],
  common: Set<string>,
  placeholderIds: (ids: string[]) => boolean
): Seen {
  const all = [...new Set(row.params.map(p => p.name))]
    .sort()
    .flatMap((name): [string, string][] => {
      const value = valueOf(row, name)
      return value === '' ? [] : [[name, value]]
    })
  const values = JSON.stringify(all)
  const ids = idFields.map(field => valueOf(row, field))
  const hasId = ids.some(id => id !== '')
  const placeholder = hasId && placeholderIds(ids)
  const key = hasId ? JSON.stringify(ids) : values
  const filled = new Map(all.filter(([name]) => !idFields.includes(name)))
  const own = [...filled].filter(([name]) => !common.has(name))
  return { index: row.index, key, hasId, placeholder, values, filled, own }
}

/** The pairs of rows ever compared, the measure of the work done: the same on every machine. */
let compared = 0

/** The count at which the work that is under way stops: see within. */
let ceiling = Infinity

class OutOfWork extends Error {}

/** Counts a pair of rows, before it is compared. */
function count(): void {
  compared += 1
  if (compared > ceiling) throw new OutOfWork()
}

/** What `work` gives, or nothing where it would compare more than `limit` pairs of rows. */
function within<T>(limit: number, work: () => T): T | undefined {
  ceiling = compared + limit
  try {
    return work()
  } catch (error) {
    if (error instanceof OutOfWork) return undefined
    throw error
  } finally {
    ceiling = Infinity
  }
}

/** How many pairs of rows have been compared so far. */
export const workDone = (): number => compared

/**
 * The most pairs of rows that are compared to follow them through the versions in between, a few
 * seconds' work; beyond it the versions are ignored.
 */
const WORK_LIMIT = 2_000_000

/** How many of the filled values of a row, beside the ids, another has too. */
function agreement(row: Seen, other: Seen): number {
  count()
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
          // A pair of rows equal in every value is one to count, though nothing is compared.
          const same = row.values === other.values
          if (same) count()
          const score = same ? Infinity : agreement(row, other)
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

  /** Whether no other row of either page has this value in that field. */
  const alone = (name: string, value: string): boolean =>
    inOld.having(name, value).length === 1 && inNew.having(name, value).length === 1
  /**
   * Whether a row's values say that another is it: one that tells, and all of them, or three and
   * three quarters.
   */
  const surely = (row: Seen, other: Seen, agreed: number): boolean =>
    (agreed === row.filled.size || (agreed >= 3 && agreed * 4 >= row.filled.size * 3)) &&
    row.own.some(([name, value]) => other.filled.get(name) === value && alone(name, value))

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
      // A placeholder says nothing, so the other values must say as much as for a corrected id.
      (row.placeholder && row.values !== match.values && !surely(row, match, agreed)) ||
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
  /** The rows with new ids that may have half of a row's values, or one that tells. */
  const mayBe = (row: Seen): Set<Seen> => {
    const rows = amongRenamed.atLeast(row, Math.max(1, Math.ceil(row.filled.size / 2)))
    for (const [name, value] of row.own) {
      if (alone(name, value)) for (const other of amongRenamed.having(name, value)) rows.add(other)
    }
    return rows
  }

  /** The rows with new ids that a row may be, the likeliest first. */
  const alike = (row: Seen): { at: number; agreed: number; telling: boolean }[] => {
    const own = row.own.filter(([name, value]) => alone(name, value))
    return [...mayBe(row)]
      .map(other => ({
        at: other.index,
        agreed: agreement(row, other),
        // Whether the two agree in such a value.
        telling: own.some(([name, value]) => other.filled.get(name) === value)
      }))
      .filter(o => o.agreed > 0 && (o.telling || o.agreed * 2 >= row.filled.size))
      .sort((a, b) => b.agreed - a.agreed || Number(b.telling) - Number(a.telling) || a.at - b.at)
  }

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
