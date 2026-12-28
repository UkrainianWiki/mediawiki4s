// Changing a list page: every change becomes a replacement of a span of the text as read, and the
// new text is read again to see that it holds exactly what was asked. Nothing else is touched.
import {
  opaqueTags,
  readPage,
  templateNames,
  valueOf,
  writtenName,
  type Page,
  type Param,
  type Row,
  type Span,
  type Templates
} from './page.ts'

export type Source = { kind: 'person' } | { kind: 'data'; name: string; record?: string }

/** A place in a table: after the row, first in it ('start'), or at its end (null). */
export type Place = number | 'start' | null

/** Rows and tables are told by their index in the page as read. */
export type Change =
  | { kind: 'set'; row: number; field: string; from: string; to: string; source: Source }
  | { kind: 'add'; after: Place; table: number; values: [string, string][]; source: Source }
  | { kind: 'delete'; row: number; source: Source }
  | { kind: 'move'; row: number; after: Place; table: number; source: Source }

/** The name new rows are written with on a page without rows, and the order of fields. */
export interface Layout {
  rowTemplate: string
  order: string[]
}

export type ValueProblem = 'brackets' | 'pipe' | 'heading' | 'template'

/** A refusal of the changes, with the change at fault where one is. */
export class ChangeError extends Error {
  readonly reason: 'value' | 'stale' | 'wikitext' | 'name' | 'place' | 'held'
  readonly change?: Change
  /** Where the rows start that the change would drop or carry off, of the reason 'held'. */
  readonly held?: number[]

  constructor(
    reason: ChangeError['reason'],
    message: string,
    change?: Change,
    held?: number[]
  ) {
    super(message)
    this.name = 'ChangeError'
    this.reason = reason
    this.change = change
    this.held = held
  }
}

type Add = Extract<Change, { kind: 'add' }>
type Move = Extract<Change, { kind: 'move' }>

interface Replacement extends Span {
  text: string
}

/** How a parameter is written: what leads to its name, and the blanks around its `=`. */
interface Spacing {
  lead: string
  before: string
  after: string
}

/** How a row is written. */
interface Form {
  layout: Row['layout']
  spacing: (field: string) => Spacing
  /** What stands before the closing `}}`. */
  close: string
}

/** A row that the new text must hold. */
interface Expected {
  /** Its index in the page as read; a new row has none. */
  index?: number
  text: string
  params: [string, string][]
  table: number
  problem?: Row['problem']
  /** The change that touched it. */
  change?: Change
}

interface Placed extends Expected {
  start: number
}

/** A replacement and the row it writes, `offset` characters into its text. */
interface Edit extends Replacement {
  row?: Placed
}

/** A row as it is to be written, with the parameters it must then be read with. */
interface Rewritten {
  text: string
  params: [string, string][]
}

/** The value a field is to get, and the change that says so. */
interface Setting {
  value: string
  change: Change
}

/** Where rows may be written after a row or a header. */
interface Spot {
  at: number
  /** The line end goes after the row, not before it. */
  ownLine: boolean
}

const plainName = /^[^|={}[\]<>\r\n]+$/
const comment = /<!--[\s\S]*?(?:-->|$)/g
const blanks = ' \t\r\n'
const tagNames = opaqueTags.join('|')
// A comment, or an opaque tag that closes itself or is closed.
const wholeElement = new RegExp(
  `<!--[\\s\\S]*?-->|<(${tagNames})(?=[\\s/>])(?:[^>]*/>|[^>]*>[\\s\\S]*?</\\1\\s*>)`,
  'gi'
)
const halfElement = new RegExp(`<!--|</?(?:${tagNames})(?=[\\s/>]|$)`, 'i')
const probeName = 'Probe of a value'

