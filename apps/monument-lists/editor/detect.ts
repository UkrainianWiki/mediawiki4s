// Finding the signs that the markup of a list is broken, and where each stands, in a page as the
// reader sees it. Those of a value are told from the value alone, so that a changed one is judged
// as it stands now. Which fields and file prefixes there are is the configuration's.
import type { ListConfig } from '../config/lists.ts'
import { afterTag, templateNames, type Page, type Row, type Span } from './wikitext/page.ts'

/** The two values of a field that stands twice, or of a field and its misspelling. */
export interface Doubled {
  first: string
  second: string
  same: boolean
}

export interface Found {
  kind:
    | 'unclosed'
    | 'positional'
    | 'duplicate-param'
    | 'photo-form'
    | 'lost-bar'
    | 'unknown-field'
    | 'unbalanced'
    | 'stray-close'
    | 'text-after'
    | 'commented-out'
    | 'no-header'
    | 'swallowed'
    | 'row-name'
  /** The index of the row on the page: the row itself, or the one the sign stands by. */
  row?: number
  field?: string
  /** For a lost bar, the field whose line stands in the value; for a row name, what follows it. */
  name?: string
  /** For swallowed rows, how many the row holds. */
  count?: number
  /** For an unknown field, the known one that it is likely a misspelling of. */
  near?: string
  /** For text without a field, that it only says how the photo before it is shown. */
  photo?: true
  /** The pieces themselves: in the page's text, or in the value where a value alone is read. */
  at: Span[]
  /** For the sign of a value, the pieces in the value. */
  inValue?: Span[]
  values?: Doubled
}

/** A comment, or a tag whose content the preprocessor does not read. */
export interface Piece {
  start: number
  end: number
  comment: boolean
  reference: boolean
  /** A comment or a reference that is not closed. */
  open: boolean
}

