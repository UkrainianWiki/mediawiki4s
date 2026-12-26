// What a person's actions make of the changes of a page, and the order the rows then stand in.
// Every function gives back the list it was given when nothing changes.
import { trimmed, type Change, type Place, type Source } from '../wikitext/change.ts'
import { valueOf, type Page } from '../wikitext/page.ts'

/** A change, and for an add the key of its row. */
export interface Entry {
  change: Change
  key?: number
}

/** A page and the keys of its rows. */
export interface Sheet {
  page: Page
  /** The key of the first row, the others following it, where `keys` does not tell them. */
  first: number
  /** The keys by the rows' places, once mends have added or taken rows. */
  keys?: number[]
  /** The values of the rows that a mend took off the page, by key. */
  removed?: ReadonlyMap<number, ReadonlyMap<string, string>>
  /** By key, the rows that a mend has written, with the fields whose values it changed. */
  mended?: ReadonlyMap<number, ReadonlySet<string>>
}

export const keyOf = (sheet: Sheet, row: number): number => sheet.keys?.[row] ?? sheet.first + row

/** A row where it will stand: one of the page, or one that an add or a move puts there. */
export type Slot = { row: number; entry?: Entry } | { row?: undefined; entry: Entry }

type Add = Extract<Change, { kind: 'add' }>
type Move = Extract<Change, { kind: 'move' }>

const person: Source = { kind: 'person' }

export function indexOf({ page, first, keys }: Sheet, key: number): number | undefined {
  const index = keys ? keys.indexOf(key) : key - first
  return page.rows[index] === undefined ? undefined : index
}

const addOf = (entries: Entry[], key: number): Entry | undefined =>
  entries.find(entry => entry.key === key)

const moveOf = (entries: Entry[], row: number): Entry | undefined =>
  entries.find(({ change }) => change.kind === 'move' && change.row === row)

export const isDeleted = (entries: Entry[], row: number): boolean =>
  entries.some(({ change }) => change.kind === 'delete' && change.row === row)

/** The place of an add or a move as applyChanges takes it: the end of a table is its last row. */
function gap(page: Page, { after, table }: Add | Move): string {
  return `${table} ${after ?? page.tables[table]?.rows.at(-1) ?? 'start'}`
}

/** The rows of each table in the order they will have. */
export function layout({ page }: Sheet, entries: Entry[]): Slot[][] {
  const gone = new Set<number>()
  const gaps = new Map<string, Slot[]>()
  for (const entry of entries) {
    const { change } = entry
    if (change.kind === 'delete' || change.kind === 'move') gone.add(change.row)
    if (change.kind !== 'add' && change.kind !== 'move') continue
    if (change.kind === 'move' && isDeleted(entries, change.row)) continue
    const at = gap(page, change)
    const slot = change.kind === 'add' ? { entry } : { row: change.row, entry }
    const there = gaps.get(at)
    if (there) there.push(slot)
    else gaps.set(at, [slot])
  }
  return page.tables.map((table, t) => [
    ...(gaps.get(`${t} start`) ?? []),
    ...table.rows.flatMap(row => [
      ...(gone.has(row) ? [] : [{ row }]),
      ...(gaps.get(`${t} ${row}`) ?? [])
    ])
  ])
}

const orderOf = (sheet: Sheet, entries: Entry[]): string =>
  JSON.stringify(layout(sheet, entries).map(table => table.map(s => s.row ?? `+${s.entry.key}`)))

/**
 * The entries with an add or a move put right after the row of `anchor`, or at the start or the end
 * of the table. Of the rows put at one place, applyChanges writes the first of the list first.
 */
