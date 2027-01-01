// Which ids a save has changed, by the page as it was read and the text that was sent; and what the
// rows of the list say of their monuments, to tell whose a photo is.
import type { Kind, ListConfig } from '../../config/lists.ts'
import { shownText } from '../checks.ts'
import { nameFieldOf } from '../fields.ts'
import type { Change } from '../wikitext/change.ts'
import { readPage, valueOf, type Page, type Row } from '../wikitext/page.ts'
import type { Sight } from '../wiki/uses.ts'
import { keyOf, type Sheet } from './rows.ts'

export interface IdChange {
  from: string
  /** None where the id went with its row, or with nothing in its place. */
  to?: string
  /** Another row had or has one of the two: which photo is whose is not known. */
  shared?: true
  /** The name of the row as it was and as it is: tells it from another with the same id, and is left out where it does not. */
  row?: readonly [string, string]
}

/** An id of a field alone; an id of several fields is on no photo. */
const idField = ({ idFields }: Pick<ListConfig, 'idFields'>): string | undefined =>
  idFields.length === 1 ? idFields[0] : undefined

/** An id by which a search finds no half of the wiki. */
const searchable = (id: string): boolean => (id.match(/\d/g)?.length ?? 0) >= 3

/**
 * The ids that a save changed or removed. `read` is the page as read, `sheet` it with its mends,
 * whose rows the changes name, and `text` what was sent.
 */
export function changedIds(
  read: Page,
  sheet: Sheet,
  changes: readonly Change[],
  text: string,
  config: ListConfig
): IdChange[] {
  const field = idField(config)
  if (field === undefined || !config.photoTemplates?.length) return []
  const shape = config.idPattern === undefined ? undefined : new RegExp(config.idPattern)
  const nameField = nameFieldOf(config)
  const nameOf = (row: Row): string => (nameField === undefined ? '' : shownText(valueOf(row, nameField)))
  const idOf = (row: Row): string => shownText(valueOf(row, field))
  const after = readPage(text, config.templates).rows
  const had = read.rows.map(idOf)
  const has = after.map(idOf)
  /** Whether the name tells a row from the others with its id. */
  const tells = (rows: readonly Row[], id: string, name: string): boolean =>
    name !== '' && rows.filter(row => idOf(row) === id && nameOf(row) === name).length === 1
  const count = (ids: string[], id: string): number => ids.filter(one => one === id).length

  const now = new Map(sheet.page.rows.map((row, at) => [keyOf(sheet, at), idOf(row)]))
  const named = new Map(sheet.page.rows.map((row, at) => [keyOf(sheet, at), nameOf(row)]))
  for (const change of changes) {
    if (change.kind === 'delete') now.delete(keyOf(sheet, change.row))
    else if (change.kind === 'set' && change.field === field) {
      now.set(keyOf(sheet, change.row), shownText(change.to))
    } else if (change.kind === 'set' && change.field === nameField) {
      named.set(keyOf(sheet, change.row), shownText(change.to))
    }
  }
  const found = new Map<string, IdChange>()
  had.forEach((from, at) => {
    const to = now.get(sheet.first + at) ?? ''
    if (from === to || !searchable(from)) return
    const still = has.includes(from)
    if (to !== '' && has.includes(to) && (shape?.test(to) ?? true)) {
      const shared = still || count(had, from) > 1 || had.includes(to) || count(has, to) > 1
      const [was, is] = [nameOf(read.rows[at]!), named.get(sheet.first + at) ?? '']
      const told = tells(read.rows, from, was) && tells(after, to, is)
      const change = { from, to, ...(shared && { shared: true as const }), ...(told && { row: [was, is] as const }) }
      found.set(JSON.stringify([from, to, change.row]), change)
    } else if (!still) found.set(JSON.stringify([from]), { from })
  })
  // An id that one of its rows had changed is not gone too.
  const all = [...found.values()]
  return all.filter(one => one.to !== undefined || !all.some(other => other.to && other.from === one.from))
}

/**
 * The offers after one more save: each goes on with the row that it was made for, so that it names
 * the id which that row has now. Two rows may have had the same id: the name tells them apart, and
 * where it does not, an offer stays as it is.
 */
export function offersAfter(offers: readonly IdChange[], changes: readonly IdChange[]): IdChange[] {
  const onward = (one: IdChange): IdChange[] => {
    const nexts = one.to === undefined ? [] : changes.filter(({ from }) => from === one.to)
    const next = nexts.find(({ row }) => row && row[0] === one.row?.[1]) ?? nexts.find(({ shared }) => !shared)
    if (!next) return [one]
    // The row has its old id again.
    if (next.to === one.from) return []
    return [{ ...next, from: one.from, ...(one.shared && { shared: true }) }]
  }
  const all = new Map<string, IdChange>()
  for (const one of [...offers.flatMap(onward), ...changes]) {
    all.set(JSON.stringify([one.from, one.to, one.row?.[1]]), one)
  }
  const made = [...all.values()]
  // What another row has made of the id says more than that it is gone.
  return made.filter(one => one.to !== undefined || !made.some(other => other.to && other.from === one.from))
}

/** What each row says of its monument. */
export function sightsOf(
  rows: readonly { values: ReadonlyMap<string, string>; removed?: unknown }[],
  config: Pick<ListConfig, 'idFields' | 'fields' | 'areaField'>
): (Sight & { item?: string })[] {
  const field = idField(config)
  const named = (kind: Kind): string[] =>
    config.fields.filter(one => one.kind === kind).map(one => one.name)
  const [lat, lon, item] = [named('lat')[0], named('lon')[0], named('wikidata')[0]]
  return rows.flatMap(({ values, removed }) => {
    if (removed) return []
    const value = (name: string | undefined): string =>
      name === undefined ? '' : shownText(values.get(name) ?? '')
    const all = (kind: Kind): string[] => named(kind).map(value).filter(Boolean)
    const number = (name: string | undefined): number | undefined => {
      const written = value(name).replace(',', '.')
      const read = /^-?\d+(?:\.\d+)?$/.test(written) ? Number(written) : NaN
      return Number.isFinite(read) ? read : undefined
    }
    const [y, x, hectares] = [number(lat), number(lon), number(config.areaField)]
    const known = /^Q[1-9]\d*$/.exec(value(item))?.[0]
    return [
      {
        id: value(field),
        photos: all('photo'),
        categories: all('commonscat'),
        ...(y !== undefined && x !== undefined && { point: [y, x] as const }),
        // An area of nothing or less is a mistake in the row: it is not known.
        ...(hectares !== undefined && hectares > 0 && { hectares }),
        ...(known && { item: known })
      }
    ]
  })
}
