// The changes of a page's text that would mend a sign: the safe one, where one answer is surely
// right and nothing else goes, and the choices that are the person's. Each is offered only after it
// was applied to the whole page's text and that was read again: every other row is as it was, the
// sign is gone, none is new, and every word that is gone is told in `loses`.
import type { ListConfig } from '../config/lists.ts'
import { damage, rowStarts, wordsGone } from './damage.ts'
import {
  filePrefix,
  found,
  isDisplay,
  isKnown,
  isPhoto,
  sameSign,
  tagEnd,
  valueFound,
  type Found
} from './detect.ts'
import { valueProblem } from './wikitext/change.ts'
import { readPage, type Page, type Param, type Row, type Span } from './wikitext/page.ts'

export interface Edit {
  at: Span
  to: string
}

export interface Fix {
  /** A name for the screen's text, which `values` fill. */
  kind:
    | 'remove'
    | 'keep-first'
    | 'keep-second'
    | 'join'
    | 'add-equals'
    | 'add-bar'
    | 'close'
    | 'unopen'
    | 'comment'
    | 'rename'
  /** In the page's text; none where there is no page. */
  edits: Edit[]
  safe: boolean
  /** The text that would go. */
  loses?: string
  values?: Record<string, string>
  /** For the sign of a value, the whole value as mended. */
  value?: string
}

