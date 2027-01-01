// What a changed text of a page lost or touched beyond what was meant: `damage`, which counts words,
// is asked of every fix before it is offered; `unmeant`, which compares text exactly, of the
// editor's own text before it is saved. Neither uses the code that makes the changes, whose
// mistakes they are there to find.
import type { ListConfig } from '../config/lists.ts'
import { filePrefix, isPhoto } from './detect.ts'
import type { Mend } from './wikitext/mend.ts'
import { readPage, templateNames, type Page, type Row, type Span, type Templates } from './wikitext/page.ts'

export interface Damage {
  /** Rows of `before`, not among those meant to change, that are not there byte for byte. */
  changed: number[]
  /** Whether there are fewer rows. */
  fewer: boolean
  /** Whether the text outside the rows and places meant to change is another. */
  outside: boolean
  /**
   * The pieces of `before` whose words are gone; markup is no word, nor a parameter's name, nor a
   * file's prefix, and a value that its row had twice is not gone with one of them.
   */
  lost: string[]
}

/** What the change was meant to touch: rows of `before`, and places such as a sign's pieces. */
export interface Touched {
  rows?: number[]
  spans?: Span[]
}

const word = /[\p{L}\p{N}]+/gu
// What holds no words: a reference's tags (their attributes do), and the entity of a bar.
const tagName = /<\/?ref(?=[\s/>])|&#124;|\{\{!\}\}/gi
// A change of more characters than this is told as all gone.
const mostChanged = 6000

/** Marks the characters of `a` that are not in `b`, by the shortest edit between them. */
function gone(a: string, b: string): Uint8Array {
  const marked = new Uint8Array(a.length)
  let from = 0
  while (from < a.length && from < b.length && a[from] === b[from]) from += 1
  let n = a.length - from
  let m = b.length - from
  while (n > 0 && m > 0 && a[from + n - 1] === b[from + m - 1]) {
    n -= 1
    m -= 1
  }
  if (n === 0) return marked
  // Myers: the furthest place on each diagonal after d edits, kept to walk the way back.
  const most = Math.min(n + m, mostChanged)
  const reach = new Int32Array(2 * most + 3)
  const steps: Int32Array[] = []
  let edits = -1
  for (let d = 0; d <= most && edits < 0; d += 1) {
    steps.push(reach.slice(most + 1 - d, most + 2 + d))
    for (let k = -d; k <= d; k += 2) {
      const at = k + most + 1
      const down = k === -d || (k !== d && reach[at - 1]! < reach[at + 1]!)
      let x = down ? reach[at + 1]! : reach[at - 1]! + 1
      let y = x - k
      while (x < n && y < m && a[from + x] === b[from + y]) {
        x += 1
        y += 1
      }
      reach[at] = x
      if (x >= n && y >= m) {
        edits = d
        break
      }
    }
  }
  if (edits < 0) return marked.fill(1, from, from + n)
  let x = n
  let y = m
  for (let d = edits; d > 0; d -= 1) {
    const before = steps[d]!
    const k = x - y
    const down = k === -d || (k !== d && before[k - 1 + d]! < before[k + 1 + d]!)
    const last = down ? k + 1 : k - 1
    x = before[last + d]!
    y = x - last
    if (!down) marked[from + x] = 1
  }
  return marked
}

/** The pieces of `before` whose words are not in `after`, one piece for each stretch of them. */
export function wordsGone(
  before: string,
  after: string,
  exempt: (start: number) => boolean = () => false
): string[] {
  const marked = gone(before, after)
  const tags = [...before.matchAll(tagName)].map(({ 0: found, index }) => ({
    start: index,
    end: index + found.length
  }))
  const runs: Span[] = []
  let tag = 0
  for (const { 0: found, index } of before.matchAll(word)) {
    const end = index + found.length
    while (tag < tags.length && tags[tag]!.end <= index) tag += 1
    if (tags[tag] !== undefined && tags[tag]!.start <= index) continue
    if (!marked.subarray(index, end).includes(1) || exempt(index)) continue
    const last = runs.at(-1)
    // Nothing but markup between: one piece.
    if (last && !/[\p{L}\p{N}]/u.test(before.slice(last.end, index).replace(tagName, ''))) {
      last.end = end
    } else runs.push({ start: index, end })
  }
  return runs.map(({ start, end }) => before.slice(start, end))
}

