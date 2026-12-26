// Changing a list page: every change becomes a replacement of a span of the text as read, and the
// new text is read again to see that it holds exactly what was asked. Nothing else is touched.
import { opaqueTags, readPage, valueOf, type Page, type Param, type Row, type Span } from './page.ts'

export type Source = { kind: 'person' } | { kind: 'data'; name: string; record?: string }

/** Rows and tables are told by their index in the page as read. */
export type Change =
  | { kind: 'set'; row: number; field: string; from: string; to: string; source: Source }
  /** `after` null is the end of the table. */
  | { kind: 'add'; after: number | null; table: number; values: [string, string][]; source: Source }
  | { kind: 'delete'; row: number; source: Source }
  | { kind: 'move'; row: number; after: number | null; table: number; source: Source }

/** The name new rows are written with, and the order of fields. */
export interface Layout {
  rowTemplate: string
  order: string[]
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
  text: string
  params: [string, string][]
  table: number
  problem?: Row['problem']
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

/** Where rows may be written after a row or a header. */
interface Spot {
  at: number
  /** The line end goes after the row, not before it. */
  ownLine: boolean
}

const lineStartsWithEquals = /\n=/
const plainName = /^[^|={}[\]<>\r\n]+$/
const comment = /<!--[\s\S]*?(?:-->|$)/g
const blanks = ' \t\r\n'
const tagNames = opaqueTags.join('|')
// A comment, or an opaque tag that closes itself or is closed.
const wholeElement = new RegExp(
  `<!--[\\s\\S]*?-->|<(${tagNames})(?=[\\s/>])(?:[^>]*/>|[^>]*>[\\s\\S]*?</\\1\\s*>)`,
  'gi'
)
const halfElement = new RegExp(`<!--|</?(?:${tagNames})(?=[\\s/>])`, 'i')
const probeName = 'Probe of a value'

/**
 * What keeps a value from standing in a parameter: brackets, comments or tags that are not
 * closed, or a `|` outside links and templates.
 */
export function valueProblem(value: string): 'brackets' | 'pipe' | null {
  if (halfElement.test(value.replace(wholeElement, ''))) return 'brackets'
  const probe = `{{${probeName}|a=${value}\n|b=}}`
  const row = readPage(probe, { row: [probeName], header: [] }).rows[0]
  if (row === undefined || row.problem === 'unclosed' || row.span.end !== probe.length) {
    return 'brackets'
  }
  return row.params.map(param => param.name).join('|') === 'a|b' && !row.problem ? null : 'pipe'
}

/** The text of the page with the changes, all of which speak of the rows as read. */
export function applyChanges(page: Page, changes: Change[], layout: Layout): string {
  const sets = new Map<number, Map<string, string>>()
  const deleted = new Set<number>()
  const moves = new Map<number, Move>()
  for (const change of changes) {
    if (change.kind === 'add') continue
    const row = changeableRow(page, change.row)
    if (change.kind === 'delete') deleted.add(row.index)
    else if (change.kind === 'move') moves.set(row.index, change)
    else {
      checkSet(row, change)
      const fields = sets.get(row.index) ?? new Map<string, string>()
      sets.set(row.index, fields.set(change.field, change.to))
    }
  }

  const eol = page.text.includes('\r\n') ? '\r\n' : '\n'
  const edits: Edit[] = []
  const kept: { row: Row; expected: Expected }[] = []
  const rewritten: Rewritten[] = []
  for (const row of page.rows) {
    const { replacements, params } = setValues(page, row, sets.get(row.index), layout, eol)
    const next = { text: rewrite(page.text, row.span, replacements), params }
    rewritten.push(next)
    if (deleted.has(row.index) || moves.has(row.index)) {
      edits.push({ ...removal(page.text, row.span), text: '' })
    } else {
      edits.push(...replacements)
      kept.push({ row, expected: { ...next, table: tableOf(page, row.index), problem: row.problem } })
    }
  }

  const usedSpots = new Set<number>()
  for (const change of changes) {
    if (change.kind !== 'add' && change.kind !== 'move') continue
    // Of the moves of a row the last counts, and none of a deleted one.
    if (change.kind === 'move' && (moves.get(change.row) !== change || deleted.has(change.row))) {
      continue
    }
    const { spot, anchor } = spotOf(page, change)
    const written =
      change.kind === 'add'
        ? newRow(page, change, anchor, layout, eol)
        : rewritten[change.row]!
    // At the very end of a text whose last line goes, no line end is left to add.
    const onGoneLine =
      anchor !== undefined && (deleted.has(anchor.index) || moves.has(anchor.index)) &&
      !spot.ownLine && spot.at === page.text.length && standsAlone(page.text, anchor.span) &&
      !usedSpots.has(spot.at)
    usedSpots.add(spot.at)
    edits.push(insertion(spot, written, change.table, eol, onGoneLine))
  }

  // An insertion goes before a removal that starts where it stands; equal ones keep their order.
  edits.sort((a, b) => a.start - b.start || a.end - b.end)
  const text = replace(page.text, edits)
  verify(page, text, edits, kept)
  return text
}

function changeableRow(page: Page, index: number): Row {
  const row = page.rows[index]
  if (row === undefined) throw new Error(`The page has no row ${index}`)
  if (row.problem) refuse(`Row ${index} has a problem (${row.problem})`)
  if (page.rows.some(other => other !== row && (holds(other, row) || holds(row, other)))) {
    refuse(`Row ${index} stands in a row or holds one`)
  }
  return row
}

function holds(outer: Row, inner: Row): boolean {
  return outer.span.start <= inner.span.start && inner.span.end <= outer.span.end
}

function refuse(reason: string): never {
  throw new Error(`${reason}: it can only be changed as wikitext`)
}

function checkSet(row: Row, change: Extract<Change, { kind: 'set' }>): void {
  if (valueOf(row, change.field) !== change.from) {
    throw new Error(`Row ${row.index}: ${change.field} has changed since it was read`)
  }
  checkName(change.field)
  if (change.to !== change.from) checkValue(change.field, change.to)
}

function checkName(field: string): void {
  if (!plainName.test(field) || field !== field.trim()) {
    throw new Error(`Not a field name: ${JSON.stringify(field)}`)
  }
}

function checkValue(field: string, value: string): void {
  const problem = valueProblem(value)
  if (problem === 'brackets') throw new Error(`The value of ${field} has unclosed brackets or tags`)
  if (problem === 'pipe') {
    throw new Error(`The value of ${field} has a pipe outside a link or a template`)
  }
  // Such a line may be read as a heading, which would split the table.
  if (lineStartsWithEquals.test(value)) refuse(`A line of the value of ${field} starts with =`)
}

/**
 * The replacements that set the values in a row, those that stand there and then the new ones,
 * with the parameters the row then has.
 */
function setValues(
  page: Page,
  row: Row,
  values: Map<string, string> = new Map(),
  layout: Layout,
  eol: string
): { replacements: Replacement[]; params: [string, string][] } {
  const replacements: Replacement[] = []
  const params: [string, string][] = row.params.map(param => [param.name, param.value])
  const added: [string, string][] = []
  for (const [field, value] of values) {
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
interface Place {
  after: number
  name: string
  value: string
}

/** New parameters, each written where it stands in the row. */
function newParams(page: Page, row: Row, places: Place[], eol: string): Replacement[] {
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
function placed(row: Row, added: [string, string][], order: string[]): Place[] {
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
    .filter(other => other.params.length)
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
  layout: Layout,
  eol: string
): Rewritten {
  const names = new Set<string>()
  for (const [name, value] of change.values) {
    checkName(name)
    checkValue(name, value)
    if (names.has(name)) throw new Error(`A new row names ${name} twice`)
    names.add(name)
  }
  const form = formNear(page, anchor, eol)
  const written = change.values.map(([name, value]) => parameter(form.spacing(name), name, value))
  return {
    text: `{{${layout.rowTemplate}${written.join('')}${form.close}}}`,
    params: change.values
  }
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

/** A row that stands alone on its lines goes with them. */
function removal(text: string, span: Span): Span {
  if (!standsAlone(text, span)) return span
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

/** Where a row of an `add` or a `move` goes, and the row it follows there. */
function spotOf(page: Page, change: Add | Move): { spot: Spot; anchor?: Row } {
  const table = page.tables[change.table]
  if (table === undefined) throw new Error(`The page has no table ${change.table}`)
  if (change.after !== null && !table.rows.includes(change.after)) {
    throw new Error(`Row ${change.after} is not in table ${change.table}`)
  }
  const index = change.after ?? table.rows.at(-1)
  const anchor = index === undefined ? undefined : page.rows[index]!
  if (anchor?.problem === 'unclosed') refuse(`Row ${anchor.index} is not closed`)
  if (anchor !== undefined && page.rows.some(other => other !== anchor && holds(other, anchor))) {
    refuse(`Row ${anchor.index} stands in a row`)
  }
  // A table without rows has a header.
  const spot =
    anchor === undefined
      ? { at: table.header!.end, ownLine: false }
      : spotAfterRow(page.text, anchor.span)
  const around = page.rows.find(
    row => row.problem === 'unclosed' && row.span.start < spot.at && spot.at <= row.span.end
  )
  if (around !== undefined) refuse(`Row ${around.index} is not closed`)
  return { spot, anchor }
}

function insertion(
  { at, ownLine }: Spot,
  { text, params }: Rewritten,
  table: number,
  eol: string,
  onGoneLine: boolean
): Edit {
  const before = ownLine || onGoneLine ? '' : eol
  return {
    start: at,
    end: at,
    text: before + text + (ownLine ? eol : ''),
    row: { start: before.length, text, params, table }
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
  const sameRows =
    read.rows.length === expected.length &&
    read.rows.every((row, i) => isAsMeant(text, row, expected[i]!))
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
  if (!sameRows || JSON.stringify(meant) !== JSON.stringify(found)) {
    refuse('The change would not be read back as made')
  }
}

function isAsMeant(text: string, row: Row, meant: Expected & { start: number }): boolean {
  if (row.span.start !== meant.start || row.problem !== meant.problem) return false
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