const comments = /<!--[\s\S]*?-->/
// Fields whose values go where no template is expanded.
const literal = ['photo', 'commonscat']
// Fields that no text is added to.
const exact = ['id', 'lat', 'lon', 'number', 'wikidata']
const commons = /^\[?https?:\/\/commons(?:\.m)?\.wikimedia\.org\/wiki\/([^\s\]?#|]+)\]?$/i
// A tag's name and attributes, as far as they read.
const attributes = /^<ref(?:\s+[\w-]+\s*=\s*(?:"[^"\n]*"|'[^'\n]*'|[^\s"'>/|<]+))*/i

const edit = (start: number, end: number, to = ''): Edit => ({ at: { start, end }, to })

function fix(kind: Fix['kind'], edits: Edit[], more: Partial<Fix> = {}): Fix {
  return { kind, edits, safe: false, ...more }
}

/** Where the blanks before a place begin. */
function beforeBlanks(text: string, at: number): number {
  let from = at
  while (from > 0 && /\s/.test(text[from - 1]!)) from -= 1
  return from
}

/** Where the blanks after a place end, on its line. */
function afterBlanks(text: string, at: number): number {
  let to = at
  while (text[to] === ' ' || text[to] === '\t') to += 1
  return to
}

/** A parameter with its bar and the blanks before that. */
function removal(text: string, { nameSpan, valueSpan }: Param): Edit {
  const bar = text.lastIndexOf('|', nameSpan.start)
  return edit(beforeBlanks(text, bar), valueSpan.end)
}

/** Removes a parameter; a comment that would go with it makes that a loss. */
function dropped(text: string, param: Param, kind: Fix['kind'], safe: boolean, value: string): Fix {
  const removed = removal(text, param)
  const held = text.slice(removed.at.start, removed.at.end)
  const lost = comments.test(held) ? held.trim() : safe ? undefined : value
  const more = { safe: safe && !comments.test(held), ...(lost !== undefined && { loses: lost }) }
  return fix(kind, [removed], more)
}

function positional(page: Page, row: Row, { field, at }: Found, config: ListConfig): Fix[] {
  const { text } = page
  const { start, end } = at[0]!
  const stray = text.slice(start, end)
  const before = row.params.findLast(p => p.name === field && p.valueSpan.end <= start)
  const remove = fix('remove', [edit(before ? beforeBlanks(text, start) : start, end)], {
    loses: stray
  })
  const photo = before !== undefined && isPhoto(before.name, config)
  if (photo && isDisplay(stray, config)) return [{ ...remove, safe: true }]
  const found: Fix[] = []
  const written = stray.slice(1).trim()
  const named = config.fields
    .map(f => f.name)
    .filter(name => written === name || written.startsWith(`${name} `))
    .sort((a, b) => b.length - a.length)[0]
  if (named !== undefined) {
    const place = start + stray.indexOf(named) + named.length
    found.push(fix('add-equals', [edit(place, place, '=')], { values: { field: named } }))
  }
  const kind = config.fields.find(f => f.name === before?.name)?.kind
  if (before && !photo && !(kind !== undefined && exact.includes(kind))) {
    const bar = kind !== undefined && literal.includes(kind) ? '&#124;' : '{{!}}'
    const blank = text.slice(before.valueSpan.end, start).trim() === ''
    const joined = edit(blank ? before.valueSpan.end : start, start + 1, bar)
    found.push(fix('join', [joined], { values: { field: before.name } }))
  }
  return [...found, remove]
}

/** The fixes of two parameters that stand for one field. */
function either(text: string, first: Param, second: Param, keep: (kept: Param) => Edit[]): Fix[] {
  const choice = (kept: Param, other: Param, safe: boolean): Fix => {
    const kind = kept === first ? 'keep-first' : 'keep-second'
    const gone = dropped(text, other, kind, safe, other.value)
    return { ...gone, edits: [...gone.edits, ...keep(kept)], values: { value: kept.value } }
  }
  if (first.value === second.value || second.value === '') return [choice(first, second, true)]
  if (first.value === '') return [choice(second, first, true)]
  return [choice(first, second, false), choice(second, first, false)]
}

function duplicate({ text }: Page, row: Row, { field }: Found): Fix[] {
  const [first, second, ...more] = row.params.filter(p => p.name === field)
  if (!first || !second || more.length > 0) return []
  const fixes = either(text, first, second, () => [])
  // The same or an empty one goes: there is nothing to keep rather than the other.
  return fixes.map(f => (f.safe ? { ...f, kind: 'remove', values: {} } : f))
}

function misspelt({ text }: Page, row: Row, { field, near }: Found): Fix[] {
  const wrong = row.params.filter(p => p.name === field)
  if (near === undefined || wrong.length !== 1) return []
  const rename = edit(wrong[0]!.nameSpan.start, wrong[0]!.nameSpan.end, near)
  const right = row.params.filter(p => p.name === near)
  const values = { from: field!, to: near }
  if (right.length === 0) return [fix('rename', [rename], { safe: true, values })]
  if (right.length > 1) return []
  const [first, second] = [right[0]!, wrong[0]!].sort((a, b) => a.nameSpan.start - b.nameSpan.start)
  return either(text, first!, second!, kept => (kept === wrong[0] ? [rename] : []))
}

/**
 * Where what was left open would most likely end: at its line's end, before a `}}` that closes
 * what holds it, and, a link or a template, before the first `,` or `;` of plain text.
 */
function closing(text: string, from: number, piece: string): number {
  const line = /[^\n]*/y
  line.lastIndex = from
  let rest = line.exec(text)![0]
  let depth = 0
  for (const { index, 0: braces } of rest.matchAll(/\{\{|\}\}/g)) {
    if (braces === '{{') depth += 1
    else if (depth === 0) {
      rest = rest.slice(0, index)
      break
    } else depth -= 1
  }
  const clause = piece === '[[' || piece === '{{'
  const stop = !clause || rest.includes('|') ? -1 : rest.search(/[,;]/)
  return from + (stop >= 0 ? stop : rest.trimEnd().length)
}

/** The closing of a link: the one bracket that is missing where the other is there. */
function linkClosing(text: string, start: number, end: number): Fix[] {
  const close = closing(text, end, '[[')
  // A single `]` that closes no link of its own. No lookbehind: Safari has it only since 16.4.
  const outer = text.slice(end, close).replace(/\[[^[\]]*\]/g, found => ' '.repeat(found.length))
  const half = /(?:^|[^\]])\](?!\])/.exec(outer)
  if (half) {
    const at = end + half.index + half[0].length
    return [fix('close', [edit(at, at, ']')], { values: { text: ']' } })]
  }
  // A third bracket is no closing.
  if (text[start - 1] === '[' || text[end] === '[' || text[close - 1] === ']') return []
  return [fix('close', [edit(close, close, ']]')], { values: { text: ']]' } })]
}

