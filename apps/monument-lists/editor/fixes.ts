// The changes of a page's text that would mend a sign: the safe one, where one answer is surely
// right and nothing else goes, and the choices that are the person's.
import type { ListConfig } from '../config/lists.ts'
import { isDisplay, isKnown, isPhoto, type Found } from './detect.ts'
import type { Page, Param, Row, Span } from './wikitext/page.ts'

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
const literal = ['id', 'photo', 'commonscat', 'lat', 'lon', 'number']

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
  const named = config.fields
    .map(f => f.name)
    .filter(name => stray.slice(1).trimStart().startsWith(`${name} `))
    .sort((a, b) => b.length - a.length)[0]
  if (named !== undefined) {
    const place = start + stray.indexOf(named) + named.length
    found.push(fix('add-equals', [edit(place, place, '=')], { values: { field: named } }))
  }
  if (before && !photo) {
    const kind = config.fields.find(f => f.name === before.name)?.kind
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

/** Where a link or a template that was left open would most likely end. */
function closing(text: string, from: number): number {
  const line = /[^\n]*/y
  line.lastIndex = from
  let rest = line.exec(text)![0]
  const end = rest.indexOf('}}')
  if (end >= 0) rest = rest.slice(0, end)
  const stop = rest.includes('|') ? -1 : rest.search(/[,;]/)
  return from + (stop >= 0 ? stop : rest.trimEnd().length)
}

/** The fixes of an opening or a closing that pairs with nothing; `end` closes what holds it. */
function loose(text: string, { start, end }: Span, close: number): Fix[] {
  const piece = text.slice(start, end)
  if (piece === ']]' || /^<\//.test(piece)) {
    return [fix('remove', [edit(start, end)], { loses: piece })]
  }
  const ending = piece === '[[' ? ']]' : piece === '{{' ? '}}' : piece === '<!--' ? '-->' : '</ref>'
  const open = [fix('unopen', [edit(start, end)], { values: { text: piece } })]
  return [fix('close', [edit(close, close, ending)], { values: { text: ending } }), ...open]
}

function unclosed(text: string, row: Row, { at }: Found): Fix[] {
  const [spot] = at
  if (spot!.start === row.span.start) {
    const end = beforeBlanks(text, row.span.end)
    const to = row.layout === 'lines' ? '\n}}' : '}}'
    return [fix('close', [edit(end, end, to)], { values: { text: '}}' } })]
  }
  return loose(text, spot!, closing(text, spot!.end))
}

/** Of the value's own pieces: `close` is where what it holds is closed. */
function ofValue(value: string, sign: Found, config: ListConfig): Fix[] {
  const { kind, at } = sign
  if (kind === 'unbalanced') {
    if (at.length !== 1) return []
    const piece = value.slice(at[0]!.start, at[0]!.end)
    const close = piece === '[[' ? closing(value, at[0]!.end) : value.length
    return loose(value, at[0]!, close)
  }
  if (kind !== 'photo-form' || at.length === 0) return []
  const pieces = at.map(({ start, end }) => value.slice(start, end))
  if (pieces.some(piece => /^\[?https?:/i.test(piece))) return []
  const options = pieces.find(piece => piece.startsWith('|') || piece.startsWith('{{!}}'))
  const shown = options === undefined || isDisplay(options.replaceAll('{{!}}', '|'), config)
  const more = { safe: shown, ...(!shown && { loses: options }) }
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

/** The changes that may mend a sign of a page, not yet tried. */
export function proposed(page: Page, sign: Found, config: ListConfig): Fix[] {
  const row = sign.row === undefined ? undefined : page.rows[sign.row]
  const { kind, at, field, name } = sign
  const { text } = page
  if (kind === 'swallowed') {
    const [tag] = at
    if (!tag || !text.startsWith('<', tag.start)) return []
    return loose(text, tag, closing(text, tag.end))
  }
  if (!row) return []
  if (kind === 'unclosed') return unclosed(text, row, sign)
  if (kind === 'positional') return positional(page, row, sign, config)
  if (kind === 'duplicate-param') return duplicate(page, row, sign)
  if (kind === 'unknown-field') return misspelt(page, row, sign)
  const [spot] = at
  if (kind === 'stray-close' || kind === 'row-name') {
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
  return loose(text, spot!, closing(text, spot!.end))
}
