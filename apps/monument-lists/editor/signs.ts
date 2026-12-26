// The signs that the markup of a list is broken, each with its place, the piece as written and the
// fixes that mend it. A fix is offered only where, tried on the row's own text, its sign is gone,
// none is new and no other value is lost.
import type { ListConfig } from '../config/lists.ts'
import { found, valueFound, type Found } from './detect.ts'
import { applied, proposed, valueFixes, type Fix } from './fixes.ts'
import { valueProblem } from './wikitext/change.ts'
import { readPage, type Page, type Row } from './wikitext/page.ts'

export { nearField, type Doubled } from './detect.ts'
export type { Fix } from './fixes.ts'

export interface Sign extends Found {
  /** The piece as written, its blanks collapsed, cut where long. */
  text: string
  /** Best first; the safe one, of which there is at most one, is the first. */
  fixes: Fix[]
}

const longest = 60

function shown(source: string, { kind, at }: Found): string {
  const span = kind === 'duplicate-param' ? at.at(-1) : at[0]
  const piece = span ? source.slice(span.start, span.end).replace(/\s+/g, ' ') : ''
  return piece.length > longest ? `${piece.slice(0, longest)}…` : piece
}

const key = ({ kind, field }: Found): string => `${kind}|${field ?? ''}`

/** Whether the sign is gone and none has come. */
function mends(sign: Found, before: Found[], after: Found[]): boolean {
  const counts = new Map<string, number>()
  for (const s of before) counts.set(key(s), (counts.get(key(s)) ?? 0) + 1)
  for (const s of after) counts.set(key(s), (counts.get(key(s)) ?? 0) - 1)
  return (
    (counts.get(key(sign)) ?? 0) > 0 &&
    // A header is of the page, not of the row's text.
    [...counts].every(([of, left]) => left >= 0 || of.startsWith('no-header|'))
  )
}

/** Whether every value but those of the sign's own fields is still there. */
function keeps(sign: Found, before: Row[], after: Row[]): boolean {
  // Of a row that does not end, or holds others, the values are not yet what they will be.
  if (sign.kind === 'unclosed' || sign.kind === 'swallowed') return true
  const own = [sign.field, sign.near, sign.name]
  const values = (rows: Row[]): string[] =>
    rows.flatMap(row =>
      row.params.filter(p => !own.includes(p.name)).map(p => JSON.stringify([p.name, p.value]))
    )
  const left = values(after)
  return values(before).every(value => {
    const at = left.indexOf(value)
    if (at >= 0) left.splice(at, 1)
    return at >= 0
  })
}

/** The row's text, with what follows it on its line and whatever the fix changes. */
function around(page: Page, sign: Found, { edits }: Fix): { start: number; end: number } {
  const { text, rows } = page
  const span = sign.row === undefined ? { start: 0, end: text.length } : rows[sign.row]!.span
  const line = text.indexOf('\n', span.end)
  // A row that ends at a line's start was closed by the next one.
  const rest = text[span.end - 1] === '\n' ? span.end : line < 0 ? text.length : line
  return {
    start: Math.min(span.start, ...edits.map(e => e.at.start)),
    end: Math.max(rest, ...edits.map(e => e.at.end))
  }
}

function tried(page: Page, config: ListConfig, sign: Found, fix: Fix): boolean {
  const { start, end } = around(page, sign, fix)
  const text = page.text.slice(start, end)
  const moved = fix.edits.map(({ at, to }) => ({
    at: { start: at.start - start, end: at.end - start },
    to
  }))
  const before = readPage(text, page.templates)
  const after = readPage(applied(text, moved), page.templates)
  return (
    mends(sign, found(before, config), found(after, config)) &&
    keeps(sign, before.rows, after.rows)
  )
}

const byPage = new WeakMap<ListConfig, WeakMap<Page, Sign[]>>()

export function signsOf(page: Page, config: ListConfig): Sign[] {
  let pages = byPage.get(config)
  if (!pages) byPage.set(config, (pages = new WeakMap()))
  let signs = pages.get(page)
  if (!signs) {
    signs = found(page, config).map(sign => ({
      ...sign,
      ...(sign.inValue && { inValue: sign.inValue }),
      text: shown(page.text, sign),
      fixes: proposed(page, sign, config).filter(fix => tried(page, config, sign, fix))
    }))
    pages.set(page, signs)
  }
  return signs
}

// By what was found, which is kept between the keystrokes.
const ofValue = new WeakMap<Found[], Sign[]>()

/** The signs of a value alone, their places in it. */
export function valueSigns(field: string, value: string, config: ListConfig): Sign[] {
  const signs = valueFound(field, value, config)
  let made = ofValue.get(signs)
  if (!made) ofValue.set(signs, (made = signs.map(sign => alone(field, value, config, sign))))
  return made
}

function alone(field: string, value: string, config: ListConfig, sign: Found): Sign {
  const fixes = valueFixes(value, sign, config).filter(
    fix =>
      mends(sign, valueFound(field, value, config), valueFound(field, fix.value!, config)) &&
      (valueProblem(fix.value!) === null || valueProblem(value) !== null)
  )
  return {
    ...sign,
    at: [],
    text: sign.kind === 'unknown-field' ? field : shown(value, sign),
    fixes: fixes.map(fix => ({ ...fix, edits: [] }))
  }
}