/** Whether taking a piece out would join two texts into a number. */
const joinsNumber = (text: string, start: number, end: number): boolean => {
  const around = `${text.slice(Math.max(start - 1, 0), start)}|${text.slice(end, end + 1)}`
  return /^(?:\p{N}\|[\p{L}\p{N}]|\p{L}\|\p{N})$/u.test(around)
}

/** A reference whose tag or content has no end. */
function reference(text: string, { start, end }: Span): Fix[] {
  const piece = text.slice(start, end)
  const tag = tagEnd(text, start)
  const rest = text.slice(end, text.indexOf('\n', end) < 0 ? text.length : text.indexOf('\n', end))
  // Nothing after it: what it would hold is not there, so it is closed by itself.
  const empty = /^[ \t]*(?:$|\||\}\})/.test(rest) && /\sname\s*=/i.test(piece)
  const named = /\sname\s*=\s*[^\s>/]/i.test(piece)
  const unopen = joinsNumber(text, start, end)
    ? []
    : [fix('unopen', [edit(start, end)], { values: { text: piece }, ...(named && { loses: piece }) })]
  const completing = (at: number, mark: string): Fix =>
    fix('close', [edit(at, at, mark)], { values: { text: mark } })
  if (!tag.complete) {
    const read = attributes.exec(piece)![0].length
    if (piece.endsWith('/')) return [completing(end, '>'), ...unopen]
    const after = piece.slice(read).trim()
    return after !== '' || !named
      ? unopen
      : [completing(end, empty ? '/>' : '>'), ...unopen]
  }
  // A closing tag that stands there without its own end only wants that.
  const half = /<\/ref(?=[ \t]*(?:$|[|}<]))/i.exec(rest)
  if (half) return [completing(end + half.index + half[0].length, '>'), ...unopen]
  if (empty) {
    return [fix('close', [edit(end - 1, end, '/>')], { values: { text: '/>' } }), ...unopen]
  }
  return [completing(closing(text, end, piece), '</ref>'), ...unopen]
}

/** The fixes of an opening or a closing that pairs with nothing; `close` ends what holds it. */
function loose(text: string, span: Span, close?: number): Fix[] {
  const { start, end } = span
  const piece = text.slice(start, end)
  if (piece === ']]' || /^<\//.test(piece)) {
    return [fix('remove', [edit(start, end)], { loses: piece })]
  }
  if (/^<ref/i.test(piece)) return reference(text, span)
  const unopen = fix('unopen', [edit(start, end)], { values: { text: piece } })
  if (piece === '[[') {
    const found = linkClosing(text, start, end)
    return [...found, unopen]
  }
  const ending = piece === '{{' ? '}}' : piece === '-{' ? '}-' : '-->'
  const at = close ?? closing(text, end, piece)
  return [fix('close', [edit(at, at, ending)], { values: { text: ending } }), unopen]
}

function unclosed(text: string, row: Row, { at }: Found): Fix[] {
  const [spot] = at
  if (spot!.start === row.span.start) {
    const held = text.slice(row.span.start, row.span.end)
    // The table's next row or its end: the row's end is missing before it.
    const table = /\n[ \t]*\|(?:-|\}(?!\}))/.exec(held)
    const last = beforeBlanks(text, table ? row.span.start + table.index : row.span.end)
    const blanks = afterBlanks(text, last)
    // Where the end alone was taken out, its line is there still, empty.
    const line = text[blanks] === '\n' ? afterBlanks(text, blanks + 1) : blanks
    const empty = line > blanks && (line === text.length || text[line] === '\n')
    const own = row.layout === 'lines'
    const end = own && empty ? line : blanks
    const to = own && !empty ? '\n}}' : '}}'
    return [fix('close', [edit(end, end, to)], { values: { text: '}}' } })]
  }
  return loose(text, spot!)
}

/** The file's name where a value is the address of its page on Commons. */
function commonsFile(address: string, config: ListConfig): string | undefined {
  const title = commons.exec(address)?.[1]
  if (title === undefined) return undefined
  let name: string
  try {
    name = decodeURIComponent(title).replace(/_/g, ' ')
  } catch {
    return undefined
  }
  const prefix = filePrefix(config).exec(name)
  return prefix ? name.slice(prefix[0].length) : undefined
}

