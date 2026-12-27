// What a sent save was to leave on the page, and whether a revision holds it. An account and a
// summary only name the revisions that may be the save: what stands in one decides.
import type { ListConfig } from '../../config/lists.ts'
import type { Change } from '../wikitext/change.ts'
import { mendedText, type Mend } from '../wikitext/mend.ts'
import { readPage, valueOf, type Page, type Row } from '../wikitext/page.ts'
import { keyOf, layout, type Entry, type Sheet, type Slot } from './rows.ts'

type Values = [string, string][]

/** A row as it can be found in another revision. */
export interface Mark {
  /** Its id, where no other row of the page it was taken from has it. */
  id?: string
  /** Its filled values. */
  values: Values
  /** How many rows of the sent page are so. */
  count: number
}

/** A change as the list tells it, to say which of the sent ones are listed no more. */
export interface Item {
  kind: 'value' | 'added' | 'removed' | 'moved'
  row: string
  field?: string
  value?: string
}

export interface Left {
  /** Rows that were given values, each to stand in its own row and field; new ones too. */
  rows: (Mark & { given: Values })[]
  gone: (Mark & { withId: number })[]
  /** Rows moved and new ones: where they stand among their neighbours. */
  moved: { row: Mark; before?: Mark; after?: Mark; heading: string }[]
  /** Lines that the person's wikitext made, for what of it is in no value. */
  pieces: { text: string; count: number }[]
  items: Item[]
}

/**
 * A pipe trick, a signature or a substitution: what stands on the page is not what was sent, and a
 * save that holds one cannot be told by its content.
 */
