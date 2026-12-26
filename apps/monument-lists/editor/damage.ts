// What a changed text of a page lost or touched beyond the rows that were meant to change: asked of
// every fix before it is offered, and of the editor's own text before it is saved.
import type { ListConfig } from '../config/lists.ts'
import { filePrefix, isPhoto } from './detect.ts'
import type { Page, Row, Span } from './wikitext/page.ts'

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