const refTag = /^<ref(?=[\s/>])/i
const openRef = /^<ref(?=[\s>])/i
const closedRef = /(?:\/>|<\/ref\s*>)$/i
const strayRef = /<\/ref\s*>/gi
const brackets = /\[\[|\]\]/g
const ownLine = /\n[ \t]*([^\n=|<>{}[\]]+?)[ \t]*=/g
const address = /^\[?https?:\/\/.*$/i
const linkStart = /^\[\[[ \t]*/
const bar = /\||\{\{!\}\}/
const comments = /<!--[\s\S]*?-->/g
// What a value must hold for any sign but those of a photo.
const marks = /[[\]<\n]/
// A `{{` with what the reader takes for the name of a template.
const templateStart = /\{\{((?:<!--[\s\S]*?-->|[^|{}[\]<>])*)/g
// No row template's name is longer.
const longestName = 100
const innerTemplate = /\{\{[^{}]*\}\}/g
// A `|}` that ends a table, not the `|}}` that ends a template.
const tableEnd = /^[ \t]*\|\}(?!\})/gm
const sameLineComments = /(?:[ \t]*<!--[\s\S]*?-->)*/y
const afterRow = 200

/**
 * Where the own `>` of a tag stands: before the end of its line, a `|` or a `<` outside quotes.
 * Without one the tag ends there, and is not complete.
 */
export function tagEnd(text: string, start: number): { end: number; complete: boolean } {
  let at = start + 1
  while (at < text.length) {
    const char = text[at]!
    if (char === '>') return { end: at + 1, complete: true }
    if (char === '\n' || char === '|' || char === '<') break
    if (char === '"' || char === "'") {
      const closed = text.indexOf(char, at + 1)
      const line = text.indexOf('\n', at + 1)
      if (closed >= 0 && (line < 0 || closed < line)) at = closed
    }
    at += 1
  }
  while (at > start && /\s/.test(text[at - 1]!)) at -= 1
  return { end: at, complete: false }
}

export function pieces(text: string): Piece[] {
  const found: Piece[] = []
  const tags = { unclosed: new Set<string>(), nextEnd: 0 }
  let at = text.indexOf('<')
  while (at >= 0) {
    const comment = text.startsWith('<!--', at)
    let end: number
    let open = false
    let reference = false
    if (comment) {
      const closed = text.indexOf('-->', at + 4)
      open = closed < 0
      end = open ? text.length : closed + 3
    } else {
      end = afterTag(text, at, tags)
      const tag = text.slice(at, end)
      reference = refTag.test(tag)
      // A tag without its own `>` runs on to another's.
      const unended = openRef.test(tag) && !closedRef.test(tag)
      open = reference && (unended || !tagEnd(text, at).complete)
    }
    if (end > at + 1) found.push({ start: at, end, comment, reference, open })
    at = text.indexOf('<', end)
  }
  return found
}

const normal = (name: string): string => name.replace(/[\s_]+/g, ' ').trim().toLowerCase()

/** A text with blanks in place of what is between the offsets, so that the others stay. */
const blanked = (text: string, start: number, end: number): string =>
  text.slice(0, start) + text.slice(start, end).replace(/[^\n]/g, ' ') + text.slice(end)

/** A text with blanks for its templates, from the innermost. */
function untemplated(text: string): string {
  let rest = text
  for (let before = ''; before !== rest; ) {
    before = rest
    rest = rest.replace(innerTemplate, found => found.replace(/[^\n]/g, ' '))
  }
  return rest
}

/** The edits between two names, a swap of neighbours being one. */
function distance(a: string, b: string): number {
  let before: number[] = []
  let last = Array.from({ length: b.length + 1 }, (_, j) => j)
  for (let i = 1; i <= a.length; i += 1) {
    const next = [i]
    for (let j = 1; j <= b.length; j += 1) {
      const changed = a[i - 1] === b[j - 1] ? 0 : 1
      let least = Math.min(last[j]! + 1, next[j - 1]! + 1, last[j - 1]! + changed)
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) {
        least = Math.min(least, before[j - 2]! + 1)
      }
      next.push(least)
    }
    before = last
    last = next
  }
  return last[b.length]!
}

/** What a configuration's fields are asked by, and what was told of the names it lacks. */
interface Names {
  known: Set<string>
  photos: Set<string>
  prefix: RegExp
  /** A part after the bar of a file that says only how it is shown. */
  display: RegExp
  near: Map<string, string | undefined>
  /** The signs by name and value. */
  read: Map<string, Found[]>
}

const namesByConfig = new WeakMap<ListConfig, Names>()

function namesOf(config: ListConfig): Names {
  let names = namesByConfig.get(config)
  if (names === undefined) {
    const prefixes = ['File', 'Image', ...(config.filePrefixes ?? [])]
    names = {
      known: new Set(config.fields.map(field => field.name)),
      photos: new Set(config.fields.filter(f => f.kind === 'photo').map(field => field.name)),
      prefix: new RegExp(`^(?:${prefixes.join('|')})[ _]*:[ \\t]*`, 'i'),
      display: displayOption(config),
      near: new Map(),
      read: new Map()
    }
    namesByConfig.set(config, names)
  }
  return names
}

const options = ['thumb', 'thumbnail', 'frame', 'framed', 'frameless', 'border', 'left', 'right']

function displayOption({ displayOptions = [] }: ListConfig): RegExp {
  const words = [...options, 'center', 'none', ...displayOptions].join('|')
  const size = '\\d*x?\\d+ ?(?:px|пкс)|upright(?:[ =]*[\\d.]+)?'
  return new RegExp(`^\\s*(?:${words}|${size})?\\s*$`, 'i')
}

/** What a file's name may begin with. */
export const filePrefix = (config: ListConfig): RegExp => namesOf(config).prefix

/** Whether all that stands after the bars of a file only says how it is shown. */
export function isDisplay(written: string, config: ListConfig): boolean {
  const { display } = namesOf(config)
  const parts = written.replace(/\]\]$/, '').split(bar).slice(1)
  return parts.length > 0 && parts.every(part => display.test(part))
}

export const isPhoto = (field: string, config: ListConfig): boolean =>
  namesOf(config).photos.has(field)

export const isKnown = (field: string, config: ListConfig): boolean =>
  namesOf(config).known.has(field)

/** The known field that a name is likely a misspelling of. */
export function nearField(name: string, config: ListConfig): string | undefined {
  const { near } = namesOf(config)
  if (!near.has(name)) {
    const written = normal(name)
    let best: string | undefined
    let least = Infinity
    for (const { name: field } of config.fields) {
      const other = normal(field)
      // The shorter the name, the less of it may differ.
      const most = other.length <= 2 ? 0 : other.length <= 8 ? 1 : 2
      if (Math.abs(other.length - written.length) > most) continue
      const found = distance(written, other)
      if (found <= most && found < least) {
        best = field
        least = found
      }
    }
    near.set(name, best)
  }
  return near.get(name)
}

