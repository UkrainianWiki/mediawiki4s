// The warnings shown beside the cells of a page's rows. Run at each keystroke, so one pass over the
// rows; what is told of the page as read is told once for it. Which fields, templates and forms are
// checked is the configuration's.
import type { Kind, ListConfig } from '../config/lists.ts'
import { partsFrom, type Part } from './parts.ts'
import { signsOf, valueSigns, type Doubled, type Sign } from './signs.ts'
import { valueProblem, type ValueProblem } from './wikitext/change.ts'
import { templateNames, type Page, type Span } from './wikitext/page.ts'

export interface RowValues {
  row: number
  values: Map<string, string>
  /** The fields the person changed. */
  changed?: Set<string>
}

export interface Finding {
  row: number
  field?: string
  kind:
    | 'id-missing'
    | 'id-form'
    | 'id-twice'
    | 'number-twice'
    | 'coord-form'
    | 'coord-outside'
    | 'coord-half'
    | 'file-missing'
    | 'reference-unknown'
    | 'value-unsafe'
    /** Signs of broken markup; rows in a comment are often there on purpose. */
    | Exclude<Sign['kind'], 'commented-out'>
  /** For a lost bar, the field whose line stands in the value; for a row name, what follows it. */
  name?: string
  /** For swallowed rows, how many the row holds. */
  count?: number
  /** For an unknown field, the known one that it is likely a misspelling of. */
  near?: string
  /** Of a sign: its places in the page's text, where it is the page's, and in the value. */
  at?: Span[]
  inValue?: Span[]
  text?: string
  values?: Doubled
  problem?: ValueProblem
  /** Whether the page cannot be saved with it. */
  stops: boolean
  /** Of a sign of broken markup, the sign itself, whose fixes can be asked. */
  sign?: Sign
  /** The row it points at: for the `-twice` kinds the first other one of the same. */
  other?: number
}

export interface Known {
  /** The names of files that are not there. */
  missingFiles: Set<string>
  /** The orders that references may name; absent while they are not loaded. */
  orders?: Set<string>
}

const comment = /<!--[\s\S]*?(?:-->|$)/g
// Comments and nowiki, whichever opens first.
const unparsed = /<!--[\s\S]*?(?:-->|$)|<nowiki\s*>[\s\S]*?<\/nowiki\s*>/gi
const reference = /<ref(?=[\s/>])[^>]*?\/>|<ref(?=[\s/>])[^>]*>[\s\S]*?<\/ref\s*>/gi
const innerTemplate = /\{\{[^{}]*\}\}/g
// The start of a call of a template: its name, up to its bar or its end.
const call = /\{\{([^|{}]*)(?=\||\}\}|$)/g
const decimal = /^-?\d+(?:\.\d+)?$/
const filePrefix = /^file ?: ?/i

/**
 * With the page, whose rows the given ones are by their numbers, also what only it tells of broken
 * markup.
 */
export function check(
  rows: RowValues[],
  config: ListConfig,
  known: Known,
  page?: Page
): Finding[] {
  const unsafe = unsafeValues(rows, config)
  const signs = valueFindings(rows, config, unsafe, page)
  const found: Finding[] = [
    ...unsafe,
    ...signs,
    ...(page === undefined ? [] : pageFindings(rows, config, page)),
    ...ids(rows, config),
    ...numbers(rows, config),
    ...coordinates(rows, config),
    ...missingFiles(rows, config, known.missingFiles),
    ...unknownReferences(rows, config, known.orders)
  ]
  // By row, then by the order of fields, those outside it after those of it.
  const names = [...new Set([...config.order, ...config.fields.map(field => field.name)])]
  const ranks = new Map(names.map((name, rank) => [name, rank]))
  const rank = ({ field }: Finding): number => ranks.get(field ?? '') ?? names.length
  return found.sort((a, b) => a.row - b.row || rank(a) - rank(b))
}

const cell = ({ row, field }: Finding): string => `${row}\n${field}`

/** The sign as a finding of the row. */
function told(whole: Sign, row: number): Finding[] {
  const { kind, row: _, count, ...sign } = whole
  if (kind === 'commented-out') return []
  // An unknown field like no known one is most often meant.
  if (kind === 'unknown-field' && sign.near === undefined) return []
  return [{ ...sign, kind, row, sign: whole, ...(count !== undefined && { count }), stops: false }]
}

// The kinds that the value of a cell tells.
const ofValues: Sign['kind'][] = ['photo-form', 'lost-bar', 'unbalanced', 'unknown-field']

const rowsOfSigns = new WeakMap<Sign[], Map<number, Sign[]>>()

