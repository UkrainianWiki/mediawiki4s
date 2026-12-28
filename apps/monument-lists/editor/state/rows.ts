// What a person's actions make of the changes of a page, and the order the rows then stand in.
// Every function gives back the list it was given when nothing changes.
import { trimmed, type Change, type Place, type Source } from '../wikitext/change.ts'
import { valueOf, type Page } from '../wikitext/page.ts'

/** A change, and for an add the key of its row. */
export interface Entry {
  change: Change
  key?: number
  /** Of a removal, the changes of the row that it took the place of, which restoring gives back. */
  was?: Entry[]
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
export type Slot =
  | { row: number; entry?: Entry; removed?: true }
  | { row?: undefined; entry: Entry; removed?: undefined }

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

/**
 * The rows of each table in the order they will have. With `removed`, those that are to be removed
 * stand where they were read.
 */
export function layout({ page }: Sheet, entries: Entry[], removed = false): Slot[][] {
  const gone = new Set<number>()
  const deleted = new Set<number>()
  const gaps = new Map<string, Slot[]>()
  for (const entry of entries) {
    const { change } = entry
    if (change.kind === 'delete' || change.kind === 'move') gone.add(change.row)
    if (change.kind === 'delete') deleted.add(change.row)
    if (change.kind !== 'add' && change.kind !== 'move') continue
    if (change.kind === 'move' && isDeleted(entries, change.row)) continue
    const at = gap(page, change)
    const slot = change.kind === 'add' ? { entry } : { row: change.row, entry }
    const there = gaps.get(at)
    if (there) there.push(slot)
    else gaps.set(at, [slot])
  }
  return page.tables.map((table, t) => {
    const made: Slot[] = [...(gaps.get(`${t} start`) ?? [])]
    // What comes after a row that holds others is written after those too, so it is seen there.
    const held: { end: number; slots: Slot[] }[] = []
    const close = (before: number): void => {
      while (held.length > 0 && held.at(-1)!.end <= before) made.push(...held.pop()!.slots)
    }
    for (const row of table.rows) {
      const { span } = page.rows[row]!
      close(span.start)
      if (!gone.has(row)) made.push({ row })
      else if (removed && deleted.has(row)) made.push({ row, removed: true })
      const slots = gaps.get(`${t} ${row}`)
      if (slots) held.push({ end: span.end, slots })
    }
    close(Infinity)
    return made
  })
}

const orderOf = (sheet: Sheet, entries: Entry[]): string =>
  JSON.stringify(layout(sheet, entries).map(table => table.map(s => s.row ?? `+${s.entry.key}`)))

/**
 * The entries without the moves that leave their row where it was read, as one can be once the row
 * it was taken past has moved or gone: written, it would put the row after itself. The removed rows
 * count where they stand, so that a row seen beyond one stays moved.
 */
export function settled(sheet: Sheet, entries: Entry[]): Entry[] {
  const seen = (list: Entry[]): string =>
    JSON.stringify(layout(sheet, list, true).map(table => table.map(s => s.row ?? `+${s.entry.key}`)))
  const idle = entries.find(
    entry =>
      entry.change.kind === 'move' && seen(entries) === seen(entries.filter(one => one !== entry))
  )
  return idle ? settled(sheet, entries.filter(one => one !== idle)) : entries
}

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
  return orderOf(sheet, next) === orderOf(sheet, entries) ? entries : settled(sheet, next)
}

/** Whether a new row has nothing in it, so that there is nothing to save of it. */
export const isBlank = (change: Change): boolean =>
  change.kind === 'add' && change.values.every(([, value]) => trimmed(value) === '')

/**
 * The entries that a save writes: a new row with nothing in it stays on the screen alone, and so
 * does a move that only took a row past such a one.
 */
export function worthSaving(sheet: Sheet, entries: Entry[]): Entry[] {
  if (!entries.some(({ change }) => isBlank(change))) return entries
  return settled(sheet, entries.filter(({ change }) => !isBlank(change)))
}

export function removeRow(sheet: Sheet, entries: Entry[], key: number): Entry[] {
  if (addOf(entries, key)) return settled(sheet, entries.filter(entry => entry.key !== key))
  const row = indexOf(sheet, key)
  if (row === undefined || isDeleted(entries, row)) return entries
  const own = ({ change }: Entry): boolean => change.kind !== 'add' && change.row === row
  const taken = entries.filter(own)
  const made: Entry = {
    change: { kind: 'delete', row, source: person },
    ...(taken.length > 0 && { was: taken })
  }
  // In the place of its move, which tells where it stands among the rows put at one place.
  const moved = entries.findIndex(entry => own(entry) && entry.change.kind === 'move')
  const at = moved < 0 ? entries.length : entries.slice(0, moved).filter(e => !own(e)).length
  return settled(sheet, entries.filter(entry => !own(entry)).toSpliced(at, 0, made))
}

/** The removal of a row taken back, with what had been changed in it. */
export function restoreRow(sheet: Sheet, entries: Entry[], key: number): Entry[] {
  const row = indexOf(sheet, key)
  const at = entries.findIndex(({ change }) => change.kind === 'delete' && change.row === row)
  return at < 0 ? entries : settled(sheet, entries.toSpliced(at, 1, ...(entries[at]!.was ?? [])))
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