// Kept between the keystrokes, which change one value of a page's many.
const read = 60_000

/** The signs of a parameter, told by its name and value alone, their places in the value. */
export function valueFound(field: string, value: string, config: ListConfig): Found[] {
  const names = namesOf(config)
  // Most values hold nothing that is looked at.
  const plainly = names.known.has(field) && !names.photos.has(field) && !marks.test(value)
  if (plainly) return []
  const key = `${field}|${value}`
  let found = names.read.get(key)
  if (found === undefined) {
    if (names.read.size >= read) names.read.clear()
    found = readValue(field, value, config, names)
    names.read.set(key, found)
  }
  return found
}

/** The pieces of a value that make it no name of a file. */
function misformed(plain: string, { prefix }: Names): Span[] {
  const from = plain.length - plain.trimStart().length
  const to = plain.trimEnd().length
  const written = plain.slice(from, to)
  if (written === '') return []
  if (address.test(written)) return [{ start: from, end: to }]
  const at: Span[] = []
  const opening = linkStart.exec(written)?.[0].length ?? 0
  const head = opening + (prefix.exec(written.slice(opening))?.[0].length ?? 0)
  if (head > 0) at.push({ start: from, end: from + head })
  const options = bar.exec(written.slice(head))
  if (options) at.push({ start: from + head + options.index, end: to })
  else {
    const closing = written.indexOf(']]', head)
    if (closing >= 0) at.push({ start: from + closing, end: from + closing + 2 })
  }
  return at
}

/** The brackets, references and comments of a value that do not pair. */
function unpaired(value: string, plain: string, skipped: Piece[]): Span[] {
  const opened: number[] = []
  const at: Span[] = []
  for (const { index, 0: bracket } of plain.matchAll(brackets)) {
    if (bracket === '[[') opened.push(index)
    else if (opened.pop() === undefined) at.push({ start: index, end: index + 2 })
  }
  at.push(...opened.map(start => ({ start, end: start + 2 })))
  for (const { index, 0: tag } of plain.matchAll(strayRef)) {
    at.push({ start: index, end: index + tag.length })
  }
  for (const { start, comment, open } of skipped) {
    if (open) at.push({ start, end: comment ? start + 4 : tagEnd(value, start).end })
  }
  return at.sort((a, b) => a.start - b.start)
}

function readValue(field: string, value: string, config: ListConfig, names: Names): Found[] {
  const { known, photos } = names
  const unknown = !known.has(field) && field !== '' && !/^\d+$/.test(field)
  const near = unknown ? nearField(field, config) : undefined
  const named: Found[] = unknown
    ? [{ kind: 'unknown-field', field, ...(near !== undefined && { near }), at: [] }]
    : []
  const photo = photos.has(field)
  if (!photo && !marks.test(value)) return named

  const skipped = pieces(value)
  const plain = skipped.reduce((text, { start, end }) => blanked(text, start, end), value)

  const found: Found[] = []
  const sign = (kind: Found['kind'], at: Span[], name?: string): void => {
    found.push({ kind, field, ...(name !== undefined && { name }), at, inValue: at })
  }
  const wrong = photo ? misformed(plain, names) : []
  if (wrong.length > 0) sign('photo-form', wrong)
  for (const match of untemplated(plain).matchAll(ownLine)) {
    const [written, name = ''] = match
    if (!known.has(name)) continue
    const start = match.index + written.indexOf(name)
    sign('lost-bar', [{ start, end: match.index + written.length }], name)
    break
  }
  const loose = unpaired(value, plain, skipped)
  if (loose.length > 0) sign('unbalanced', loose)
  return [...found, ...named]
}

/** The end of a text without the blanks before it. */
function trimmedEnd(text: string, start: number, end: number): number {
  let at = end
  while (at > start && /\s/.test(text[at - 1]!)) at -= 1
  return at
}

/** The offsets of the bars between two places that no comment holds. */
function barsIn(text: string, start: number, end: number): number[] {
  const plain = text.slice(start, end).replace(comments, found => ' '.repeat(found.length))
  return [...plain.matchAll(/\|/g)].map(({ index }) => start + index)
}