/**
 * What keeps a value from standing in a parameter. The blanks and line ends around it do not
 * count, since they are never written.
 * - 'brackets': brackets, comments or tags that are not closed, or a `}` at its end that would
 *   join the closing braces of the row;
 * - 'pipe': a `|` outside links and templates;
 * - 'heading': a line, the first included, that starts with `=` and would be read as a heading;
 * - 'template': a row or header template of `templates`.
 */
export function valueProblem(value: string, templates?: Templates): ValueProblem | null {
  const written = trimmed(value)
  if (halfElement.test(written.replace(wholeElement, ''))) return 'brackets'
  const probes = { row: [probeName], header: [] }
  // The value on lines of its own, with a parameter after it.
  const before = `{{${probeName}|a=\n`
  const probe = `${before}${written}\n|b=}}`
  const read = readPage(probe, probes)
  if (read.headingLines.some(start => start >= before.length)) return 'heading'
  const row = read.rows[0]!
  if (row.problem === 'unclosed' || row.span.end !== probe.length) return 'brackets'
  const names = row.params.map(param => param.name)
  if (row.problem || names.join('|') !== 'a|b' || row.params[0]!.value !== written) return 'pipe'
  // The value right before the braces that close the row.
  const last = `{{${probeName}|a=${written}}}`
  const closed = readPage(last, probes).rows[0]!
  if (closed.problem === 'unclosed' || closed.span.end !== last.length) return 'brackets'
  if (templates === undefined) return null
  const held = readPage(written, templates)
  const holdsOne = held.rows.length > 0 || held.tables.some(table => table.header !== undefined)
  return holdsOne ? 'template' : null
}

/** Without the blanks and line ends that MediaWiki trims from the edges of a value. */
export function trimmed(value: string): string {
  let start = 0
  let end = value.length
  while (start < end && blanks.includes(value[start]!)) start += 1
  while (end > start && blanks.includes(value[end - 1]!)) end -= 1
  return value.slice(start, end)
}

/** The text of the page with the changes, all of which speak of the rows as read. */
export function applyChanges(page: Page, changes: Change[], layout: Layout): string {
  const sets = new Map<number, Map<string, Setting>>()
  const deleted = new Set<number>()
  const moves = new Map<number, Move>()
  for (const change of changes) {
    if (change.kind === 'add') continue
    const row = changeableRow(page, change)
    if (change.kind === 'delete') deleted.add(row.index)
    else if (change.kind === 'move') moves.set(row.index, change)
    else {
      const value = checkSet(page, row, change)
      const fields = sets.get(row.index) ?? new Map<string, Setting>()
      sets.set(row.index, fields.set(change.field, { value, change }))
    }
  }

  for (const move of staying(page, changes, moves, deleted)) moves.delete(move.row)

  const eol = page.text.includes('\r\n') ? '\r\n' : '\n'
  const edits: Edit[] = []
  const kept: { row: Row; expected: Expected }[] = []
  const rewritten: Rewritten[] = []
  for (const row of page.rows) {
    const { replacements, params } = setValues(page, row, sets.get(row.index), layout, eol)
    const next = { text: rewrite(page.text, row.span, replacements), params }
    rewritten.push(next)
    if (deleted.has(row.index) || moves.has(row.index)) {
      edits.push({ ...removal(page.text, row.span, !deleted.has(row.index)), text: '' })
    } else {
      edits.push(...replacements)
      const change = [...(sets.get(row.index)?.values() ?? [])].at(-1)?.change
      const table = tableOf(page, row.index)
      const { index, problem } = row
      kept.push({ row, expected: { ...next, index, table, problem, change } })
    }
  }

  const nameBy = (change: Add, at: number): string | undefined =>
    nameNear(page, changes, moves, deleted, change, at)
  const usedSpots = new Set<number>()
  for (const change of changes) {
    if (change.kind !== 'add' && change.kind !== 'move') continue
    // Of the moves of a row the last counts, and none of a deleted one or of one that stays.
    if (change.kind === 'move' && (moves.get(change.row) !== change || deleted.has(change.row))) {
      continue
    }
    const { spot, anchor } = spotOf(page, change)
    const written =
      change.kind === 'add'
        ? newRow(page, change, anchor, nameBy(change, spot.at) ?? layout.rowTemplate, eol)
        : { ...rewritten[change.row]!, index: change.row }
    // At the very end of a text whose last line goes, no line end is left to add.
    const onGoneLine =
      anchor !== undefined && (deleted.has(anchor.index) || moves.has(anchor.index)) &&
      !spot.ownLine && spot.at === page.text.length && standsAlone(page.text, anchor.span) &&
      !usedSpots.has(spot.at)
    usedSpots.add(spot.at)
    const moved = change.kind === 'move' ? page.rows[change.row]!.span : undefined
    // The indentation goes with a row, to where it starts a line.
    const starts = !spot.ownLine || spot.at === 0 || page.text[spot.at - 1] === '\n'
    const indent = moved && starts ? indentOf(page.text, moved) : ''
    edits.push(insertion(spot, written, change, eol, onGoneLine, indent))
  }

  // An insertion goes before a removal that starts where it stands; equal ones keep their order.
  edits.sort((a, b) => a.start - b.start || a.end - b.end)
  const text = replace(page.text, edits)
  verify(page, text, edits, kept)
  return text
}

