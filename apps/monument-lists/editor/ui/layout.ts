// How many lines each part of a row takes, and so how high the row is. It is known before the row
// is drawn: the rows out of view are not drawn at all, and the rows in view are given these lines
// and no more, so that what is drawn is as high as what was reckoned.
import type { RowView } from '../state/useList.ts'
import { thumb, type Column } from './columns.ts'
import type { Note, RowNotes } from './notes.ts'
import { plain } from './links.ts'
import { linesIn, shownValue, smallSize, textWidth, valueSize } from './text.ts'

export interface RowLayout {
  /** In rem. */
  height: number
  /** The lines of the value of each column. */
  values: number[]
  /** The lines of the warning of each column; 0 where it has none or it stands below. */
  notes: number[]
  /** The lines of the words at the row number. */
  words: number
  /** The lines of the warnings below the values, on a narrow screen. */
  below: number
}

/** The kinds written on one line, however long. */
const oneLine = new Set(['id', 'number', 'wikidata', 'lat', 'lon', 'flag'])

const padding = 1
const icon = 1
const valueLine = 1.25
const smallLine = 1
/** A row of one line, and of two. */
const short = 2.25
const tall = 3.25

const told = (notes: readonly Note[]): string => notes.map(note => note.text).join(' ')

/** The warnings of a row as they stand below it: each of a cell's under the cell's label. */
export function belowOf(
  notes: RowNotes | undefined,
  columns: readonly Column[],
  word: (label: string, text: string) => string
): Note[] {
  if (!notes) return []
  const ofCells = columns.flatMap(({ field, label }) =>
    (notes.cells[field.name] ?? []).map(note => ({ ...note, text: word(label, note.text) }))
  )
  return [...ofCells, ...notes.row]
}

export function rowLayout(
  view: RowView,
  columns: readonly Column[],
  widths: readonly number[],
  numberWidth: number,
  notes: RowNotes | undefined,
  below: readonly Note[],
  narrow: boolean,
  room: number,
  yes: string
): RowLayout {
  let height = short
  const lines = columns.map(({ field, id, files }, at) => {
    const value = plain(shownValue(field.kind, view.values.get(field.name) ?? '', yes), files)
    const size = narrow && id ? smallSize : valueSize
    const bold = view.changed.has(field.name) ? 1.08 : 1
    const note = narrow ? undefined : notes?.cells[field.name]
    const picture = field.kind === 'photo' && value !== '' ? thumb : 0
    const wraps =
      !note &&
      !oneLine.has(field.kind) &&
      (value.includes('\n') || textWidth(value, size) * bold > widths[at]! - padding - picture)
    return {
      value: wraps ? 2 : 1,
      note: note ? linesIn(told(note), widths[at]! - padding - icon) : 0
    }
  })
  for (const { value, note } of lines) {
    if (value === 2) height = Math.max(height, tall)
    if (note) height = Math.max(height, padding + valueLine + note * smallLine)
  }
  let words = 0
  if (!narrow) {
    const tag = view.added || view.moved ? smallLine : 0
    if (notes?.row.length) words = linesIn(told(notes.row), numberWidth - padding - icon)
    if (tag || words) {
      height = Math.max(height, padding + valueLine + tag + words * smallLine)
    }
  }
  let under = 0
  if (narrow) {
    under = below.reduce((sum, note) => sum + linesIn(note.text, room - padding - icon), 0)
    height += under * smallLine
  }
  return {
    height,
    values: lines.map(line => line.value),
    notes: lines.map(line => line.note),
    words,
    below: under
  }
}
