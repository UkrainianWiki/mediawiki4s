// What a fix of a row makes of the page as the editor holds it: a value set, or a mend of its
// text, and then which row of the new page is which of the old, so that each keeps its key and the
// person's changes their rows.
import type { Change, Place } from '../wikitext/change.ts'
import type { Mend } from '../wikitext/mend.ts'
import { valueOf, type Page, type Span } from '../wikitext/page.ts'
import { keyOf, type Entry, type Sheet } from './rows.ts'

export interface Edit {
  at: Span
  to: string
}

const overlaps = (a: Span, b: Span): boolean => a.start < b.end && b.start < a.end

/**
 * The mends that make the edits, each stretch with the row it is of, so that it is found again in a
 * newer text. They are told from the last to the first, so that each finds its place.
 */
export function mendsOf(page: Page, fixes: { row?: number; edits: Edit[] }[]): Mend[] {
  const stretches = fixes
    .filter(fix => fix.edits.length > 0)
    .map(({ row, edits }) => {
      const span = row === undefined ? undefined : page.rows[row]?.span
      const starts = edits.map(edit => edit.at.start)
      const ends = edits.map(edit => edit.at.end)
      return {
        start: Math.min(...starts, span?.start ?? Infinity),
        end: Math.max(...ends, span?.end ?? -Infinity),
        edits
      }
    })
    .sort((a, b) => a.start - b.start)
  const merged: typeof stretches = []
  for (const stretch of stretches) {
    const last = merged.at(-1)
    if (last && overlaps(last, stretch)) {
      last.end = Math.max(last.end, stretch.end)
      last.edits = [...last.edits, ...stretch.edits]
    } else merged.push({ ...stretch })
  }
  return merged.toReversed().map(({ start, end, edits }) => {
    const from = page.text.slice(start, end)
    const to = edits
      .toSorted((a, b) => b.at.start - a.at.start || b.at.end - a.at.end)
      .reduce(
        (text, { at, to }) => text.slice(0, at.start - start) + to + text.slice(at.end - start),
        from
      )
    return { at: start, from, to }
  })
}

/** Where an offset of the page stands after the edits; nowhere when one of them writes over it. */
function moved(edits: Edit[]): (at: number) => number | undefined {
  return at => {
    let shift = 0
    for (const { at: span, to } of edits) {
      if (span.start < at && at < span.end) return undefined
      if (span.end <= at && !(span.start === at && span.end > at)) {
        shift += to.length - (span.end - span.start)
      }
    }
    return at + shift
  }
}

/** The sheet of the mended page, and the entries with their rows as they are told there. */
export function remapped(
  sheet: Sheet,
  entries: Entry[],
  next: Page,
  edits: Edit[],
  newKey: () => number
): { sheet: Sheet; entries: Entry[] } | undefined {
  const old = sheet.page
  const to = moved(edits)
  const starts = new Map(next.rows.map(row => [row.span.start, row.index]))
  const rowOf = new Map<number, number>()
  for (const row of old.rows) {
    const at = to(row.span.start)
    const found = at === undefined ? undefined : starts.get(at)
    if (found !== undefined) rowOf.set(row.index, found)
  }
  const oldOf = new Map([...rowOf].map(([a, b]) => [b, a]))
  const keys = next.rows.map(row => {
    const was = oldOf.get(row.index)
    return was === undefined ? newKey() : keyOf(sheet, was)
  })
  const mended = new Map(sheet.mended)
  for (const row of next.rows) {
    const was = oldOf.get(row.index)
    const before = was === undefined ? undefined : old.rows[was]!
    const same =
      before &&
      old.text.slice(before.span.start, before.span.end) ===
        next.text.slice(row.span.start, row.span.end)
    if (same) continue
    const key = keys[row.index]!
    const fields = new Set(mended.get(key))
    // A row that was none before has no value to compare with.
    for (const { name } of before ? row.params : []) {
      if (valueOf(before!, name) !== valueOf(row, name)) fields.add(name)
    }
    mended.set(key, fields)
  }

  const tableOf = (table: number, anchor: Place): number | undefined => {
    const header = old.tables[table]?.header
    const at = header && to(header.start)
    const found =
      at !== undefined
        ? next.tables.findIndex(one => one.header?.start === at)
        : next.tables.findIndex(one =>
            one.rows.includes(rowOf.get(typeof anchor === 'number' ? anchor : old.tables[table]!.rows[0]!)!)
          )
    return found < 0 ? undefined : found
  }
  const changeOf = (change: Change): Change | undefined => {
    if (change.kind === 'add' || change.kind === 'move') {
      const table = tableOf(change.table, change.after)
      const after = typeof change.after === 'number' ? rowOf.get(change.after) : change.after
      if (table === undefined || after === undefined) return undefined
      if (change.kind === 'add') return { ...change, table, after }
      const row = rowOf.get(change.row)
      return row === undefined ? undefined : { ...change, row, table, after }
    }
    const row = rowOf.get(change.row)
    if (row === undefined) return undefined
    // A value that the mend has written over is no longer what the person changed.
    if (change.kind === 'set' && valueOf(next.rows[row]!, change.field) !== change.from) {
      return undefined
    }
    return { ...change, row }
  }
  const made: Entry[] = []
  for (const entry of entries) {
    const change = changeOf(entry.change)
    if (!change) return undefined
    made.push({ ...entry, change })
  }
  return {
    sheet: { page: next, first: sheet.first, keys, mended },
    entries: made
  }
}