function byRow(signs: Sign[]): Map<number, Sign[]> {
  let rows = rowsOfSigns.get(signs)
  if (!rows) {
    rows = new Map()
    for (const sign of signs) {
      if (sign.row === undefined) continue
      const of = rows.get(sign.row)
      if (of) of.push(sign)
      else rows.set(sign.row, [sign])
    }
    rowsOfSigns.set(signs, rows)
  }
  return rows
}

/** The signs of a cell as it stands: the page's, where its value is still the page's. */
function cellSigns(
  row: number,
  name: string,
  value: string,
  config: ListConfig,
  page: Page | undefined
): Sign[] {
  const signs = valueSigns(name, value, config)
  // Most cells have none, and the page's are those of its values.
  if (signs.length === 0 || page === undefined) return signs
  const param = page.rows[row]?.params.findLast(p => p.name === name)
  if (param?.value !== value) return signs
  return (byRow(signsOf(page, config)).get(row) ?? []).filter(
    sign =>
      sign.field === name &&
      ofValues.includes(sign.kind) &&
      sign.at.every(a => param.nameSpan.start <= a.start && a.end <= param.valueSpan.end)
  )
}

// Run at each keystroke over every cell, nearly all of which have no sign: nothing is made for one.
function valueFindings(
  rows: RowValues[],
  config: ListConfig,
  unsafe: Finding[],
  page: Page | undefined
): Finding[] {
  // Why a value cannot be saved says more than how it reads.
  const refused = new Map(unsafe.map(finding => [cell(finding), finding]))
  const found: Finding[] = []
  for (const { row, values } of rows) {
    for (const [name, value] of values) {
      const signs = cellSigns(row, name, value, config, page)
      if (signs.length === 0) continue
      for (const sign of signs) {
        for (const finding of told(sign, row)) {
          const said = finding.kind === 'photo-form' || finding.kind === 'unbalanced'
          const why = said ? refused.get(cell(finding)) : undefined
          // Not told twice, but its fixes are still offered.
          if (why) why.sign = sign
          else found.push(finding)
        }
      }
    }
  }
  return found
}

function pageFindings(rows: RowValues[], config: ListConfig, page: Page): Finding[] {
  const checked = new Set(rows.map(({ row }) => row))
  return signsOf(page, config).flatMap(sign => {
    const { row, field } = sign
    if (row === undefined || !checked.has(row)) return []
    // Those of a cell are told with it; a comment left open outside the rows has none.
    return ofValues.includes(sign.kind) && field !== undefined ? [] : told(sign, row)
  })
}

/** A value as a reader of the page has it: without its comments and the space around. */
export const shownText = (value: string): string => value.replace(comment, '').trim()

function shown(values: ReadonlyMap<string, string>, field: string): string {
  return shownText(values.get(field) ?? '')
}

function fieldsOfKind(config: ListConfig, kind: Kind): string[] {
  return config.fields.filter(field => field.kind === kind).map(field => field.name)
}

function warning(row: number, field: string, kind: Finding['kind']): Finding {
  return { row, field, kind, stops: false }
}

function unsafeValues(rows: RowValues[], { templates }: ListConfig): Finding[] {
  return rows.flatMap(({ row, values, changed = [] }) =>
    [...changed].flatMap((field): Finding[] => {
      const problem = valueProblem(values.get(field) ?? '', templates)
      return problem === null ? [] : [{ row, field, kind: 'value-unsafe', problem, stops: true }]
    })
  )
}

/** The findings of rows that share a key, each pointing at another of them. */
function twice(groups: Iterable<number[]>, field: string, kind: Finding['kind']): Finding[] {
  return [...groups].flatMap(group =>
    group.length < 2
      ? []
      : group.map((row, i) => ({ ...warning(row, field, kind), other: group[i === 0 ? 1 : 0]! }))
  )
}

function addTo(groups: Map<string, number[]>, key: string, row: number): void {
  const group = groups.get(key)
  if (group) group.push(row)
  else groups.set(key, [row])
}

function ids(rows: RowValues[], { idFields, idPattern }: ListConfig): Finding[] {
  const [first] = idFields
  if (first === undefined) return []
  const pattern = idPattern === undefined ? undefined : new RegExp(idPattern)
  const found: Finding[] = []
  const groups = new Map<string, number[]>()
  for (const { row, values } of rows) {
    const parts = idFields.map(field => shown(values, field))
    if (parts.every(part => part === '')) {
      found.push(warning(row, first, 'id-missing'))
      continue
    }
    // The pattern is of an id of one field; several are joined for it as Wikidata writes ids.
    if (pattern && !pattern.test(parts.join('-'))) found.push(warning(row, first, 'id-form'))
    addTo(groups, JSON.stringify(parts), row)
  }
  return found.concat(twice(groups.values(), first, 'id-twice'))
}