function insert(
  sheet: Sheet,
  entries: Entry[],
  { change, key }: Entry,
  anchor: number | 'start' | null,
  table: number
): Entry[] | undefined {
  const { page } = sheet
  if (page.tables[table] === undefined) return undefined
  const entry = (after: Place, t: number): Entry => ({
    change: { ...(change as Add | Move), after, table: t },
    ...(key !== undefined && { key })
  })
  const into = (at: number, made: Entry): Entry[] => entries.toSpliced(at, 0, made)
  const firstAt = (made: Entry): Entry[] => {
    const wanted = gap(page, made.change as Add | Move)
    const at = entries.findIndex(
      ({ change: other }) =>
        (other.kind === 'add' || other.kind === 'move') && gap(page, other) === wanted
    )
    return into(at < 0 ? entries.length : at, made)
  }
  if (anchor === null) return into(entries.length, entry(null, table))
  if (anchor === 'start') return firstAt(entry('start', table))
  const index = indexOf(sheet, anchor)
  if (index !== undefined && isDeleted(entries, index)) return undefined
  const put = addOf(entries, anchor) ?? (index === undefined ? undefined : moveOf(entries, index))
  if (put) {
    const { after, table: t } = put.change as Add | Move
    return into(entries.indexOf(put) + 1, entry(after, t))
  }
  if (index === undefined) return undefined
  const own = page.tables.findIndex(t => t.rows.includes(index))
  return firstAt(entry(index, own))
}

export function addRow(
  sheet: Sheet,
  entries: Entry[],
  key: number,
  values: [string, string][],
  anchor: number | 'start' | null,
  table: number
): Entry[] {
  const change: Add = { kind: 'add', after: null, table, values, source: person }
  return insert(sheet, entries, { change, key }, anchor, table) ?? entries
}

export function moveRow(
  sheet: Sheet,
  entries: Entry[],
  key: number,
  anchor: number | 'start' | null,
  table: number
): Entry[] {
  if (anchor === key) return entries
  const added = addOf(entries, key)
  const row = indexOf(sheet, key)
  if (!added && (row === undefined || isDeleted(entries, row))) return entries
  const old = added ?? moveOf(entries, row!)
  const without = entries.filter(entry => entry !== old)
  const moved: Entry = added ?? {
    change: { kind: 'move', row: row!, after: null, table, source: person }
  }
  let next = insert(sheet, without, moved, anchor, table)
  if (!next) return entries
  // A row put back where it was read is not moved.
  if (!added && orderOf(sheet, next) === orderOf(sheet, without)) next = without
  return orderOf(sheet, next) === orderOf(sheet, entries) ? entries : next
}

export function removeRow(sheet: Sheet, entries: Entry[], key: number): Entry[] {
  if (addOf(entries, key)) return entries.filter(entry => entry.key !== key)
  const row = indexOf(sheet, key)
  if (row === undefined || isDeleted(entries, row)) return entries
  const others = entries.filter(({ change }) => change.kind === 'add' || change.row !== row)
  return [...others, { change: { kind: 'delete', row, source: person } }]
}

/** The pairs with the field set, a new one placed by the order of fields. */
export function withField(
  values: [string, string][],
  order: string[],
  field: string,
  value: string
): [string, string][] {
  const at = values.findIndex(([name]) => name === field)
  if (at >= 0) return values.with(at, [field, value])
  const rank = order.indexOf(field)
  const higher = rank < 0 ? -1 : values.findIndex(([name]) => order.indexOf(name) > rank)
  return values.toSpliced(higher < 0 ? values.length : higher, 0, [field, value])
}

/** A value set back to what was read leaves no change. */
export function setValue(
  sheet: Sheet,
  entries: Entry[],
  order: string[],
  key: number,
  field: string,
  to: string,
  source: Source = person
): Entry[] {
  const value = trimmed(to)
  const added = addOf(entries, key)
  if (added) {
    const change = added.change as Add
    const now = change.values.find(([name]) => name === field)?.[1]
    if (value === (now ?? '')) return entries
    const values = withField(change.values, order, field, value)
    return entries.map(entry => (entry === added ? { key, change: { ...change, values } } : entry))
  }
  const row = indexOf(sheet, key)
  if (row === undefined || isDeleted(entries, row)) return entries
  const from = valueOf(sheet.page.rows[row]!, field)
  const at = entries.findIndex(
    ({ change }) => change.kind === 'set' && change.row === row && change.field === field
  )
  const old = entries[at]?.change
  if (value === from) return at < 0 ? entries : entries.toSpliced(at, 1)
  if (old?.kind === 'set' && old.to === value) return entries
  const made: Entry = { change: { kind: 'set', row, field, from, to: value, source } }
  return at < 0 ? [...entries, made] : entries.with(at, made)
}