/** The stretches of a row that no field holds: text after a bar with no `=`. */
function strays({ text }: Page, { index, span, params }: Row, config: ListConfig): Found[] {
  const found: Found[] = []
  let from = span.start
  let before: string | undefined
  for (const param of [...params, undefined]) {
    const to = param?.nameSpan.start ?? span.end - 2
    const bars = barsIn(text, from, to)
    // The last bar before a name is the name's own.
    const ends = [...bars.slice(1), to]
    const parts = bars.slice(0, param ? -1 : bars.length).flatMap((start, i) => {
      const part = text.slice(start + 1, ends[i]).replace(comments, '')
      return part.trim() === '' ? [] : [{ start, end: trimmedEnd(text, start, ends[i]!) }]
    })
    if (parts.length > 0) {
      const at = [{ start: parts[0]!.start, end: parts.at(-1)!.end }]
      const shown =
        before !== undefined &&
        isPhoto(before, config) &&
        isDisplay(text.slice(at[0]!.start, at[0]!.end), config)
      const more = { ...(before && { field: before }), ...(shown && { photo: true as const }) }
      found.push({ kind: 'positional', row: index, ...more, at })
    }
    if (param) {
      from = param.valueSpan.end
      before = param.name
    }
  }
  return found
}

function doubled({ index, params }: Row): Found[] {
  const byName = new Map<string, Row['params']>()
  for (const param of params) {
    const same = byName.get(param.name)
    if (same) same.push(param)
    else byName.set(param.name, [param])
  }
  return [...byName].flatMap(([field, [first, second, ...more]]): Found[] => {
    if (!second) return []
    const at = [first!, second, ...more].map(({ nameSpan, valueSpan }) => ({
      start: nameSpan.start,
      end: valueSpan.end
    }))
    const values = {
      first: first!.value,
      second: second.value,
      same: first!.value === second.value
    }
    return [{ kind: 'duplicate-param', row: index, field, at, values }]
  })
}

/** The innermost opening of a row that has no end: the row's own where none in it is found. */
function opening({ text }: Page, { span }: Row): Span {
  const own = text.slice(span.start, span.end)
  const skipped = pieces(own)
  const open = skipped.find(piece => piece.open)
  if (open) {
    const end = open.comment ? open.start + 4 : tagEnd(own, open.start).end
    return { start: span.start + open.start, end: span.start + end }
  }
  const plain = skipped.reduce((left, { start, end }) => blanked(left, start, end), own)
  const stack: { at: number; bracket: string }[] = []
  let last: { open: number; close: number } | undefined
  const openers: Record<string, string> = { '}}': '{{', ']]': '[[', '}-': '-{' }
  for (const { index, 0: bracket } of plain.matchAll(/-\{(?!\{)|\{\{|\}\}|\}-|\[\[|\]\]/g)) {
    if (openers[bracket] === undefined) stack.push({ at: index, bracket })
    else if (stack.at(-1)?.bracket === openers[bracket]) {
      const open = stack.pop()!.at
      if (bracket === '}}') last = { open, close: index }
    }
  }
  // A `}}` on a line of its own that ends the text is the row's, though an inner one took it.
  const taken =
    stack.length === 1 &&
    last !== undefined &&
    /^\}\}\s*$/.test(own.slice(last.close)) &&
    /\n[ \t]*$/.test(own.slice(0, last.close))
  const at = span.start + (taken ? last!.open : (stack.at(-1)?.at ?? 0))
  return { start: at, end: at + 2 }
}

/**
 * Whether two signs are told of the same pieces. A sign is taken for one of a page only when the
 * page itself has one like it: nothing else ties the two together.
 */
export const sameSign = (a: Found, b: Found): boolean =>
  a.kind === b.kind &&
  a.row === b.row &&
  a.field === b.field &&
  a.name === b.name &&
  a.near === b.near &&
  a.count === b.count &&
  JSON.stringify(a.inValue ?? a.at) === JSON.stringify(b.inValue ?? b.at)

function readerFound(page: Page, row: Row, config: ListConfig): Found[] {
  if (row.problem === 'unclosed') {
    return [{ kind: 'unclosed', row: row.index, at: [opening(page, row)] }]
  }
  return row.problem === undefined ? [] : [...strays(page, row, config), ...doubled(row)]
}