/** A register number to compare; nothing where the value says there is none. */
function registerNumber(value: string): string | undefined {
  let rest = value.replace(comment, '').replace(reference, '')
  // From the innermost, so that templates in templates go too.
  for (let before = ''; before !== rest; ) {
    before = rest
    rest = rest.replace(innerTemplate, '')
  }
  return /\d/.test(rest) ? rest.trim() : undefined
}

function numbers(rows: RowValues[], config: ListConfig): Finding[] {
  const { complexField } = config
  return fieldsOfKind(config, 'number').flatMap(field => {
    const groups = new Map<string, number[]>()
    // The numbers that the parts of a complex share.
    const ofComplex = new Set<string>()
    for (const { row, values } of rows) {
      const number = registerNumber(values.get(field) ?? '')
      if (number === undefined) continue
      addTo(groups, number, row)
      if (complexField !== undefined && shown(values, complexField) !== '') ofComplex.add(number)
    }
    for (const number of ofComplex) groups.delete(number)
    return twice(groups.values(), field, 'number-twice')
  })
}

function coordinates(rows: RowValues[], config: ListConfig): Finding[] {
  const [lat] = fieldsOfKind(config, 'lat')
  const [lon] = fieldsOfKind(config, 'lon')
  // Without the country's box, the globe's.
  const [south, west, north, east] = config.bounds ?? [-90, -180, 90, 180]
  const axes = [
    { field: lat, other: lon, least: south, most: north },
    { field: lon, other: lat, least: west, most: east }
  ]
  return rows.flatMap(({ row, values }) =>
    axes.flatMap(({ field, other, least, most }): Finding[] => {
      if (field === undefined) return []
      const value = shown(values, field)
      if (value === '') {
        const half = other !== undefined && shown(values, other) !== ''
        return half ? [warning(row, field, 'coord-half')] : []
      }
      if (!decimal.test(value)) return [warning(row, field, 'coord-form')]
      const degrees = Number(value)
      return degrees < least || degrees > most ? [warning(row, field, 'coord-outside')] : []
    })
  )
}

/** The name of a file as MediaWiki reads it. */
function fileName(written: string): string {
  const spaced = written.replace(comment, '').replace(/[_ ]+/g, ' ').trim()
  const name = spaced.replace(filePrefix, '')
  return name.charAt(0).toUpperCase() + name.slice(1)
}

function missingFiles(rows: RowValues[], config: ListConfig, missing: Set<string>): Finding[] {
  const names = new Set([...missing].map(fileName))
  return fieldsOfKind(config, 'photo').flatMap(field =>
    rows.flatMap(({ row, values }) =>
      names.has(fileName(values.get(field) ?? '')) ? [warning(row, field, 'file-missing')] : []
    )
  )
}

/** Parameter 1 of a call, by its number or its place, the later of the two; '' when absent. */
function firstParameter([, ...parameters]: Part[]): string {
  let first = ''
  let place = 0
  for (const { text, equals } of parameters) {
    if (equals === undefined) {
      place += 1
      if (place === 1) first = text
    } else if (text.slice(0, equals).trim() === '1') first = text.slice(equals + 1)
  }
  return first
}

function unknownReferences(
  rows: RowValues[],
  config: ListConfig,
  orders: Set<string> | undefined
): Finding[] {
  const { references = [], templates } = config
  if (orders === undefined || references.length === 0) return []
  // The templates of the references are told by name as the list's own templates are.
  const names = references.map(({ template }) => template)
  const templateOf = templateNames({ row: names, header: [], prefixes: templates.prefixes })
  const unknown = (value: string): boolean => {
    // A comment is nothing anywhere; nowiki stays, as it is part of a parameter.
    const read = value.replace(unparsed, piece => (piece.startsWith('<!--') ? '' : piece))
    const nowikis = [...read.matchAll(unparsed)]
    const inNowiki = (at: number): boolean =>
      nowikis.some(({ index, 0: piece }) => index <= at && at < index + piece.length)
    return [...read.matchAll(call)].some(found => {
      if (templateOf(found[1]!) === undefined || inNowiki(found.index)) return false
      const first = firstParameter(partsFrom(read, found.index + found[0].length))
      // One that holds a template or a parameter can't be read here.
      return !first.includes('{{') && !orders.has(first.trim())
    })
  }
  return fieldsOfKind(config, 'reference').flatMap(field =>
    rows.flatMap(({ row, values }) =>
      unknown(values.get(field) ?? '') ? [warning(row, field, 'reference-unknown')] : []
    )
  )
}