/** Of the value's own pieces: `close` is where what it holds is closed. */
function ofValue(value: string, sign: Found, config: ListConfig): Fix[] {
  const { kind, at } = sign
  if (kind === 'unbalanced') {
    if (at.length !== 1) return []
    const piece = value.slice(at[0]!.start, at[0]!.end)
    return loose(value, at[0]!, piece === '{{' || piece === '<!--' ? value.length : undefined)
  }
  if (kind !== 'photo-form' || at.length === 0) return []
  const pieces = at.map(({ start, end }) => value.slice(start, end))
  if (pieces.some(piece => /^\[?https?:/i.test(piece))) {
    const name = at.length === 1 ? commonsFile(pieces[0]!, config) : undefined
    if (name === undefined) return []
    return [fix('remove', [edit(at[0]!.start, at[0]!.end, name)], { loses: pieces[0]! })]
  }
  // What follows a link that is not closed is no option of the photo: the link is closed first.
  if (value.startsWith('[[') && !value.includes(']]')) return []
  const options = pieces.find(piece => piece.startsWith('|') || piece.startsWith('{{!}}'))
  const shown = options === undefined || isDisplay(options.replaceAll('{{!}}', '|'), config)
  const more = { safe: shown, ...(options !== undefined && { loses: options }) }
  return [fix('remove', at.map(({ start, end }) => edit(start, end)), more)]
}

export const applied = (text: string, edits: Edit[]): string =>
  edits
    .toSorted((a, b) => b.at.start - a.at.start || b.at.end - a.at.end)
    .reduce((left, { at, to }) => left.slice(0, at.start) + to + left.slice(at.end), text)

/** The fixes of a sign of a value alone, told as the whole value mended. */
export function valueFixes(value: string, sign: Found, config: ListConfig): Fix[] {
  return ofValue(value, sign, config).map(({ edits, ...rest }) => ({
    ...rest,
    edits,
    value: applied(value, edits)
  }))
}

function rowName(text: string, { at, name }: Found, config: ListConfig): Fix[] {
  const [spot] = at
  const field = /^([^=|]+?)\s*=/.exec(name!)?.[1]
  if (field !== undefined && isKnown(field, config)) {
    const bar = edit(spot!.start, spot!.start, '|')
    return [fix('add-bar', [bar], { safe: true, values: { field } })]
  }
  const loses = text.slice(spot!.start, spot!.end)
  // Another row starts there: the one that runs into it is what to take off.
  if (name!.startsWith('{{')) {
    const call = text.lastIndexOf('{{', spot!.start - 1)
    const gone = text.slice(call, spot!.start).trim()
    return [fix('remove', [edit(call, spot!.start)], { loses: gone })]
  }
  return [fix('remove', [edit(spot!.start, spot!.end)], { loses })]
}

/** The changes that may mend a sign of a page, not yet tried. */
export function proposed(page: Page, sign: Found, config: ListConfig): Fix[] {
  const row = sign.row === undefined ? undefined : page.rows[sign.row]
  const { kind, at, field, name } = sign
  const { text } = page
  if (kind === 'swallowed') {
    const [tag] = at
    if (!tag || !text.startsWith('<', tag.start)) return []
    return loose(text, tag)
  }
  if (kind === 'row-name') return rowName(text, sign, config)
  if (!row) return []
  if (kind === 'unclosed') return unclosed(text, row, sign)
  if (kind === 'positional') return positional(page, row, sign, config)
  if (kind === 'duplicate-param') return duplicate(page, row, sign)
  if (kind === 'unknown-field') return misspelt(page, row, sign)
  const [spot] = at
  if (kind === 'stray-close') {
    const loses = text.slice(spot!.start, spot!.end)
    return [fix('remove', [edit(spot!.start, spot!.end)], { loses })]
  }
  if (kind === 'text-after') {
    const piece = text.slice(spot!.start, spot!.end)
    return [
      fix('remove', [edit(spot!.start, spot!.end)], { loses: piece }),
      fix('comment', [edit(spot!.start, spot!.end, `<!--${piece}-->`)])
    ]
  }
  if (kind === 'lost-bar') {
    const safe = isKnown(name!, config) && !row.params.some(p => p.name === name)
    const bar = edit(spot!.start, spot!.start, '|')
    return [fix('add-bar', [bar], { safe, values: { field: name! } })]
  }
  const param = row.params.findLast(
    p => p.name === field && p.valueSpan.start <= spot!.start && spot!.end <= p.valueSpan.end
  )
  if (param) {
    const from = param.valueSpan.start
    const inValue = at.map(({ start, end }) => ({ start: start - from, end: end - from }))
    return ofValue(param.value, { ...sign, at: inValue }, config).map(found => {
      const moved = found.edits.map(e => edit(e.at.start + from, e.at.end + from, e.to))
      return { ...found, edits: moved, value: applied(param.value, found.edits) }
    })
  }
  // A comment left open outside the rows.
  if (kind !== 'unbalanced' || at.length !== 1) return []
  return loose(text, spot!)
}

/** Where a place of the changed text stood; nothing within what an edit put there. */
function origin(edits: Edit[]): (start: number, end: number) => number | undefined {
  let shift = 0
  const moved = edits
    .toSorted((a, b) => a.at.start - b.at.start)
    .map(({ at, to }) => {
      const start = at.start + shift
      shift += to.length - (at.end - at.start)
      return { start, end: start + to.length, shift }
    })
  return (start, end) => {
    let by = 0
    for (const edited of moved) {
      if (edited.start >= end) break
      if (edited.end > start || (edited.start > start && edited.end === edited.start)) {
        return undefined
      }
      by = edited.shift
    }
    return start - by
  }
}

/** A value without its markup and blanks. */
const bare = (value: string): string =>
  value.replace(/<\/?ref(?=[\s/>])[^<>\n|]*>?|<!--|-->|[[\]{}\s]/gi, '')

/** Whether every other field of the sign's row still holds its own value. */
function fields(sign: Found, before: Row, after: Row | undefined): boolean {
  const own = [sign.field, sign.near, sign.name]
  // Of a row that did not end, or held others, a value may end earlier than it seemed to.
  const open = sign.kind === 'unclosed'
  return before.params.every(({ name, value }) => {
    if (value === '' || own.includes(name)) return true
    const was = bare(value)
    return (after?.params ?? []).some(p => {
      if (p.name !== name) return false
      return open ? was.startsWith(bare(p.value)) : bare(p.value) === was
    })
  })
}

const key = ({ kind, field }: Found): string => `${kind}|${field ?? ''}`

const swallowed = (signs: Found[]): number =>
  signs.reduce((sum, s) => sum + (s.kind === 'swallowed' ? s.count! : 0), 0)

/** Whether the sign is gone, or swallows fewer, and no sign is new. */
function mends(sign: Found, before: Found[], after: Found[]): boolean {
  const counts = new Map<string, number>()
  for (const s of before) counts.set(key(s), (counts.get(key(s)) ?? 0) + 1)
  for (const s of after) counts.set(key(s), (counts.get(key(s)) ?? 0) - 1)
  const fewer = sign.kind === 'swallowed'
  if (fewer && swallowed(after) >= swallowed(before)) return false
  return [...counts].every(([of, left]) => {
    if (fewer && of === key(sign)) return true
    return of === key(sign) ? left > 0 : left >= 0
  })
}

const words = (text: string): string[] => text.match(/[\p{L}\p{N}]+/gu) ?? []

const goneToo = (lost: string, loses: string): boolean => {
  const told = new Set(words(loses))
  return words(lost).every(word => told.has(word))
}

/** The fix with all that it loses told, safe only where that is nothing to keep. */
function losing(fix: Fix, lost: string[], config: ListConfig): Fix {
  // Of two values the one kept stays, whichever of them the comparison took to be gone.
  const kept = fix.kind.startsWith('keep-') ? fix.values!.value : ''
  const told = `${fix.loses ?? ''} ${kept}`
  const more = lost.filter(piece => !goneToo(piece, told))
  const loses = [fix.loses, ...more].filter(piece => piece !== undefined).join(' ')
  const safe = fix.safe && more.every(piece => isDisplay(`x|${piece}`, config))
  return { ...fix, safe, ...(loses !== '' && { loses }) }
}

function tried(
  page: Page,
  config: ListConfig,
  sign: Found,
  signs: Found[],
  fix: Fix
): Fix | undefined {
  const after = readPage(applied(page.text, fix.edits), page.templates)
  const row = sign.row === undefined ? undefined : page.rows[sign.row]
  const spot = sign.at[0]?.start
  // The row is meant to change where the sign stands in it, not beside it.
  // A row name that runs on stands beside its row; its piece is from the call's braces.
  const named = sign.kind === 'row-name' && spot !== undefined
  const own =
    !named &&
    row !== undefined &&
    spot !== undefined &&
    row.span.start <= spot &&
    spot < row.span.end
  const { changed, fewer, outside, lost } = damage(page, after, config, {
    rows: own ? [sign.row!] : [],
    spans: named
      ? [{ start: page.text.lastIndexOf('{{', spot - 1), end: sign.at[0]!.end }]
      : sign.at
  })
  if (changed.length > 0 || fewer || outside) return undefined
  // Nor may a row written and not read be taken: in a value, a comment or a tag left open.
  const { templates } = config
  // One of two openings of a row, which is all that a doubled one is, may go.
  const spare = sign.kind === 'row-name' ? 1 : 0
  if (rowStarts(after.text, templates) < rowStarts(page.text, templates) - spare) return undefined
  const from = origin(fix.edits)
  const same = own ? after.rows.find(r => from(r.span.start, r.span.start + 1) === row.span.start) : undefined
  // A fix of anything else leaves no row without its end: that break is mended first.
  if (sign.kind !== 'unclosed' && same?.problem === 'unclosed') return undefined
  // The values that a row holding others seemed to have go back to the rows they are of.
  if (own && sign.kind !== 'swallowed') {
    if (!fields(sign, row, same)) return undefined
  }
  // What a row that was no row before holds was wrong already, unless the fix wrote it.
  const were = new Set(page.rows.map(r => r.span.start))
  const revealed = new Set(
    after.rows
      .filter(r => {
        const start = from(r.span.start, r.span.end)
        return start !== undefined && !were.has(start)
      })
      .map(r => r.index)
  )
  const left = found(after, config).filter(
    s => s.row === undefined || !revealed.has(s.row) || s.kind === 'swallowed'
  )
  return mends(sign, signs, left) ? losing(fix, lost, config) : undefined
}

/** The fixes of a sign of the page that hold when tried on all of it, best first. */
export function fixesOf(page: Page, sign: Found, config: ListConfig, safeOnly = false): Fix[] {
  const signs = found(page, config)
  // The places of another page's sign are not those of this one.
  if (!signs.some(one => sameSign(one, sign))) return []
  // Trying one costs a reading of the page, and none becomes safe by being tried.
  const proposals = proposed(page, sign, config).filter(fix => fix.safe || !safeOnly)
  return proposals.flatMap(fix => tried(page, config, sign, signs, fix) ?? [])
}

/**
 * The fixes of a sign of a value alone, where the value is not the page's: each gives the whole
 * value as mended.
 */
export function fixesOfValue(
  field: string,
  value: string,
  sign: Found,
  config: ListConfig
): Fix[] {
  const before = valueFound(field, value, config)
  // A sign of a value alone: the row is the caller's, the value is what ties them.
  if (!before.some(one => sameSign({ ...one, row: sign.row, field: sign.field }, sign))) return []
  return valueFixes(value, { ...sign, at: sign.inValue ?? sign.at }, config).flatMap(fix => {
    const next = fix.value!
    if (!mends(sign, before, valueFound(field, next, config))) return []
    if (valueProblem(next) !== null && valueProblem(value) === null) return []
    const prefix = isPhoto(field, config) ? filePrefix(config) : undefined
    const opening = /^(?:\[\[[ \t]*)?/.exec(value)![0].length
    const head = opening + (prefix?.exec(value.slice(opening))?.[0].length ?? 0)
    const lost = wordsGone(value, next, at => prefix !== undefined && at < head)
    return [{ ...losing(fix, lost, config), edits: [] }]
  })
}