/** What stands right after the rows that are in no other row. */
function leftovers(page: Page): Found[] {
  const { text } = page
  let reached = 0
  return page.rows.flatMap(({ index, span, problem }): Found[] => {
    // A row in another is followed by what closes that one.
    if (span.start < reached) return []
    reached = span.end
    if (problem === 'unclosed') return []
    sameLineComments.lastIndex = span.end
    const from = span.end + sameLineComments.exec(text)![0].length
    const after = text.slice(from, from + afterRow)
    const braces = /^(\s*)(\}+)/.exec(after)
    if (braces) {
      const start = from + braces[1]!.length
      const at = [{ start, end: start + braces[2]!.length }]
      return [{ kind: 'stray-close', row: index, at }]
    }
    const lead = /^[ \t]*(?=[^\s<{|=])/.exec(after)
    if (!lead) return []
    const start = from + lead[0].length
    const stops = /\n|<!--|\{\{/.exec(text.slice(start))
    const end = trimmedEnd(text, start, stops ? start + stops.index : text.length)
    return [{ kind: 'text-after', row: index, at: [{ start, end }] }]
  })
}

type TemplateOf = ReturnType<typeof templateNames>

/** What follows the name of a row template in a name that is not one. */
function afterRowName(name: string, templateOf: TemplateOf): string | undefined {
  for (const { index } of name.slice(0, longestName).matchAll(/\s/g)) {
    if (templateOf(name.slice(0, index)) !== 'row') continue
    const rest = name.slice(index).trim()
    return rest === '' ? undefined : rest.split('\n')[0]!.trim()
  }
  return undefined
}

/**
 * The starts of rows that are no rows of the page: rows in a comment, rows swallowed, names with
 * something after them; and a comment left open outside the rows.
 */
function lost(page: Page, skipped: Piece[]): Found[] {
  const { rows, text, templates } = page
  const templateOf = templateNames(templates)
  const read = new Set(rows.map(row => row.span.start))
  /** The last row that starts before a place, or the first; `ahead` counts from the one after. */
  const by = (at: number, ahead = 0): { row?: number } => {
    let low = 0
    let high = rows.length
    while (low < high) {
      const middle = (low + high) >> 1
      if (rows[middle]!.span.start <= at) low = middle + 1
      else high = middle
    }
    const index = Math.max(Math.min(low - 1 + ahead, rows.length - 1), 0)
    return rows.length === 0 ? {} : { row: index }
  }
  const found: Found[] = []
  for (const { start, comment, open } of skipped) {
    const inRow = rows.some(row => row.span.start <= start && start < row.span.end)
    if (comment && open && !inRow) {
      found.push({ kind: 'unbalanced', ...by(start), at: [{ start, end: start + 4 }] })
    }
  }
  const swallowed = new Map<number | undefined, { count: number; at: Span[] }>()
  let next = 0
  for (const match of text.matchAll(templateStart)) {
    const at = match.index
    // Three braces open an argument.
    if (read.has(at) || text[at - 1] === '{') continue
    const name = match[1]!.replace(/<!--[\s\S]*?-->/g, '')
    let tail: string | undefined
    const starts = templateOf(name) === 'row'
    const closing = text[at + match[0].length]
    const whole = starts && (closing === undefined || closing === '|' || closing === '}')
    if (starts && !whole) {
      const from = at + match[0].length
      tail = text.slice(from, from + longestName).split('\n')[0]!.trim()
    } else if (!starts) tail = afterRowName(name, templateOf)
    if (!whole && !tail) continue
    while (next < skipped.length && skipped[next]!.end <= at) next += 1
    const piece = skipped[next]
    const hidden = piece !== undefined && piece.start <= at ? piece : undefined
    const named = { start: at, end: at + 2 + match[1]!.trimEnd().length }
    // What a reference holds is shown nowhere as rows; other tags show it as text.
    const holder = hidden === undefined ? at : hidden.reference ? hidden.start : undefined
    if (whole && holder !== undefined) {
      const { row } = by(holder)
      let held = swallowed.get(row)
      if (!held) {
        // Where a reference holds them, the reference is what to mend.
        const tag = hidden && { start: holder, end: tagEnd(text, holder).end }
        swallowed.set(row, (held = { count: 0, at: tag ? [tag] : [] }))
      }
      held.count += 1
      if (!hidden) held.at.push(named)
    } else if (whole && hidden!.comment) {
      found.push({ kind: 'commented-out', ...by(at), at: [named] })
    } else if (!whole && hidden === undefined) {
      const start = text.indexOf(tail!, at + 2)
      const spot = [{ start, end: start + tail!.length }]
      // At the index that the row will have once mended: that of the one after it.
      found.push({ kind: 'row-name', ...by(at, 1), name: tail!, at: spot })
    }
  }
  for (const [row, { count, at }] of swallowed) {
    found.push({ kind: 'swallowed', ...(row !== undefined && { row }), count, at })
  }
  return found
}

/** The first row of each table that has no header, a table ending only where `|}` ends it. */
function unheaded({ text, tables, rows, templates }: Page, skipped: Piece[]): Found[] {
  if (templates.header.length === 0) return []
  let next = 0
  const ends = [...text.matchAll(tableEnd)].flatMap(({ index }) => {
    while (next < skipped.length && skipped[next]!.end <= index) next += 1
    return skipped[next] !== undefined && skipped[next]!.start <= index ? [] : [{ at: index }]
  })
  const marks: { at: number; header?: true; row?: number }[] = [
    ...ends,
    ...tables.flatMap(({ header }) =>
      header ? [{ at: header.start, header: true as const }] : []
    ),
    ...rows.map(({ index, span }) => ({ at: span.start, row: index }))
  ]
  const found: Found[] = []
  let headed = false
  for (const { header, row } of marks.sort((a, b) => a.at - b.at)) {
    if (header) headed = true
    else if (row === undefined) headed = false
    else if (!headed) {
      const { start } = rows[row]!.span
      const end = start + /^\{\{[^|\n}<]*/.exec(text.slice(start))![0].trimEnd().length
      found.push({ kind: 'no-header', row, at: [{ start, end }] })
      // Told once for the table.
      headed = true
    }
  }
  return found
}

/** A sign of a value at its place in the page. */
function placed({ at, ...sign }: Found, row: number, param: Row['params'][number]): Found {
  const from = param.valueSpan.start
  const moved = at.map(({ start, end }) => ({ start: start + from, end: end + from }))
  return { ...sign, row, at: sign.kind === 'unknown-field' ? [param.nameSpan] : moved }
}

/** Without the places that a row without an end, or a comment outside the rows, tells already. */
function once(sign: Found, told: Set<number>): Found[] {
  if (sign.kind !== 'unbalanced') return [sign]
  const left = sign.at.flatMap(({ start }, i) => (told.has(start) ? [] : [i]))
  if (left.length === sign.at.length) return [sign]
  if (left.length === 0) return []
  const at = left.map(i => sign.at[i]!)
  return [{ ...sign, at, ...(sign.inValue && { inValue: left.map(i => sign.inValue![i]!) }) }]
}

const onPage = new WeakMap<ListConfig, WeakMap<Page, Found[]>>()

/** The signs of a page, read once however many ask. */
export function found(page: Page, config: ListConfig): Found[] {
  let pages = onPage.get(config)
  if (!pages) onPage.set(config, (pages = new WeakMap()))
  let signs = pages.get(page)
  if (!signs) pages.set(page, (signs = readSigns(page, config)))
  return signs
}

function readSigns(page: Page, config: ListConfig): Found[] {
  const skipped = pieces(page.text)
  const outer = [
    ...page.rows.flatMap(row => readerFound(page, row, config)),
    ...leftovers(page),
    ...lost(page, skipped),
    ...unheaded(page, skipped)
  ]
  const startsOf = (kinds: Found['kind'][]): Set<number> =>
    new Set(outer.flatMap(({ kind, at }) => (kinds.includes(kind) ? at.map(a => a.start) : [])))
  const swallowing = startsOf(['swallowed'])
  const told = startsOf(['unclosed', 'unbalanced', 'swallowed'])
  return [
    ...outer.flatMap(sign => once(sign, swallowing)),
    ...page.rows.flatMap(({ index, params }) =>
      params.flatMap(param =>
        valueFound(param.name, param.value, config).flatMap(sign =>
          once(placed(sign, index, param), told)
        )
      )
    )
  ]
}