/**
 * The moves of a row to where it stands, which leave its text alone. One is made all the same when
 * a row that is put at the same place has to stand on the other side of it.
 */
function staying(
  page: Page,
  changes: Change[],
  moves: Map<number, Move>,
  deleted: Set<number>
): Move[] {
  const counts = (change: Change): change is Add | Move =>
    change.kind === 'add' ||
    (change.kind === 'move' && moves.get(change.row) === change && !deleted.has(change.row))
  /** The row a place comes after, 'start' when that is none. */
  const gap = ({ after, table }: Add | Move): number | 'start' =>
    after ?? page.tables[table]?.rows.at(-1) ?? 'start'
  const found: Move[] = []
  changes.forEach((move, at) => {
    if (!counts(move) || move.kind !== 'move' || move.table !== tableOf(page, move.row)) return
    const rows = page.tables[move.table]!.rows
    const destination = gap(move)
    const behind = destination === move.row
    if (!behind && destination !== (rows[rows.indexOf(move.row) - 1] ?? 'start')) return
    // Rows put behind it must come after it, those put before it before it.
    const others = behind ? changes.slice(0, at) : changes.slice(at + 1)
    const between = others.some(
      other => counts(other) && other.table === move.table && gap(other) === destination
    )
    if (!between) found.push(move)
  })
  return found
}

/**
 * The rows that stand inside a row and are none of the page's to change: in a value, a comment or a
 * tag that no end closes where it was meant to.
 */
export interface Lock {
  at: number[]
  /** The fields that may not be set; none where the whole row may not be changed. */
  fields?: ReadonlySet<string>
}