/** The end of the line that a place ends on; the place itself where it ends a line. */
function lineEnd(text: string, at: number): number {
  if (text[at - 1] === '\n') return at
  const found = text.indexOf('\n', at)
  return found < 0 ? text.length : found
}

function merged(spans: Span[]): Span[] {
  const found: Span[] = []
  for (const { start, end } of spans.toSorted((a, b) => a.start - b.start)) {
    const last = found.at(-1)
    if (last && start <= last.end) last.end = Math.max(last.end, end)
    else found.push({ start, end })
  }
  return found
}

/** Whether `after` is `before` but within the free places. */
function kept(before: string, after: string, free: Span[]): boolean {
  if (free.length === 0) return before === after
  const head = before.slice(0, free[0]!.start)
  const tail = before.slice(free.at(-1)!.end)
  if (after.length < head.length + tail.length) return false
  if (!after.startsWith(head) || !after.endsWith(tail)) return false
  let at = head.length
  for (let i = 1; i < free.length; i += 1) {
    const between = before.slice(free[i - 1]!.end, free[i]!.start)
    const found = after.indexOf(between, at)
    if (found < 0 || found + between.length > after.length - tail.length) return false
    at = found + between.length
  }
  return true
}

/**
 * What stands in `before` where no word is content: the names of parameters and the prefixes of
 * files; and a value that its row has twice, of which one may go.
 */
