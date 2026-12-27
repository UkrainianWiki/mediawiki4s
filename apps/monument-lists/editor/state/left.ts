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
  /** Its filled values, but those that the wiki writes anew at a save, whose fields `skip` names. */
  values: Values
  skip: string[]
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
  moved: { row: Mark; before?: Mark; after?: Mark; heading: string }[]
  /** Lines that the person's wikitext made, for what of it is in no value. */
  pieces: { text: string; count: number }[]
  /** The rows of the sent page. */
  size: number
  items: Item[]
}

/** A pipe trick, a signature or a substitution: what stands on the page is not what was sent. */
const rewritten = /\[\[[^[\]]*\|\s*\]\]|~~~|\{\{\s*(?:safe)?subst:/i

/** As the wiki stores it. */
const stored = (value: string): string => value.normalize('NFC').trimEnd()

type Ids = Pick<ListConfig, 'idFields'>

function idOf(row: Row, { idFields }: Ids): string | undefined {
  const parts = idFields.map(field => stored(valueOf(row, field)))
  return parts.every(part => part !== '' && !rewritten.test(part)) ? parts.join('-') : undefined
}

const filled = (row: Row, skip: readonly string[]): Values =>
  [...new Set(row.params.map(param => param.name))]
    .filter(name => !skip.includes(name) && valueOf(row, name) !== '')
    .sort()
    .map(name => [name, stored(valueOf(row, name))])

const sameRows = (page: Page, { values, skip }: Pick<Mark, 'values' | 'skip'>): Row[] => {
  const wanted = JSON.stringify(values)
  return page.rows.filter(row => JSON.stringify(filled(row, skip)) === wanted)
}

const withId = (page: Page, id: string, ids: Ids): Row[] =>
  page.rows.filter(row => idOf(row, ids) === id)

function markOf(row: Row, of: Page, sent: Page, ids: Ids): Mark {
  const skip = row.params.filter(p => rewritten.test(p.value)).map(p => p.name)
  const values = filled(row, skip)
  const id = idOf(row, ids)
  return {
    ...(id !== undefined && withId(of, id, ids).length === 1 && { id }),
    values,
    skip,
    count: sameRows(sent, { values, skip }).length
  }
}

/** By its id where that is one row's, else by all it holds where one row alone is so. */
function find(page: Page, mark: Mark, ids: Ids): Row | undefined {
  if (mark.id !== undefined) {
    const found = withId(page, mark.id, ids)
    if (found.length === 1) return found[0]
  }
  const same = sameRows(page, mark)
  return same.length === 1 ? same[0] : undefined
}

const occurrences = (text: string, piece: string): number => text.split(piece).length - 1

const headingOf = (page: Page, row: number): string =>
  page.tables.find(table => table.rows.includes(row))?.heading ?? ''

/** Whether a revision holds everything of the save that can be compared. */
export function stands(left: Left, page: Page, ids: Ids): boolean {
  const rows = left.rows.every(mark => {
    const own = mark.id === undefined ? [] : withId(page, mark.id, ids)
    return own.length === 1
      ? mark.given.every(([field, value]) => stored(valueOf(own[0]!, field)) === value)
      : sameRows(page, mark).length >= mark.count
  })
  const gone = left.gone.every(
    mark =>
      sameRows(page, mark).length <= mark.count &&
      (mark.id === undefined
        ? page.rows.length <= left.size
        : withId(page, mark.id, ids).length <= mark.withId)
  )
  const moved = left.moved.every(({ row, before, after, heading }) => {
    const at = find(page, row, ids)?.index
    if (at === undefined || headingOf(page, at) !== heading) return false
    const first = before && find(page, before, ids)?.index
    const next = after && find(page, after, ids)?.index
    return (first === undefined || first < at) && (next === undefined || at < next)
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
    const row = nameOf(filled(page.rows[change.row]!, []), ids)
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

function piecesOf(read: Page, mends: Mend[], sent: string): Left['pieces'] {
  let text = read.text
  return mends.flatMap(mend => {
    text = mendedText(text, [mend]) ?? text
    const piece = stored(linesAbout(text, mend.at, mend.to.length))
    const count = occurrences(stored(sent), piece)
    const tells = piece !== '' && count > occurrences(stored(read.text), piece)
    return tells && !rewritten.test(piece) ? [{ text: piece, count }] : []
  })
}

/**
 * What the save of `text` is to leave; nothing where there is nothing to know it by. `sheet` is
 * the page with the mends and the changes of it, `read` the page without them.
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
  const sent = readPage(text, page.templates)
  const tables = layout(sheet, entries)
  const slots: (Slot & { table: number })[] = tables.flatMap((list, table) =>
    list.map(slot => ({ ...slot, table }))
  )
  if (slots.length !== sent.rows.length) return undefined
  const changes = entries.map(entry => entry.change)
  const mark = (at: number): Mark => markOf(sent.rows[at]!, sent, sent, ids)

  const rows: Left['rows'] = []
  const moved: Left['moved'] = []
  slots.forEach((slot, at) => {
    const row = sent.rows[at]!
    const added = slot.row === undefined
    const fields = added
      ? row.params.map(param => param.name).filter(name => valueOf(row, name) !== '')
      : [
          ...changes.flatMap(c => (c.kind === 'set' && c.row === slot.row ? [c.field] : [])),
          ...(sheet.mended?.get(keyOf(sheet, slot.row!)) ?? [])
        ]
    const given: Values = [...new Set(fields)]
      .filter(field => !rewritten.test(valueOf(row, field)))
      .map(field => [field, stored(valueOf(row, field))])
    // A new row with nothing filled is known by being there.
    const blank = added && fields.length === 0
    if (given.length > 0 || blank) rows.push({ ...mark(at), given })
    if (slot.entry?.change.kind !== 'move') return
    const beside = (to: number): Mark | undefined =>
      slots[to]?.table === slot.table ? mark(to) : undefined
    const before = beside(at - 1)
    const after = beside(at + 1)
    moved.push({
      row: mark(at),
      ...(before && { before }),
      ...(after && { after }),
      heading: headingOf(sent, at)
    })
  })
  const gone = changes.flatMap(change => {
    if (change.kind !== 'delete') return []
    const own = markOf(page.rows[change.row]!, page, sent, ids)
    return [{ ...own, withId: own.id === undefined ? 0 : withId(sent, own.id, ids).length }]
  })
  const left: Left = {
    rows,
    gone,
    moved,
    pieces: piecesOf(read, mends, text),
    size: sent.rows.length,
    items: itemsOf(page, changes, ids)
  }
  // What the page held before the save as well would be found without it.
  return stands(left, read, ids) ? undefined : left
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
