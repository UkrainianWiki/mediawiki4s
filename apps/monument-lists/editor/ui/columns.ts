// The columns of the table: which fields have one, in what order and how wide.
import { shownText } from '../checks.ts'
import type { Field, Kind, ListConfig } from '../../config/lists.ts'
import { plain } from './links.ts'
import { smallSize, textWidth, valueSize } from './text.ts'

export interface Column {
  field: Field
  label: string
  /** Whether it stays in sight when the table is scrolled sideways. */
  id: boolean
  /** What the wiki calls its files. */
  files?: readonly string[]
}

/** A column is no wider than what it holds needs, and no wider than this, in rem. */
const most: Record<Kind, number> = {
  text: 30,
  id: 12,
  number: 10,
  photo: 11,
  commonscat: 9,
  lat: 8,
  lon: 8,
  choice: 12,
  place: 20,
  reference: 16,
  wikidata: 8,
  flag: 8,
  hidden: 0
}

/** The kinds that share the room left when not all of them get what they want. */
const shares: ReadonlySet<Kind> = new Set([
  'text',
  'photo',
  'commonscat',
  'choice',
  'place',
  'reference'
])
/** The kinds that are given what nothing else asks for. */
const fills: ReadonlySet<Kind> = new Set(['text', 'place'])

const least = 7
/** The least width of a column with a warning, for its words to be read. */
const noted = 7.5
/** What the mark of a warning takes beside a value, on a narrow screen. */
const mark = 1.25
const padding = 1.125
/** What the small picture beside a photo's name takes. */
export const thumb = 1.875

/** A label of the configuration in a language, in English or in whatever there is. */
export function labelIn(labels: Record<string, string>, language: string, other = ''): string {
  return labels[language] ?? labels.en ?? Object.values(labels)[0] ?? other
}

/**
 * The fields to show, the id first; a hidden one has no column. At first those the list names as its
 * columns, else those of its order; `all` adds every other field.
 */
export function columnsOf(config: ListConfig, language: string, all: boolean): Column[] {
  const fields = new Map(config.fields.map(field => [field.name, field]))
  const first = config.columns ?? config.order
  const names = all
    ? [...new Set([...first, ...config.order, ...fields.keys()])]
    : first
  const shown = names
    .map(name => fields.get(name))
    .filter((field): field is Field => field !== undefined && field.kind !== 'hidden')
  const isId = (field: Field): boolean => config.idFields.includes(field.name)
  return [...shown.filter(isId), ...shown.filter(field => !isId(field))].map(field => ({
    field,
    label: labelIn(field.label, language, field.name),
    id: isId(field),
    files: config.filePrefixes
  }))
}

/**
 * The id of a row's monument, its parts joined; '' where it has none. Comments are not of it, as
 * the checks of the list read it: two rows that differ by one are of one id.
 */
export const monumentOf = (
  values: ReadonlyMap<string, string>,
  { idFields }: Pick<ListConfig, 'idFields'>
): string =>
  idFields
    .map(name => shownText(values.get(name) ?? ''))
    .filter(part => part !== '')
    .join('-')

const quarter = (width: number): number => Math.ceil(width * 4) / 4

/**
 * The widths in rem of the columns in a room of that many rem. A heading may wrap, so it asks for
 * its longest word only. On a narrow screen the id is written small and warnings stand below the
 * row, so they ask for nothing.
 */
export function sizeColumns(
  columns: readonly Column[],
  rows: readonly { values: ReadonlyMap<string, string> }[],
  warned: ReadonlySet<string>,
  room: number,
  narrow = false
): number[] {
  const wants = columns.map(({ field, label, id, files }) => {
    const size = narrow && id ? smallSize : valueSize
    let longest = Math.max(
      ...label.split(/\s+/).map(word => textWidth(word, valueSize) * 1.08)
    )
    // A flag holds a word of the screen's own, far shorter than any heading.
    if (field.kind !== 'flag') {
      for (const row of rows) {
        const value = row.values.get(field.name) ?? ''
        const picture = field.kind === 'photo' && value !== '' ? thumb : 0
        longest = Math.max(longest, textWidth(plain(value, files), size) + picture)
        if (longest >= most[field.kind]) break
      }
    }
    const want = Math.min(most[field.kind], quarter(longest + padding))
    if (!warned.has(field.name)) return want
    return narrow ? want + mark : Math.max(noted, want)
  })
  const floors = columns.map(({ field }, at) =>
    shares.has(field.kind) ? Math.min(wants[at]!, least) : wants[at]!
  )
  const under = (level: number): number[] =>
    wants.map((want, at) => Math.max(floors[at]!, Math.min(want, level)))
  const sum = (widths: number[]): number => widths.reduce((total, width) => total + width, 0)

  if (sum(wants) > room) {
    // The long ones are cut to one level, the highest at which all fit.
    let low = 0
    let high = Math.max(...wants)
    for (let step = 0; step < 30; step++) {
      const middle = (low + high) / 2
      if (sum(under(middle)) > room) high = middle
      else low = middle
    }
    return under(low)
  }
  // What is left goes to the long texts, which wrap the less for it, up to the most they may take.
  const widths = [...wants]
  const filled = columns.flatMap(({ field }, at) => (fills.has(field.kind) ? [at] : []))
  const weight = sum(filled.map(at => wants[at]!))
  const left = room - sum(wants)
  for (const at of filled) {
    const share = (left * wants[at]!) / weight
    widths[at] = Math.min(most[columns[at]!.field.kind], wants[at]! + share)
  }
  return widths
}

/** The choices that a value holds, by their codes; a part that is none of them is left out. */
export function choicesIn(
  field: ListConfig['fields'][number],
  value: string,
  language: string
): { code: string; label: string }[] {
  const { choices = [], several } = field
  const parts = several === undefined ? [value] : value.split(several.trim() || several)
  return parts.flatMap(part => {
    const code = part.trim()
    const choice = choices.find(one => one.value === code)
    return choice ? [{ code, label: labelIn(choice.label, language) }] : []
  })
}