const rewritten = /\[\[[^[\]]*\|\s*\]\]|~~~|\{\{\s*(?:safe)?subst:/i

/** As the wiki stores it. */
const stored = (value: string): string => value.normalize('NFC').trimEnd()

type Ids = Pick<ListConfig, 'idFields'>

function idOf(row: Row, { idFields }: Ids): string | undefined {
  const parts = idFields.map(field => stored(valueOf(row, field)))
  return parts.every(part => part !== '' && !rewritten.test(part)) ? parts.join('-') : undefined
}

const filled = (row: Row): Values =>
  [...new Set(row.params.map(param => param.name))]
    .filter(name => valueOf(row, name) !== '')
    .sort()
    .map(name => [name, stored(valueOf(row, name))])

/** The rows of a page by what tells them, made once: a save may ask about every row. */
interface Index {
  values: Map<string, Row[]>
  ids: Map<string, Row[]>
  /** By the row's index. */
  headings: string[]
}

const indexes = new WeakMap<Page, Index>()

function indexOf(page: Page, ids: Ids): Index {
  const made = indexes.get(page)
  if (made) return made
  const index: Index = { values: new Map(), ids: new Map(), headings: [] }
  const put = (map: Map<string, Row[]>, key: string, row: Row): void => {
    const rows = map.get(key)
    if (rows) rows.push(row)
    else map.set(key, [row])
  }
  for (const row of page.rows) {
    put(index.values, JSON.stringify(filled(row)), row)
    const id = idOf(row, ids)
    if (id !== undefined) put(index.ids, id, row)
  }
  for (const { heading, rows } of page.tables) for (const at of rows) index.headings[at] = heading
  indexes.set(page, index)
  return index
}

const sameRows = (page: Page, values: Values, ids: Ids): Row[] =>
  indexOf(page, ids).values.get(JSON.stringify(values)) ?? []

const withId = (page: Page, id: string, ids: Ids): Row[] => indexOf(page, ids).ids.get(id) ?? []

function markOf(row: Row, of: Page, sent: Page, ids: Ids): Mark {
  const values = filled(row)
  const id = idOf(row, ids)
  return {
    ...(id !== undefined && withId(of, id, ids).length === 1 && { id }),
    values,
    count: sameRows(sent, values, ids).length
  }
}

/** By its id where that is one row's, else by all it holds where one row alone is so. */
function find(page: Page, mark: Mark, ids: Ids): Row | undefined {
  if (mark.id !== undefined) {
    const found = withId(page, mark.id, ids)
    if (found.length === 1) return found[0]
  }
  const same = sameRows(page, mark.values, ids)
  return same.length === 1 ? same[0] : undefined
}

const occurrences = (text: string, piece: string): number => text.split(piece).length - 1

const headingOf = (page: Page, row: number, ids: Ids): string => indexOf(page, ids).headings[row]!

/** Whether a revision holds everything that the save was to leave. */
export function stands(left: Left, page: Page, ids: Ids): boolean {
  const rows = left.rows.every(mark => {
    const own = mark.id === undefined ? [] : withId(page, mark.id, ids)
    return own.length === 1
      ? mark.given.every(([field, value]) => stored(valueOf(own[0]!, field)) === value)
      : sameRows(page, mark.values, ids).length >= mark.count
  })
  const gone = left.gone.every(
    mark =>
      mark.id !== undefined &&
      sameRows(page, mark.values, ids).length <= mark.count &&
      withId(page, mark.id, ids).length <= mark.withId
  )
  const moved = left.moved.every(({ row, before, after, heading }) => {
    const at = find(page, row, ids)?.index
    if (at === undefined || headingOf(page, at, ids) !== heading) return false
    const beside = (mark: Mark | undefined, stands: (other: number) => boolean): boolean => {
      if (!mark) return true
      const other = find(page, mark, ids)?.index
      return other !== undefined && stands(other)
    }
    return beside(before, first => first < at) && beside(after, next => at < next)
  })
  const text = stored(page.text)
  const pieces = left.pieces.every(piece => occurrences(text, piece.text) >= piece.count)
  return rows && gone && moved && pieces
}

/** What a row is called where its change is told. */
const nameOf = (values: Values, { idFields }: Ids): string => {
  const own = idFields.map(field => values.find(([name]) => name === field)?.[1] ?? '')
  return own.every(part => part !== '') ? own.join('-') : (values.find(([, v]) => v !== '')?.[1] ?? '')
}

/** The changes of rows, `page` being the one with the mends that they speak of. */
export function itemsOf(page: Page, changes: readonly Change[], ids: Ids): Item[] {
  return changes.map(change => {
    if (change.kind === 'add') {
      const values = change.values.filter(([, value]) => value !== '')
      return { kind: 'added', row: nameOf(values, ids), value: JSON.stringify(values) }
    }
    const row = nameOf(filled(page.rows[change.row]!), ids)
    if (change.kind === 'set') return { kind: 'value', row, field: change.field, value: change.to }
    return { kind: change.kind === 'delete' ? 'removed' : 'moved', row }
  })
}

/** The lines about a mend, one on each side of it. */
function linesAbout(text: string, at: number, length: number): string {
  const startOf = (i: number): number => (i <= 0 ? 0 : text.lastIndexOf('\n', i - 1) + 1)
  const endOf = (i: number): number => {
    const found = text.indexOf('\n', i)
    return found < 0 ? text.length : found
  }
  return text.slice(startOf(startOf(at) - 1), endOf(endOf(at + length) + 1))
}

/** The lines that each mend made; nothing where one of them cannot be told by its lines. */
function piecesOf(read: Page, mends: Mend[], sent: string): Left['pieces'] | undefined {
  let text = read.text
  const pieces: Left['pieces'] = []
  for (const mend of mends) {
    text = mendedText(text, [mend]) ?? text
    const piece = stored(linesAbout(text, mend.at, mend.to.length))
    const count = occurrences(stored(sent), piece)
    if (piece === '' || count <= occurrences(stored(read.text), piece)) return undefined
    pieces.push({ text: piece, count })
  }
  return pieces
}

/**
 * What the save of `text` is to leave; nothing where some of it could not be compared, so that the
 * save is told by its exact text alone. `sheet` is the page with the mends and the changes of it,
 * `read` the page without them.
 */
export function leftOf(
  read: Page,
  sheet: Sheet,
  entries: Entry[],
  mends: Mend[],
  text: string,
  ids: Ids
): Left | undefined {
  const { page } = sheet
  const changes = entries.map(entry => entry.change)
  const written = [
    ...mends.map(mend => mend.to),
    ...changes.flatMap(change => {
      if (change.kind === 'set') return [change.to]
      return change.kind === 'add' ? change.values.map(([, value]) => value) : []
    })
  ]
  if (written.some(value => rewritten.test(value))) return undefined
  const sent = readPage(text, page.templates)
  const slots: (Slot & { table: number })[] = layout(sheet, entries).flatMap((list, table) =>
    list.map(slot => ({ ...slot, table }))
  )
  const pieces = piecesOf(read, mends, text)
  if (slots.length !== sent.rows.length || !pieces) return undefined
  const mark = (at: number): Mark => markOf(sent.rows[at]!, sent, sent, ids)
  const set = new Map<number, string[]>()
  for (const change of changes) {
    if (change.kind !== 'set') continue
    const fields = set.get(change.row)
    if (fields) fields.push(change.field)
    else set.set(change.row, [change.field])
  }

  const rows: Left['rows'] = []
  const moved: Left['moved'] = []
  for (const [at, slot] of slots.entries()) {
    const row = sent.rows[at]!
    const added = slot.row === undefined
    const fields = added
      ? row.params.map(param => param.name).filter(name => valueOf(row, name) !== '')
      : [...(set.get(slot.row!) ?? []), ...(sheet.mended?.get(keyOf(sheet, slot.row!)) ?? [])]
    // A new row with nothing filled is known by being there.
    if (fields.length > 0 || added) {
      const given: Values = [...new Set(fields)].map(name => [name, stored(valueOf(row, name))])
      rows.push({ ...mark(at), given })
    }
    if (!added && slot.entry?.change.kind !== 'move') continue
    const beside = (to: number): Mark | undefined =>
      slots[to]?.table === slot.table ? mark(to) : undefined
    const before = beside(at - 1)
    const after = beside(at + 1)
    const heading = headingOf(sent, at, ids)
    // Of two sections with one heading it cannot be told which the row is in.
    if (sent.tables.filter(table => table.heading === heading).length > 1) return undefined
    moved.push({ row: mark(at), ...(before && { before }), ...(after && { after }), heading })
  }
  const gone: Left['gone'] = []
  for (const change of changes) {
    if (change.kind !== 'delete') continue
    const own = markOf(page.rows[change.row]!, page, sent, ids)
    // Without an id of its own a row that is not there is not told from one changed.
    if (own.id === undefined) return undefined
    gone.push({ ...own, withId: withId(sent, own.id, ids).length })
  }
  const left: Left = { rows, gone, moved, pieces, items: itemsOf(page, changes, ids) }
  // Kept only where the sent page passes, each row found, and the page before the save does not.
  return stands(left, sent, ids) && !stands(left, read, ids) ? left : undefined
}

/** The sent items that none of those listed answers to. */
export function unlisted(sent: readonly Item[], listed: readonly Item[]): Item[] {
  const there = listed.map(item => JSON.stringify(item))
  return sent.filter(item => {
    const at = there.indexOf(JSON.stringify(item))
    if (at >= 0) there.splice(at, 1)
    return at < 0
  })
}
