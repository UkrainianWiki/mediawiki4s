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

/**
 * Where a row of the old page stands in the new one: its index there, or that it is gone, that it
 * cannot be told which row it is, or that it may only be one that has a problem now.
 */
type Found = number | 'gone' | 'unsure' | 'broken'

/** What a change becomes: the change of the new page, a conflict, or nothing left to do. */
type Outcome = Change | Conflict | undefined

/** The changes of `old` that hold on `fresh`, speaking of its rows and tables, and the rest. */
export function reapply(
  old: Page,
  fresh: Page,
  changes: Change[],
  idFields: string[]
): { changes: Change[]; conflicts: Conflict[] } {
  const found = follow(old.rows, fresh.rows, idFields)
  const rowAt = (index: number): Found => found[index] ?? 'gone'
  // Of the sets of a field the last counts, so the earlier ones must not be judged by themselves.
  const lastSets = new Map<string, Change>()
  for (const change of changes) {
    if (change.kind === 'set') lastSets.set(JSON.stringify([change.row, change.field]), change)
  }

  const set = (change: Extract<Change, { kind: 'set' }>): Outcome => {
    if (lastSets.get(JSON.stringify([change.row, change.field])) !== change) return undefined
    const row = rowAt(change.row)
    if (typeof row !== 'number') return lost(change, row)
    const now = valueOf(fresh.rows[row]!, change.field)
    if (now === trimmed(change.to)) return undefined
    if (now !== change.from) return { change, now, reason: 'value' }
    return { ...change, row, from: now }
  }

  const remove = (change: Extract<Change, { kind: 'delete' }>): Outcome => {
    const row = rowAt(change.row)
    if (row === 'gone') return undefined
    if (typeof row !== 'number') return lost(change, row)
    if (!sameValues(old.rows[change.row]!, fresh.rows[row]!)) return { change, reason: 'value' }
    return { ...change, row }
  }

  /** The place of an added or moved row in the new page. */
  const place = <C extends Add | Move>(change: C): C | Conflict => {
    if (change.after !== null) {
      const after = rowAt(change.after)
      if (typeof after !== 'number') return lost(change, after)
      // The table is that of the row, which somebody may have moved to another.
      return { ...change, after, table: fresh.tables.findIndex(t => t.rows.includes(after)) }
    }
    const table = tableIn(old, fresh, change.table)
    return table === undefined ? { change, reason: 'row-gone' } : { ...change, table }
  }

  const move = (change: Move): Outcome => {
    const row = rowAt(change.row)
    if (typeof row !== 'number') return lost(change, row)
    const placed = place(change)
    return 'reason' in placed ? placed : { ...placed, row }
  }

  const add = (change: Add): Outcome => {
    const values = new Map(change.values.map(([name, value]) => [name, trimmed(value)]))
    const ids = idFields.map(field => values.get(field) ?? '')
    const holding = (page: Page): number =>
      page.rows.filter(row => idFields.every((field, i) => valueOf(row, field) === ids[i])).length
    if (ids.some(id => id !== '') && holding(fresh) > holding(old)) {
      return { change, now: ids.filter(id => id !== '').join(' '), reason: 'value' }
    }
    return place(change)
  }

  const outcomes = changes.map(change => {
    if (change.kind === 'set') return set(change)
    if (change.kind === 'delete') return remove(change)
    return change.kind === 'move' ? move(change) : add(change)
  })
  return {
    changes: outcomes.filter(o => o !== undefined && 'kind' in o),
    conflicts: outcomes.filter(o => o !== undefined && 'reason' in o)
  }
}

function lost(change: Change, found: Exclude<Found, number>): Conflict {
  return { change, reason: found === 'unsure' ? 'which-row' : 'row-gone' }
}

/** The table of the new page with the heading of the old one, the same in order among such. */
function tableIn(old: Page, fresh: Page, table: number): number | undefined {
  const heading = old.tables[table]?.heading
  const order = old.tables.slice(0, table).filter(t => t.heading === heading).length
  return fresh.tables.flatMap((t, i) => (t.heading === heading ? [i] : []))[order]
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

/**
 * Where each row of the old page stands in the new one. A row may be one that has the same ids, or,
 * without any id, the same values. The pairs with more equal values are taken first; a pair is
 * taken only when neither row has another that is as good, so no two rows land on one.
 */
function follow(old: Row[], fresh: Row[], idFields: string[]): Found[] {
  const keyOf = (row: Row): string => {
    const ids = idFields.map(field => valueOf(row, field))
    return ids.some(id => id !== '') ? JSON.stringify(ids) : valuesOf(row)
  }
  const sound = new Map<string, number[]>()
  const broken = new Set<string>()
  for (const row of fresh) {
    const key = keyOf(row)
    if (row.problem) broken.add(key)
    else if (sound.has(key)) sound.get(key)!.push(row.index)
    else sound.set(key, [row.index])
  }

  const pairs: Pair[] = old.flatMap(row =>
    (sound.get(keyOf(row)) ?? []).map(to => {
      return { from: row.index, to, score: score(row, fresh[to]!, idFields) }
    })
  )
  const found: Found[] = old.map(row => (broken.has(keyOf(row)) ? 'broken' : 'gone'))
  const taken = new Set<number>()
  const contested = new Set<number>()
  const placed = new Set<number>()
  for (const level of [...new Set(pairs.map(p => p.score))].sort((a, b) => b - a)) {
    let open = pairs.filter(p => p.score === level && !placed.has(p.from) && !taken.has(p.to))
    while (open.length > 0) {
      const froms = countBy(open, p => p.from)
      const tos = countBy(open, p => p.to)
      const sure = open.filter(p => froms.get(p.from) === 1 && tos.get(p.to) === 1)
      if (sure.length === 0) break
      for (const { from, to } of sure) {
        found[from] = to
        placed.add(from)
        taken.add(to)
      }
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
  // A row whose only likeness went to a doubt is not known to be gone.
  for (const { from, to } of pairs) {
    if (!placed.has(from) && contested.has(to)) found[from] = 'unsure'
  }
  return found
}

/** Every value of a row, an empty one as an absent one. */
function valuesOf(row: Row): string {
  const names = [...new Set(row.params.map(p => p.name))].sort()
  return JSON.stringify(
    names.flatMap(name => (valueOf(row, name) === '' ? [] : [[name, valueOf(row, name)]]))
  )
}

/** How many filled values the two rows share, beside the ids; a row alike in all comes first. */
function score(a: Row, b: Row, idFields: string[]): number {
  if (valuesOf(a) === valuesOf(b)) return Infinity
  const names = new Set(a.params.map(p => p.name).filter(name => !idFields.includes(name)))
  return [...names].filter(name => valueOf(a, name) !== '' && valueOf(a, name) === valueOf(b, name))
    .length
}

function countBy<T, K>(items: T[], key: (item: T) => K): Map<K, number> {
  const counts = new Map<K, number>()
  for (const item of items) counts.set(key(item), (counts.get(key(item)) ?? 0) + 1)
  return counts
}