function exemptions(before: Page, after: Page, config: ListConfig): (at: number) => boolean {
  const values = new Set(after.rows.flatMap(row => row.params.map(p => p.value)))
  const spans: Span[] = []
  const prefix = filePrefix(config)
  for (const row of before.rows) {
    const twice = new Set<string>()
    const seen = new Set<string>()
    for (const { value } of row.params) (seen.has(value) ? twice : seen).add(value)
    for (const { name, value, nameSpan, valueSpan } of row.params) {
      spans.push(nameSpan)
      if (value !== '' && twice.has(value) && values.has(value)) spans.push(valueSpan)
      if (!isPhoto(name, config)) continue
      const opening = /^(?:\[\[[ \t]*)?/.exec(value)![0].length
      const found = prefix.exec(value.slice(opening))
      if (!found) continue
      spans.push({ start: valueSpan.start, end: valueSpan.start + opening + found[0].length })
    }
  }
  const sorted = merged(spans)
  return at => {
    let low = 0
    let high = sorted.length
    while (low < high) {
      const middle = (low + high) >> 1
      if (sorted[middle]!.end <= at) low = middle + 1
      else high = middle
    }
    return low < sorted.length && sorted[low]!.start <= at
  }
}

export function damage(
  before: Page,
  after: Page,
  config: ListConfig,
  { rows = [], spans = [] }: Touched = {}
): Damage {
  const { text } = before
  const meant = new Set(rows)
  const free = merged(
    [...rows.flatMap(i => (before.rows[i] ? [before.rows[i]!.span] : [])), ...spans].map(
      ({ start, end }) => ({ start, end: lineEnd(text, end) })
    )
  )
  const exempt = exemptions(before, after, config)
  const changed: number[] = []
  const lost: string[] = []
  let outside = false
  let ahead = 0
  let endBefore = 0
  let endAfter = 0
  /** Compares what stands between two untouched rows, or before the first and after the last. */
  const between = (startBefore: number, startAfter: number): void => {
    const a = text.slice(endBefore, startBefore)
    const b = after.text.slice(endAfter, startAfter)
    if (a === b) return
    const inside = free
      .filter(span => span.start < startBefore && span.end > endBefore)
      .map(span => ({
        start: Math.max(span.start - endBefore, 0),
        end: Math.min(span.end - endBefore, a.length)
      }))
    if (!kept(a, b, inside)) outside = true
    const from = endBefore
    lost.push(...wordsGone(a, b, at => exempt(from + at)))
  }
  before.rows.forEach((row: Row, index) => {
    const { start, end } = row.span
    // A row that does not end holds what follows it, so it is compared as text.
    if (meant.has(index) || row.problem === 'unclosed' || start < endBefore) return
    const piece = text.slice(start, end)
    let found = ahead
    while (found < after.rows.length) {
      const { span } = after.rows[found]!
      if (span.start >= endAfter && after.text.slice(span.start, span.end) === piece) break
      found += 1
    }
    const match = after.rows[found]
    if (!match) {
      changed.push(index)
      return
    }
    between(start, match.span.start)
    ahead = found + 1
    endBefore = end
    endAfter = match.span.end
  })
  between(text.length, after.text.length)
  return { changed, fewer: after.rows.length < before.rows.length, outside, lost }
}

/**
 * What a save means to do. The mends come first, each in the text that those before it leave; the
 * rows and tables of the others are told as in the page that all of them leave.
 */
export type Meant =
  | ({ kind: 'mend' } & Mend)
  | { kind: 'set'; row: number; field: string; to: string }
  | { kind: 'add'; table: number; after: number | 'start' | null; values: [string, string][] }
  | { kind: 'delete'; row: number }
  | { kind: 'move'; row: number; table: number; after: number | 'start' | null }

/** Where a changed text is not what was meant. */
export interface Unmeant {
  /**
   * - 'held': `count` rows written in the text, read as rows or not, are gone and were not deleted;
   * - 'place': what was meant names a row or a table that the page does not have;
   * - 'rows': there are more rows, or fewer, than meant; with `count`, `count` rows more are
   *   written in the text, read as rows or not;
   * - 'row': a row is not the one that was to be there, or differs beyond its fields;
   * - 'field': a field of a row is not as it was, or not as meant;
   * - 'text': the text between the rows is another, or a row stands elsewhere than meant.
   */
  what: 'held' | 'place' | 'rows' | 'row' | 'field' | 'text'
  /** The row of `before`. */
  row?: number
  field?: string
  count?: number
}

/** A row that a save puts somewhere. */
interface Placed {
  /** The row of `before` that moves there; a new one has none. */
  row?: number
  values?: [string, string][]
  /** The order among rows put in one stretch of text. */
  order: number
  /** The offset of `before` that the row goes by, and whether it goes before it. */
  at: number
  ahead: boolean
  /** Where a row that is moved to the place it has among the rows stands now: it may stay. */
  home?: number
}

/** A stretch of `before` between two rows that stay, without the rows that leave it. */
interface Stretch {
  start: number
  end: number
  cuts: Span[]
  placed: Placed[]
}

const trim = (value: string): string => value.replace(/^[ \t\r\n]+|[ \t\r\n]+$/g, '')

/** The rows that are whole and stand in no other: what is compared row by row. */
function wholeRows(page: Page): Row[] {
  let end = 0
  return page.rows.filter(row => {
    if (row.problem === 'unclosed' || row.span.start < end) return false
    end = row.span.end
    return true
  })
}

/** The blanks before a place where nothing else stands on its line; none where something does. */
function indent(text: string, at: number): number {
  let from = at
  while (text[from - 1] === ' ' || text[from - 1] === '\t') from -= 1
  return from === 0 || text[from - 1] === '\n' ? at - from : 0
}

const alone = (text: string, at: number): boolean => {
  let from = at
  while (text[from - 1] === ' ' || text[from - 1] === '\t') from -= 1
  return from === 0 || text[from - 1] === '\n'
}

const rowEnd = /[ \t\r]*(?:\n|$)/y
const lineAfter = /^[ \t]*\r?\n/

/** What goes with a row that leaves: its lines where nothing else is on them. */
function cutOf(text: string, { start, end }: Span, moved: boolean): Span {
  rowEnd.lastIndex = end
  const tail = rowEnd.exec(text)?.[0]
  if (tail !== undefined && alone(text, start)) {
    return { start: start - indent(text, start), end: end + tail.length }
  }
  return { start: moved ? start - indent(text, start) : start, end }
}

/**
 * The places, in a stretch without its leaving rows, where a row may be put by `at`: there, and,
 * behind a row or a header that only blanks and comments follow on its line, at that line's end.
 */
function points(rest: string, at: number, ahead: boolean): number[] {
  if (ahead) return [at, at - indent(rest, at)]
  const newline = rest.indexOf('\n', at)
  const line = rest.slice(at, newline < 0 ? rest.length : newline)
  if (!/^(?:[ \t\r]|<!--(?:(?!-->).)*-->)*$/.test(line)) return [at]
  const end = at + line.length - (line.endsWith('\r') ? 1 : 0)
  return newline < 0 ? [at, end] : [at, end, newline + 1]
}

/**
 * Whether `text` from `start` to `end` is `rest` with the rows put at their places. A row that is
 * put brings the blanks before it on its line and one line end, after it or before it.
 */
function holds(
  text: string,
  start: number,
  end: number,
  rows: Span[],
  rest: string,
  places: number[][]
): boolean {
  // How much of `rest` is told, with how much of the next literal a row before it took.
  let states = new Map<string, [number, number]>([['0 0', [0, 0]]])
  for (let i = 0; i <= rows.length; i += 1) {
    const from = i === 0 ? start : rows[i - 1]!.end
    const literal = text.slice(from, i === rows.length ? end : rows[i]!.start)
    const next = new Map<string, [number, number]>()
    for (const [done, taken] of states.values()) {
      const piece = literal.slice(taken)
      if (i === rows.length) {
        if (rest.slice(done) === piece) return true
        continue
      }
      const row = rows[i]!
      const before = indent(text, row.start)
      const head = piece.slice(0, Math.max(piece.length - before, 0))
      const following = text.slice(row.end, i + 1 === rows.length ? end : rows[i + 1]!.start)
      const after = lineAfter.exec(following)?.[0].length
      const forms: [string, number][] = []
      if (after !== undefined) forms.push([head, after])
      if (alone(text, row.start)) {
        const eol = /\r?\n$/.exec(head)
        if (eol) forms.push([head.slice(0, eol.index), 0])
        if (row.end === text.length) forms.push([head, 0])
      }
      for (const [told, skip] of forms) {
        const at = done + told.length
        if (!rest.startsWith(told, done) || !places[i]!.includes(at)) continue
        next.set(`${at} ${skip}`, [at, skip])
      }
    }
    states = next
  }
  return false
}

const rowHead = /\{\{(?:<!--[\s\S]*?-->|<(?!!--)|[^|}<])*?(?=[ \t\r\n]*(?:\||\}\}))/y

/** A parameter as written: what stands before its value, back to the one before, and the value. */
interface Written {
  name: string
  value: string
  lead: string
  /** The blanks between \`=\` and a value. */
  gap: string
}

/** A row as its name, its parameters and what follows the last. */
function written(text: string, row: Row): { head: string; params: Written[]; tail: string } {
  rowHead.lastIndex = row.span.start
  const head = rowHead.exec(text)?.[0] ?? '{{'
  let at = row.span.start + head.length
  const params = row.params.map(({ name, value, valueSpan }) => {
    let equals = valueSpan.start
    while (/[ \t\r\n]/.test(text[equals - 1]!)) equals -= 1
    const lead = text.slice(at, equals)
    at = value === '' ? equals : valueSpan.end
    const gap = value === '' ? '' : text.slice(equals, valueSpan.start)
    return { name, value, lead, gap }
  })
  return { head, params, tail: text.slice(at, row.span.end) }
}

/**
 * Where a row differs from the one of `before` beyond the fields set. Every other parameter is the
 * same by name, order and exact text; of a set one the blanks after its `=` are free; a new one is
 * a bar, its name, `=` and its value.
 */
function rowUnmeant(
  before: Page,
  row: Row,
  after: Page,
  found: Row,
  sets: Map<string, string>,
  index: number
): Unmeant[] {
  const was = before.text.slice(row.span.start, row.span.end)
  if (sets.size === 0) {
    return after.text.slice(found.span.start, found.span.end) === was
      ? []
      : [{ what: 'row', row: index }]
  }
  if (found.problem !== row.problem) return [{ what: 'row', row: index }]
  const a = written(before.text, row)
  const b = written(after.text, found)
  const wrong: Unmeant[] = []
  const isNew = [...sets.keys()].filter(field => !a.params.some(p => p.name === field))
  const last = new Map(a.params.map((p, i) => [p.name, i]))
  let next = 0
  // Whether blanks may stand or be gone where the text goes on after a set value.
  let free = false
  // And line ends too where a value that stood on the line under its `=` was set to nothing, which
  // leaves the line ends around where it was.
  let emptied = false
  const loose = (text: string): string =>
    free ? text.replace(emptied ? /^[ \t\r\n]+/ : /^[ \t]+/, '') : text
  for (const param of b.params) {
    if (isNew.includes(param.name) && param.value === sets.get(param.name)) {
      isNew.splice(isNew.indexOf(param.name), 1)
      const lead = /^[ \t\r\n]*\|[ \t\r\n]*([^|={}<>]*?)[ \t\r\n]*=$/.exec(loose(param.lead))
      if (lead?.[1] !== param.name) wrong.push({ what: 'field', row: index, field: param.name })
      free = true
      emptied = false
      continue
    }
    const old = a.params[next]
    const set = old && last.get(old.name) === next ? sets.get(old.name) : undefined
    const value = set ?? old?.value
    next += 1
    const same =
      old !== undefined &&
      param.name === old.name &&
      param.value === value &&
      loose(param.lead) === loose(old.lead) &&
      (set !== undefined || param.gap === old.gap)
    if (!same) {
      wrong.push({ what: 'field', row: index, field: old?.name ?? param.name })
    }
    free = set !== undefined
    emptied = set === '' && old!.gap.includes('\n')
  }
  for (const old of a.params.slice(next)) wrong.push({ what: 'field', row: index, field: old.name })
  // A field set to nothing need not be written.
  for (const field of isNew) {
    if (sets.get(field) !== '') wrong.push({ what: 'field', row: index, field })
  }
  const added = b.params.length > a.params.length
  const bare = a.params.length === 0 && added
  const sameTail = bare ? b.tail.trim() === '}}' : loose(b.tail) === loose(a.tail)
  if (b.head !== a.head || !sameTail) wrong.push({ what: 'row', row: index })
  return wrong
}

/** Whether a new row holds its fields and nothing else. */
function newRowHolds(page: Page, row: Row, values: [string, string][]): boolean {
  const { head, params, tail } = written(page.text, row)
  const blanks = /^[ \t\r\n]*\}\}$/
  return (
    row.problem === undefined &&
    /^\{\{[^<>{}[\]]*$/.test(head) &&
    blanks.test(tail) &&
    params.length === values.length &&
    params.every(({ name, value, lead }, i) => {
      const [field, to] = values[i]!
      const clean = /^[ \t\r\n]*\|[ \t\r\n]*([^|={}<>]*?)[ \t\r\n]*=$/.exec(lead)
      return name === field && value === trim(to) && clean?.[1] === field
    })
  )
}

/** A row outside the stretch of a mend that the page no longer has as it was; rows may appear. */
function rowGone(before: Page, after: Page, { at, from, to }: Mend): number | undefined {
  const end = at + from.length
  const rows = new Map(after.rows.map(row => [row.span.start, row.span.end]))
  return before.rows.find(({ span, problem }) => {
    // An unclosed row ends wherever the next begins.
    if (problem === 'unclosed' || (span.start < end && span.end > at)) return false
    const start = span.start < at ? span.start : span.start - from.length + to.length
    const found = rows.get(start)
    return (
      found === undefined || after.text.slice(start, found) !== before.text.slice(span.start, span.end)
    )
  })?.index
}

/**
 * How many rows of the list are written in a text, whether they are read as rows or are held in a
 * value, a comment or a tag that nothing closes. Counted without asking why.
 */
export function rowStarts(text: string, templates: Templates): number {
  const templateOf = templateNames(templates)
  let count = 0
  for (const { index } of text.matchAll(/\{\{(?!\{)/g)) {
    const name = /(?:<!--[\s\S]*?-->|[^|{}[\]<>])*/y
    name.lastIndex = index + 2
    if (templateOf(name.exec(text)![0]) === 'row') count += 1
  }
  return count
}

/**
 * Where `after` is not `before` with what was meant done to it; nothing when it is. Outside the
 * rows that are meant to change, the two are the same text. A deleted or a moved row takes its
 * lines with it where nothing else is on them. A new or a moved row brings the blanks before it on
 * its line and one line end, after it or before it, and stands by the row it was put by: behind it
 * (or at the end of its line, where only blanks and comments follow), before the first row of a
 * table for 'start', and behind the header of a table without rows. Rows put at one place stand in
 * the order they are meant in. A row moved to the place it already has among the rows may stay.
 * A mend is its `from` written as its `to`.
 */
export function unmeant(before: Page, after: Page, meant: Meant[]): Unmeant[] {
  const mends = meant.filter(change => change.kind === 'mend')
  if (mends.length > 0) {
    // Made here anew, so that a mistake of the one who makes the mends shows.
    let page = before
    for (const mend of mends) {
      const { at, from, to } = mend
      if (page.text.slice(at, at + from.length) !== from) return [{ what: 'place' }]
      const text = page.text.slice(0, at) + to + page.text.slice(at + from.length)
      const next = readPage(text, before.templates)
      // What a mend is for is its own stretch: every other row is to stay a row, as it was.
      const gone = rowGone(page, next, mend)
      if (gone !== undefined) return [{ what: 'row', row: gone }]
      // The stretch may take its own row, the only one it holds; none that another holds.
      const { templates } = before
      const only = rowStarts(from, templates) === 1 && rowStarts(to, templates) === 0
      const lost = rowStarts(page.text, templates) - rowStarts(next.text, templates)
      if (lost > (only ? 1 : 0)) return [{ what: 'held', count: lost }]
      page = next
    }
    const rest = meant.filter(change => change.kind !== 'mend')
    return unmeant(page, after, rest)
  }
  const rows = wholeRows(before)
  const whole = new Set(rows.map(row => row.index))
  const sets = new Map<number, Map<string, string>>()
  const deleted = new Set<number>()
  const moved = new Map<number, Extract<Meant, { kind: 'move' }>>()
  for (const change of meant) {
    if (change.kind === 'add' || change.kind === 'mend') continue
    if (!whole.has(change.row)) return [{ what: 'place', row: change.row }]
    if (change.kind === 'delete') deleted.add(change.row)
    else if (change.kind === 'move') moved.set(change.row, change)
    else {
      const fields = sets.get(change.row) ?? new Map<string, string>()
      sets.set(change.row, fields.set(change.field, trim(change.to)))
    }
  }
  // A row written stays written, but for those deleted, and no other row is written than a new one
  // or what a value set brings.
  const openings = (text: string): number => rowStarts(text, before.templates)
  let brought = 0
  for (const change of meant) {
    if (change.kind !== 'add') continue
    brought += change.values.reduce((sum, [, value]) => sum + openings(value), 1)
  }
  for (const [row, fields] of sets) {
    if (deleted.has(row)) continue
    for (const [field, to] of fields) {
      const was = before.rows[row]!.params.findLast(p => p.name === field)?.value ?? ''
      brought += Math.max(0, openings(to) - openings(was))
    }
  }
  const lost = openings(before.text) + brought - deleted.size - openings(after.text)
  if (lost > 0) return [{ what: 'held', count: lost }]
  if (lost < 0) return [{ what: 'rows', count: -lost }]
  const puts: Placed[] = []
  for (const [order, change] of meant.entries()) {
    if (change.kind !== 'add' && change.kind !== 'move') continue
    if (change.kind === 'move' && (moved.get(change.row) !== change || deleted.has(change.row))) {
      continue
    }
    const table = before.tables[change.table]
    if (!table) return [{ what: 'place' }]
    const { after: by } = change
    if (typeof by === 'number' && !table.rows.includes(by)) return [{ what: 'place', row: by }]
    const index = by === 'start' ? table.rows[0] : (by ?? table.rows.at(-1))
    const anchor = index === undefined ? undefined : before.rows[index]!
    const ahead = anchor !== undefined && by === 'start'
    const at = !anchor ? table.header!.end : ahead ? anchor.span.start : anchor.span.end
    const row = change.kind === 'move' ? before.rows[change.row]! : undefined
    const previous = row && (table.rows[table.rows.indexOf(row.index) - 1] ?? 'start')
    const stays =
      row !== undefined && table.rows.includes(row.index) && (by === row.index || index === previous)
    puts.push({
      order,
      ...(stays && { home: row.span.start }),
      at,
      ahead,
      ...(change.kind === 'add' ? { values: change.values } : { row: change.row })
    })
  }
  puts.sort((a, b) => a.at - b.at || a.order - b.order)

  const leaves = (index: number): boolean => deleted.has(index) || moved.has(index)
  const stretches: Stretch[] = [{ start: 0, end: before.text.length, cuts: [], placed: [] }]
  for (const row of rows) {
    const stretch = stretches.at(-1)!
    if (leaves(row.index)) {
      stretch.cuts.push(cutOf(before.text, row.span, !deleted.has(row.index)))
    } else {
      stretch.end = row.span.start
      stretches.push({ start: row.span.end, end: before.text.length, cuts: [], placed: [] })
    }
  }
  for (const put of puts) {
    stretches.findLast(stretch => stretch.start <= put.at)!.placed.push(put)
  }

  const found = wholeRows(after)
  const stay = rows.filter(row => !leaves(row.index))
  if (found.length !== stay.length + puts.length) return [{ what: 'rows' }]
  const wrong: Unmeant[] = []
  let next = 0
  let from = 0
  stretches.forEach((stretch, i) => {
    let rest = ''
    let at = stretch.start
    const gone: { start: number; end: number; size: number }[] = []
    for (const cut of stretch.cuts) {
      rest += before.text.slice(at, Math.max(at, cut.start))
      gone.push({ ...cut, size: rest.length })
      at = cut.end
    }
    rest += before.text.slice(at, Math.max(at, stretch.end))
    /** Where an offset of `before` stands in what is left of the stretch. */
    const left = (offset: number): number => {
      let shift = stretch.start
      for (const cut of gone) {
        if (offset <= cut.start) break
        if (offset <= cut.end) return cut.size
        shift += cut.end - cut.start
      }
      return Math.min(Math.max(offset - shift, 0), rest.length)
    }
    const places = stretch.placed.map(put => [
      ...points(rest, left(put.at), put.ahead),
      ...(put.home === undefined ? [] : [left(put.home)])
    ])
    const spans: Span[] = []
    for (const put of stretch.placed) {
      const row = found[next]!
      next += 1
      spans.push(row.span)
      if (put.values) {
        if (!newRowHolds(after, row, put.values)) wrong.push({ what: 'row' })
      } else {
        const old = before.rows[put.row!]!
        wrong.push(...rowUnmeant(before, old, after, row, sets.get(put.row!) ?? new Map(), put.row!))
      }
    }
    const ending = stay[i]
    const match = ending ? found[next]! : undefined
    const end = match ? match.span.start : after.text.length
    if (!holds(after.text, from, end, spans, rest, places)) {
      wrong.push({ what: 'text', ...(ending && { row: ending.index }) })
    }
    if (ending && match) {
      next += 1
      from = match.span.end
      const fields = sets.get(ending.index) ?? new Map<string, string>()
      wrong.push(...rowUnmeant(before, ending, after, match, fields, ending.index))
    }
  })
  return wrong
}
