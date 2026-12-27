// Which fields of a list have a column, in what order, and what a reader is told of them. No screen
// is needed for it, so what keeps the list may ask it too.
import type { Field, ListConfig } from '../config/lists.ts'
import { shownText } from './checks.ts'

export interface Column {
  field: Field
  label: string
  /** Whether it stays in sight when the table is scrolled sideways. */
  id: boolean
  /** What the wiki calls its files. */
  files?: readonly string[]
}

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
