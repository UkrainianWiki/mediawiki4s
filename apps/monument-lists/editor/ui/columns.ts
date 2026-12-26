// The columns of the table: which fields have one, in what order and how wide.
import type { Field, Kind, ListConfig } from '../../config/lists.ts'

export interface Column {
  field: Field
  label: string
  /** In rem. */
  width: number
  /** Whether it stays in sight when the table is scrolled sideways. */
  id: boolean
}

const widths: Record<Kind, number> = {
  text: 16,
  id: 10,
  number: 10,
  photo: 12,
  commonscat: 12,
  lat: 8.5,
  lon: 8.5,
  choice: 14,
  place: 12,
  reference: 12,
  wikidata: 7.5,
  flag: 6,
  hidden: 0
}

/** The number column, wider while a row has something to tell in words there. */
export const numberWidth = 3.5
export const wordedNumberWidth = 8

/** A label of the configuration in a language, in English or in whatever there is. */
export function labelIn(labels: Record<string, string>, language: string, other = ''): string {
  return labels[language] ?? labels.en ?? Object.values(labels)[0] ?? other
}

/**
 * The fields of the order of the list, the id first; a hidden one and one outside the order has no
 * column.
 */
export function columnsOf(config: ListConfig, language: string): Column[] {
  const fields = new Map(config.fields.map(field => [field.name, field]))
  const shown = config.order
    .map(name => fields.get(name))
    .filter((field): field is Field => field !== undefined && field.kind !== 'hidden')
  const isId = (field: Field): boolean => config.idFields.includes(field.name)
  return [...shown.filter(isId), ...shown.filter(field => !isId(field))].map(field => ({
    field,
    label: labelIn(field.label, language, field.name),
    width: widths[field.kind],
    id: isId(field)
  }))
}
