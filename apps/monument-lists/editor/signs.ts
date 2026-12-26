// Signs that the markup of a list is broken, told from a page as the reader sees it. Those of a
// value are told from the value alone, so that a changed one is judged as it stands now. Which
// fields and file prefixes there are is the configuration's.
import type { ListConfig } from '../config/lists.ts'
import { afterTag, templateNames, type Page, type Row } from './wikitext/page.ts'

export interface Sign {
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
  /** The index of the row on the page: the row itself, or the one the sign stands by. */
  row?: number
  field?: string
  /** For a lost bar, the field whose line stands in the value. */
  name?: string
  /** For an unknown field, the known one that it is likely a misspelling of. */
  near?: string
}

/** A comment, or a tag whose content the preprocessor does not read. */
interface Piece {
  start: number
  end: number
  comment: boolean
  /** A comment or a reference that is not closed. */
  open: boolean
}

const openRef = /^<ref(?=[\s>])/i
const closedRef = /(?:\/>|<\/ref\s*>)$/i
const strayRef = /<\/ref\s*>/i
const brackets = /\[\[|\]\]/g
const ownLine = /\n[ \t]*([^\n=|<>{}[\]]+?)[ \t]*=/g
const link = /\[\[|\]\]|^\[?https?:\/\//i
const bar = /\||\{\{!\}\}/
// What a value must hold for any sign but those of a photo.
const marks = /[[\]<\n]/
const rowStart = /\{\{([^{}|<>[\]]*)(?=[|}<]|$)/g
const afterRow = 200

function pieces(text: string): Piece[] {
  const found: Piece[] = []
  const tags = { unclosed: new Set<string>(), nextEnd: 0 }
  let at = text.indexOf('<')
  while (at >= 0) {
    const comment = text.startsWith('<!--', at)
    let end: number
    let open = false
    if (comment) {
      const closed = text.indexOf('-->', at + 4)
      open = closed < 0
      end = open ? text.length : closed + 3
    } else {
      end = afterTag(text, at, tags)
      const tag = text.slice(at, end)
      open = openRef.test(tag) && !closedRef.test(tag)
    }
    if (end > at + 1) found.push({ start: at, end, comment, open })
    at = text.indexOf('<', end)
  }
  return found
}

function paired(plain: string): boolean {
  let depth = 0
  for (const [bracket] of plain.matchAll(brackets)) {
    depth += bracket === '[[' ? 1 : -1
    if (depth < 0) return false
  }
  return depth === 0
}

const normal = (name: string): string => name.replace(/[\s_]+/g, ' ').trim().toLowerCase()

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
  near: Map<string, string | undefined>
  /** The signs by name and value. */
  read: Map<string, Sign[]>
}

const namesByConfig = new WeakMap<ListConfig, Names>()

function namesOf(config: ListConfig): Names {
  let names = namesByConfig.get(config)
  if (names === undefined) {
    const prefixes = ['File', 'Image', ...(config.filePrefixes ?? [])]
    names = {
      known: new Set(config.fields.map(field => field.name)),
      photos: new Set(config.fields.filter(f => f.kind === 'photo').map(field => field.name)),
      prefix: new RegExp(`^(?:${prefixes.join('|')})[ _]*:`, 'i'),
      near: new Map(),
      read: new Map()
    }
    namesByConfig.set(config, names)
  }
  return names
}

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

/** The signs of a parameter, told by its name and value alone. */
export function valueSigns(field: string, value: string, config: ListConfig): Sign[] {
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

function readValue(field: string, value: string, config: ListConfig, names: Names): Sign[] {
  const { known, photos, prefix } = names
  const unknown = !known.has(field) && field !== '' && !/^\d+$/.test(field)
  const near = unknown ? nearField(field, config) : undefined
  const named: Sign[] = unknown
    ? [{ kind: 'unknown-field', field, ...(near !== undefined && { near }) }]
    : []
  const photo = photos.has(field)
  if (!photo && !marks.test(value)) return named

  let plain = ''
  let from = 0
  let open = false
  for (const piece of pieces(value)) {
    plain += value.slice(from, piece.start)
    from = piece.end
    open ||= piece.open
  }
  plain += value.slice(from)

  const found: Sign[] = []
  const written = plain.trim()
  if (photo && (link.test(written) || prefix.test(written) || bar.test(written))) {
    found.push({ kind: 'photo-form', field })
  }
  for (const [, name] of plain.matchAll(ownLine)) {
    if (!known.has(name!)) continue
    found.push({ kind: 'lost-bar', field, name: name! })
    break
  }
  if (open || strayRef.test(plain) || !paired(plain)) found.push({ kind: 'unbalanced', field })
  return [...found, ...named]
}

/** Parameter before the first text of a row that no field holds. */
function strayAfter(page: Page, { span, params }: Row): string | undefined {
  let from = span.start
  let before: string | undefined
  for (const { name, nameSpan, valueSpan } of [...params, undefined].map(
    param => param ?? { name: '', nameSpan: { start: span.end - 2 }, valueSpan: { end: 0 } }
  )) {
    const gap = page.text.slice(from, nameSpan.start).replace(/<!--[\s\S]*?-->/g, '')
    if (gap.split('|').slice(1).some(part => part.trim() !== '')) return before
    from = valueSpan.end
    before = name
  }
  return undefined
}

function readerSign(page: Page, row: Row): Sign[] {
  const { index, problem, params } = row
  if (problem === undefined) return []
  let field: string | undefined
  if (problem === 'positional') field = strayAfter(page, row)
  else if (problem === 'duplicate-param') {
    const names = new Set<string>()
    field = params.find(({ name }) => names.size === names.add(name).size)?.name
  }
  return [{ kind: problem, row: index, ...(field !== undefined && { field }) }]
}

/** What stands right after the rows that are in no other row. */
function leftovers(page: Page): Sign[] {
  let reached = 0
  return page.rows.flatMap(({ index, span, problem }): Sign[] => {
    // A row in another is followed by what closes that one.
    if (span.start < reached) return []
    reached = span.end
    if (problem === 'unclosed') return []
    const after = page.text.slice(span.end, span.end + afterRow)
    if (/^\s*\}/.test(after)) return [{ kind: 'stray-close', row: index }]
    return /^[ \t]*[^\s<{|=]/.test(after) ? [{ kind: 'text-after', row: index }] : []
  })
}

/** The starts of rows that are no rows of the page, and a comment left open outside them. */
function lost(page: Page): Sign[] {
  const { rows, text, templates } = page
  const templateOf = templateNames(templates)
  const read = new Set(rows.map(row => row.span.start))
  /** The last row that starts before a place, or the first. */
  const by = (at: number): { row?: number } => {
    let low = 0
    let high = rows.length
    while (low < high) {
      const middle = (low + high) >> 1
      if (rows[middle]!.span.start <= at) low = middle + 1
      else high = middle
    }
    return rows.length === 0 ? {} : { row: Math.max(low - 1, 0) }
  }
  const skipped = pieces(text)
  const found: Sign[] = []
  for (const { start, comment, open } of skipped) {
    const inRow = rows.some(row => row.span.start <= start && start < row.span.end)
    if (comment && open && !inRow) found.push({ kind: 'unbalanced', ...by(start) })
  }
  let next = 0
  for (const match of text.matchAll(rowStart)) {
    const at = match.index
    // Three braces open an argument.
    if (read.has(at) || text[at - 1] === '{' || templateOf(match[1]!) !== 'row') continue
    while (next < skipped.length && skipped[next]!.end <= at) next += 1
    const piece = skipped[next]
    if (piece === undefined || piece.start > at) found.push({ kind: 'swallowed', ...by(at) })
    else if (piece.comment) found.push({ kind: 'commented-out', ...by(at) })
  }
  return found
}

function unheaded({ tables, templates }: Page): Sign[] {
  if (templates.header.length === 0) return []
  return tables.flatMap(({ header, rows }): Sign[] =>
    header === undefined && rows.length > 0 ? [{ kind: 'no-header', row: rows[0]! }] : []
  )
}

// A page is not changed once read, so what is told of it is told once.
const byPage = new WeakMap<Page, Sign[]>()

/** The signs that the page tells and its values alone do not. */
export function pageSigns(page: Page): Sign[] {
  let found = byPage.get(page)
  if (found === undefined) {
    found = [
      ...page.rows.flatMap(row => readerSign(page, row)),
      ...leftovers(page),
      ...lost(page),
      ...unheaded(page)
    ]
    byPage.set(page, found)
  }
  return found
}

export function signsOf(page: Page, config: ListConfig): Sign[] {
  const values = page.rows.flatMap(({ index, params }) =>
    params.flatMap(({ name, value }) =>
      valueSigns(name, value, config).map(sign => ({ ...sign, row: index }))
    )
  )
  return [...pageSigns(page), ...values]
}