const rowOpening = /\{\{(?!\{)((?:<!--[\s\S]*?-->|[^|{}[\]<>])*)/g
const startsOfPage = new WeakMap<Page, number[]>()

/** Where the rows start that are written in a text, read as rows or not. */
function written(page: Page): number[] {
  let starts = startsOfPage.get(page)
  if (!starts) {
    const templateOf = templateNames(page.templates)
    starts = [...page.text.matchAll(rowOpening)].flatMap(({ index, 1: name }) =>
      templateOf(name!) === 'row' ? [index] : []
    )
    startsOfPage.set(page, starts)
  }
  return starts
}

export function lockOf(page: Page, row: Row): Lock | undefined {
  const { start, end } = row.span
  const all = written(page)
  let low = 0
  let high = all.length
  while (low < high) {
    const middle = (low + high) >> 1
    if (all[middle]! <= start) low = middle + 1
    else high = middle
  }
  const at: number[] = []
  for (let i = low; i < all.length && all[i]! < end; i += 1) at.push(all[i]!)
  if (at.length === 0) return undefined
  const hidden = [...page.text.slice(start, end).matchAll(comment)].map(found => ({
    start: start + found.index,
    end: start + found.index + found[0].length
  }))
  const within = (place: number, spans: Span[]): boolean =>
    spans.some(span => span.start <= place && place < span.end)
  // Rows in comments were put away: only the value that holds them is theirs.
  if (!at.every(place => within(place, hidden))) return { at }
  const holding = row.params.filter(param => at.some(place => within(place, [param.valueSpan])))
  return { at, fields: new Set(holding.map(param => param.name)) }
}

/** Refuses a change that would drop rows held inside the row, or carry them off. */
function keepsHeld(page: Page, row: Row, change: Exclude<Change, Add>): void {
  const lock = lockOf(page, row)
  if (!lock) return
  if (change.kind === 'set' && lock.fields && !lock.fields.has(change.field)) return
  // A value set to what it was drops nothing.
  if (change.kind === 'set' && trimmed(change.to) === valueOf(row, change.field)) return
  const found = `Row ${row.index} holds ${lock.at.length} more rows inside: it can only be changed as wikitext`
  throw new ChangeError('held', found, change, lock.at)
}

function changeableRow(page: Page, change: Exclude<Change, Add>): Row {
  const row = page.rows[change.row]
  if (row === undefined) {
    throw new ChangeError('place', `The page has no row ${change.row}`, change)
  }
  if (row.problem) refuse(`Row ${row.index} has a problem (${row.problem})`, change)
  if (page.rows.some(other => other !== row && (holds(other, row) || holds(row, other)))) {
    refuse(`Row ${row.index} stands in a row or holds one`, change)
  }
  // Rows written inside and read as no row.
  keepsHeld(page, row, change)
  return row
}

function holds(outer: Row, inner: Row): boolean {
  return outer.span.start <= inner.span.start && inner.span.end <= outer.span.end
}

function refuse(found: string, change?: Change): never {
  throw new ChangeError('wikitext', `${found}: it can only be changed as wikitext`, change)
}

/** The value to write, once the change is found to be sound. */
function checkSet(page: Page, row: Row, change: Extract<Change, { kind: 'set' }>): string {
  if (valueOf(row, change.field) !== change.from) {
    const message = `Row ${row.index}: ${change.field} has changed since it was read`
    throw new ChangeError('stale', message, change)
  }
  checkName(change.field, change)
  const value = trimmed(change.to)
  if (value !== change.from) checkValue(page, change.field, value, change)
  return value
}

function checkName(field: string, change: Change): void {
  if (!plainName.test(field) || field !== field.trim()) {
    throw new ChangeError('name', `Not a field name: ${JSON.stringify(field)}`, change)
  }
}

const problemTexts: Record<ValueProblem, string> = {
  brackets: 'has unclosed brackets or tags',
  pipe: 'has a pipe outside a link or a template',
  heading: 'has a line that starts with =, which would be read as a heading',
  template: 'holds a row or a header of a list'
}

function checkValue(page: Page, field: string, value: string, change: Change): void {
  const problem = valueProblem(value, page.templates)
  if (problem !== null) {
    throw new ChangeError('value', `The value of ${field} ${problemTexts[problem]}`, change)
  }
}

/**
 * The replacements that set the values in a row, those that stand there and then the new ones,
 * with the parameters the row then has.
 */
function setValues(
  page: Page,
  row: Row,
  settings: Map<string, Setting> = new Map(),
  layout: Layout,
  eol: string
): { replacements: Replacement[]; params: [string, string][] } {
  const replacements: Replacement[] = []
  const params: [string, string][] = row.params.map(param => [param.name, param.value])
  const added: [string, string][] = []
  for (const [field, { value }] of settings) {
    if (value === valueOf(row, field)) continue
    const at = row.params.findLastIndex(param => param.name === field)
    if (at < 0) {
      added.push([field, value])
      continue
    }
    const { valueSpan } = row.params[at]!
    // A value put where none stood gets the blank after `=` that its neighbours have.
    const bare = valueSpan.start === valueSpan.end && !blanks.includes(page.text[valueSpan.start - 1]!)
    const lead = bare ? spacingOf(page.text, row, at).after : ''
    replacements.push({ ...valueSpan, text: lead + value })
    params[at] = [field, value]
  }
  if (!added.length) return { replacements, params }
  const places = placed(row, added, layout.order)
  // From the last, so that those before keep their index.
  places.toReversed().forEach(({ after, name, value }) => params.splice(after + 1, 0, [name, value]))
  replacements.push(...newParams(page, row, places, eol))
  return { replacements, params }
}

/** A new parameter and the one of the row it follows, -1 for before the first. */
interface Slot {
  after: number
  name: string
  value: string
}

/** New parameters, each written where it stands in the row. */
function newParams(page: Page, row: Row, places: Slot[], eol: string): Replacement[] {
  if (!row.params.length) {
    const form = formNear(page, row, eol)
    let end = row.span.end - 2
    const close = end
    while (blanks.includes(page.text[end - 1]!)) end -= 1
    const written = places.map(({ name, value }) => parameter(form.spacing(name), name, value))
    return [{ start: end, end: close, text: written.join('') + form.close }]
  }
  return places.map(({ after, name, value }) => {
    const model = spacingOf(page.text, row, Math.max(after, 0))
    // Before the first parameter is where its lead starts.
    const first = row.params[0]!.nameSpan.start
    const at = after < 0 ? leadStart(page.text, first) : row.params[after]!.valueSpan.end
    return { start: at, end: at, text: parameter(inLayout(model, row.layout, eol), name, value) }
  })
}

/** Each new field with its place by the order of fields. */
function placed(row: Row, added: [string, string][], order: string[]): Slot[] {
  const list = row.params.map((param, index) => ({ name: param.name, value: '', index }))
  for (const [name, value] of added) {
    const rank = order.indexOf(name)
    const ranks = list.map(item => order.indexOf(item.name))
    let at = list.length
    if (rank >= 0) {
      const lower = ranks.findLastIndex(other => other >= 0 && other < rank)
      const higher = ranks.findIndex(other => other > rank)
      if (lower >= 0) at = lower + 1
      else if (higher >= 0) at = higher
    }
    list.splice(at, 0, { name, value, index: -1 })
  }
  let after = -1
  return list.flatMap(({ name, value, index }) => {
    if (index < 0) return [{ after, name, value }]
    after = index
    return []
  })
}

function parameter({ lead, before, after }: Spacing, name: string, value: string): string {
  return `${lead}${name}${before}=${value === '' ? '' : after}${value}`
}

/** Where the blanks, the `|` and the comments before a name start. */
function leadStart(text: string, name: number): number {
  let at = pipeBefore(text, name)
  while (blanks.includes(text[at - 1]!)) at -= 1
  return at
}

/** The `|` of the part that a name stands in, past the comments between them. */
function pipeBefore(text: string, name: number): number {
  let at = name - 1
  while (text[at] !== '|') {
    at = text.endsWith('-->', at + 1) ? text.lastIndexOf('<!--', at) - 1 : at - 1
  }
  return at
}

function spacingOf(text: string, row: Row, index: number): Spacing {
  const name = row.params[index]!.nameSpan.start
  let end = pipeBefore(text, name) + 1
  while (blanks.includes(text[end]!)) end += 1
  const lead = text.slice(leadStart(text, name), end)
  const [before, after] = aroundEquals(text, row.params[index]!)
  const filled = row.params.find(param => param.value !== '')
  return {
    // The blanks that end the line before belong to what stands there.
    lead: lead.replace(/^[ \t]+(?=\r?\n)/, ''),
    before,
    after: row.params[index]!.value !== '' ? after : filled ? aroundEquals(text, filled)[1] : before
  }
}

/** The blanks before and after `=`, none where a line ends there. */
function aroundEquals(text: string, { nameSpan, valueSpan }: Param): [string, string] {
  const between = text.slice(nameSpan.end, valueSpan.start).replace(comment, '')
  const [before, after] = between.split('=').map(part => (part.includes('\n') ? '' : part))
  return [before ?? '', after ?? '']
}

function inLayout(spacing: Spacing, layout: Row['layout'], eol: string): Spacing {
  if (layout === 'inline' || spacing.lead.includes('\n')) return spacing
  return { ...spacing, lead: eol + spacing.lead.trimStart() }
}

/** The form of the row itself, else of the nearest row of its table that has parameters. */
function formNear(page: Page, row: Row | undefined, eol: string): Form {
  const table = row === undefined ? [] : page.tables[tableOf(page, row.index)]!.rows
  const nearest = table
    .map(index => page.rows[index]!)
    .filter(other => other.params.length && other.problem !== 'unclosed')
    .sort((a, b) => Math.abs(a.index - row!.index) - Math.abs(b.index - row!.index))[0]
  if (nearest === undefined) {
    const spacing = { lead: `${eol}| `, before: ' ', after: ' ' }
    return { layout: 'lines', spacing: () => spacing, close: eol }
  }
  let end = nearest.span.end - 2
  while (blanks.includes(page.text[end - 1]!)) end -= 1
  const tail = page.text.slice(end, nearest.span.end - 2)
  const closeOnLine = nearest.params.at(-1)!.value === '' ? '' : tail
  return {
    layout: nearest.layout,
    spacing: field => {
      const same = nearest.params.findLastIndex(param => param.name === field)
      const at = same < 0 ? nearest.params.length - 1 : same
      return inLayout(spacingOf(page.text, nearest, at), nearest.layout, eol)
    },
    close: tail.includes('\n') ? eol : closeOnLine
  }
}

function newRow(
  page: Page,
  change: Add,
  anchor: Row | undefined,
  name: string,
  eol: string
): Rewritten {
  const names = new Set<string>()
  const values = change.values.map(([name, given]): [string, string] => {
    const value = trimmed(given)
    checkName(name, change)
    checkValue(page, name, value, change)
    if (names.has(name)) throw new ChangeError('name', `A new row names ${name} twice`, change)
    names.add(name)
    return [name, value]
  })
  const form = formNear(page, anchor, eol)
  const written = values.map(([name, value]) => parameter(form.spacing(name), name, value))
  return {
    text: `{{${name}${written.join('')}${form.close}}}`,
    params: values
  }
}

/**
 * The name that the row before the new one is written with, else the first one after it, in the
 * order that the rows will have: a list may use any of its templates' names, and a new row is to
 * look like its neighbours. Where no row is left, one that goes gives its name.
 */
function nameNear(
  page: Page,
  changes: Change[],
  moves: Map<number, Move>,
  deleted: Set<number>,
  add: Add,
  at: number
): string | undefined {
  const templateOf = templateNames(page.templates)
  const own = changes.indexOf(add)
  const placed = page.rows.map(row => {
    const move = deleted.has(row.index) ? undefined : moves.get(row.index)
    if (!move) return { row, start: row.span.start, isBefore: row.span.start < at }
    // Rows put at one place are written in the order of the changes.
    const { at: start } = spotOf(page, move).spot
    return { row, start, isBefore: start < at || (start === at && changes.indexOf(move) < own) }
  })
  // The sort keeps the order of equals: what is put before a row that stays comes first.
  const rank = ({ row }: { row: Row }): number =>
    moves.has(row.index) ? changes.indexOf(moves.get(row.index)!) : changes.length
  placed.sort((a, b) => a.start - b.start || rank(a) - rank(b))
  const nameIn = (rows: typeof placed): string | undefined => {
    const names = (side: typeof placed): string[] =>
      side.map(({ row }) => writtenName(page.text, row)).filter(name => templateOf(name) === 'row')
    return (
      names(rows.filter(one => one.isBefore)).at(-1) ?? names(rows.filter(one => !one.isBefore))[0]
    )
  }
  return nameIn(placed.filter(({ row }) => !deleted.has(row.index))) ?? nameIn(placed)
}

/** The text of the row with the replacements in it, which are told by their place in the page. */
function rewrite(text: string, { start, end }: Span, replacements: Replacement[]): string {
  const local = replacements
    .map(r => ({ start: r.start - start, end: r.end - start, text: r.text }))
    .sort((a, b) => a.start - b.start || a.end - b.end)
  return replace(text.slice(start, end), local)
}

/** The text with the replacements, which are in order and do not overlap. */
function replace(text: string, replacements: Replacement[]): string {
  const parts: string[] = []
  let at = 0
  for (const replacement of replacements) {
    parts.push(text.slice(at, replacement.start), replacement.text)
    at = replacement.end
  }
  parts.push(text.slice(at))
  return parts.join('')
}

function lineEnd(text: string, at: number): number {
  const end = text.indexOf('\n', at)
  return end < 0 ? text.length : end
}

function lineStart(text: string, at: number): number {
  return text.lastIndexOf('\n', at - 1) + 1
}

function standsAlone(text: string, { start, end }: Span): boolean {
  return (
    /^[ \t]*$/.test(text.slice(lineStart(text, start), start)) &&
    /^[ \t\r]*$/.test(text.slice(end, lineEnd(text, end)))
  )
}

/** What stands before a row on its line, when that is blanks alone. */
function indentOf(text: string, { start }: Span): string {
  const before = text.slice(lineStart(text, start), start)
  return /^[ \t]*$/.test(before) ? before : ''
}

/** A row that stands alone on its lines goes with them; a moved one takes its indentation. */
function removal(text: string, span: Span, moved: boolean): Span {
  if (!standsAlone(text, span)) {
    return moved ? { start: span.start - indentOf(text, span).length, end: span.end } : span
  }
  return { start: lineStart(text, span.start), end: Math.min(lineEnd(text, span.end) + 1, text.length) }
}

function spotAfterRow(text: string, { start, end }: Span): Spot {
  const newline = lineEnd(text, end)
  if (standsAlone(text, { start, end }) && newline < text.length) {
    return { at: newline + 1, ownLine: true }
  }
  // Only blanks and comments after the row stay with it.
  const rest = text.slice(end, newline)
  if (/^(?:[ \t\r]|<!--(?:(?!-->).)*-->)*$/.test(rest)) {
    return { at: rest.endsWith('\r') ? newline - 1 : newline, ownLine: false }
  }
  return { at: end, ownLine: false }
}

/** Before a row: on a line of its own, above the row's own where that starts with it. */
function spotBeforeRow(text: string, { start }: Span): Spot {
  const line = lineStart(text, start)
  return { at: /^[ \t]*$/.test(text.slice(line, start)) ? line : start, ownLine: true }
}

/** Where a row of an `add` or a `move` goes, and the row it stands by there. */
function spotOf(page: Page, change: Add | Move): { spot: Spot; anchor?: Row } {
  const table = page.tables[change.table]
  if (table === undefined) {
    throw new ChangeError('place', `The page has no table ${change.table}`, change)
  }
  const { after } = change
  if (typeof after === 'number' && !table.rows.includes(after)) {
    const message = `Row ${after} is not in table ${change.table}`
    throw new ChangeError('place', message, change)
  }
  const index = after === 'start' ? table.rows[0] : (after ?? table.rows.at(-1))
  const anchor = index === undefined ? undefined : page.rows[index]!
  // What is put before a row does not join it, closed or not.
  if (after !== 'start' && anchor?.problem === 'unclosed') {
    refuse(`Row ${anchor.index} is not closed`, change)
  }
  if (anchor !== undefined && page.rows.some(other => other !== anchor && holds(other, anchor))) {
    refuse(`Row ${anchor.index} stands in a row`, change)
  }
  // A table without rows has a header.
  const spot =
    anchor === undefined
      ? { at: table.header!.end, ownLine: false }
      : after === 'start'
        ? spotBeforeRow(page.text, anchor.span)
        : spotAfterRow(page.text, anchor.span)
  const around = page.rows.find(
    row => row.problem === 'unclosed' && row.span.start < spot.at && spot.at <= row.span.end
  )
  if (around !== undefined) refuse(`Row ${around.index} is not closed`, change)
  return { spot, anchor }
}

/** Whether applyChanges would put a row at this place. */
export function takesAt(page: Page, table: number, after: Place): boolean {
  try {
    spotOf(page, { kind: 'add', table, after, values: [], source: { kind: 'person' } })
    return true
  } catch (error) {
    if (error instanceof ChangeError) return false
    throw error
  }
}

function insertion(
  { at, ownLine }: Spot,
  { index, text, params }: Rewritten & { index?: number },
  change: Add | Move,
  eol: string,
  onGoneLine: boolean,
  indent: string
): Edit {
  const before = (ownLine || onGoneLine ? '' : eol) + indent
  return {
    start: at,
    end: at,
    text: before + text + (ownLine ? eol : ''),
    row: { start: before.length, index, text, params, table: change.table, change }
  }
}

function tableOf(page: Page, row: number): number {
  return page.tables.findIndex(table => table.rows.includes(row))
}

/** Reads the new text and throws unless it holds exactly the rows and tables that were meant. */
function verify(
  page: Page,
  text: string,
  edits: Edit[],
  kept: { row: Row; expected: Expected }[]
): void {
  const expected: Placed[] = []
  let shift = 0
  let next = 0
  // Rows in text order, so the shift of the edits before each is summed once.
  for (const { row, expected: wanted } of kept) {
    for (; next < edits.length && edits[next]!.end <= row.span.start; next += 1) {
      shift += edits[next]!.text.length - (edits[next]!.end - edits[next]!.start)
    }
    expected.push({ ...wanted, start: row.span.start + shift })
  }
  shift = 0
  for (const edit of edits) {
    if (edit.row) expected.push({ ...edit.row, start: edit.start + shift + edit.row.start })
    shift += edit.text.length - (edit.end - edit.start)
  }
  expected.sort((a, b) => a.start - b.start)

  const read = readPage(text, page.templates)
  const differs = expected.findIndex((meant, i) => !isAsMeant(text, read.rows[i], meant))
  if (differs >= 0) {
    const { index, change } = expected[differs]!
    const name = index === undefined ? 'The new row' : `Row ${index}`
    refuse(`${name} would not be read back as made`, change)
  }
  const meant = page.tables
    .map((table, index) => ({
      heading: table.heading,
      header: table.header && page.text.slice(table.header.start, table.header.end),
      rows: expected.filter(row => row.table === index).length
    }))
    .filter(table => table.header !== undefined || table.rows > 0)
  const found = read.tables.map(table => ({
    heading: table.heading,
    header: table.header && text.slice(table.header.start, table.header.end),
    rows: table.rows.length
  }))
  if (read.rows.length !== expected.length || JSON.stringify(meant) !== JSON.stringify(found)) {
    refuse('The changes would not be read back as made')
  }
}

function isAsMeant(text: string, row: Row | undefined, meant: Placed): boolean {
  if (row === undefined || row.span.start !== meant.start || row.problem !== meant.problem) return false
  const written = text.slice(row.span.start, row.span.end)
  // An unclosed row runs to the next one, so what follows it may join its last value.
  if (meant.problem === 'unclosed') {
    return written.startsWith(meant.text) || meant.text.startsWith(written)
  }
  return (
    written === meant.text &&
    JSON.stringify(row.params.map(param => [param.name, param.value])) === JSON.stringify(meant.params)
  )
}
